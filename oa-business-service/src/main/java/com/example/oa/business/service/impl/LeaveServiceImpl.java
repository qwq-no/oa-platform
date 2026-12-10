package com.example.oa.business.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.oa.business.feign.DepartmentFeignClient;
import com.example.oa.business.feign.EmployeeFeignClient;
import com.example.oa.business.mapper.LeaveRequestMapper;
import com.example.oa.business.pojo.dto.DepartmentInternalDTO;
import com.example.oa.business.pojo.dto.EmployeeInternalDTO;
import com.example.oa.business.pojo.dto.LeaveApplyDTO;
import com.example.oa.business.pojo.dto.LeaveApproveDTO;
import com.example.oa.business.pojo.entity.LeaveApprovalStep;
import com.example.oa.business.pojo.entity.LeaveBalance;
import com.example.oa.business.pojo.entity.LeaveRequest;
import com.example.oa.business.service.LeaveApprovalService;
import com.example.oa.business.service.LeaveBalanceService;
import com.example.oa.business.service.LeaveLifecycleService;
import com.example.oa.business.service.LeaveService;
import com.example.oa.business.support.LeaveStateMachine;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.exception.PermissionDeniedException;
import com.example.oa.common.result.Result;
import com.example.oa.common.utils.TokenUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
public class LeaveServiceImpl implements LeaveService {

    private static final DateTimeFormatter DB_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter MM_DD = DateTimeFormatter.ofPattern("MM-dd");
    private static final String ANNUAL = "annual";
    private static final List<String> OPEN_STATUSES = List.of(LeaveStateMachine.PENDING, LeaveStateMachine.APPROVED);

    private final LeaveRequestMapper leaveRequestMapper;
    private final EmployeeFeignClient employeeFeignClient;
    private final DepartmentFeignClient departmentFeignClient;
    private final LeaveBalanceService leaveBalanceService;
    private final LeaveLifecycleService leaveLifecycleService;
    private final LeaveApprovalService leaveApprovalService;

    public LeaveServiceImpl(LeaveRequestMapper leaveRequestMapper,
                            EmployeeFeignClient employeeFeignClient,
                            DepartmentFeignClient departmentFeignClient,
                            LeaveBalanceService leaveBalanceService,
                            LeaveLifecycleService leaveLifecycleService,
                            LeaveApprovalService leaveApprovalService) {
        this.leaveRequestMapper = leaveRequestMapper;
        this.employeeFeignClient = employeeFeignClient;
        this.departmentFeignClient = departmentFeignClient;
        this.leaveBalanceService = leaveBalanceService;
        this.leaveLifecycleService = leaveLifecycleService;
        this.leaveApprovalService = leaveApprovalService;
    }

    @Override
    @Transactional
    public String apply(String employeeId, LeaveApplyDTO dto) {
        String leaveType = dto.getLeaveType();
        if (leaveType == null || leaveType.isBlank()) {
            throw new BusinessException("请选择请假类型");
        }
        LocalDate start = parseDate(dto.getStartDate(), "开始日期");
        LocalDate end = parseDate(dto.getEndDate(), "结束日期");
        if (end.isBefore(start)) {
            throw new BusinessException("结束日期不能早于开始日期");
        }
        long days = ChronoUnit.DAYS.between(start, end) + 1;
        if (days <= 0) {
            throw new BusinessException("请假天数必须大于 0");
        }

        // ① 时间冲突：pending / approved 参与判断，cancelled 不参与（撤回后可再提同区间）
        LeaveRequest conflict = findOverlapping(employeeId, start, end, null);
        if (conflict != null) {
            throw new BusinessException(String.format("与已有请假（%s ~ %s）时间重叠，冲突单：%s",
                    MM_DD.format(LocalDate.parse(conflict.getStartDate())),
                    MM_DD.format(LocalDate.parse(conflict.getEndDate())),
                    conflict.getId()));
        }

        // ② 额度：只对 annual 强制，缺账先建账
        if (ANNUAL.equals(leaveType)) {
            LeaveBalance balance = leaveBalanceService.ensureAccount(employeeId, ANNUAL, start.getYear());
            BigDecimal remaining = balance.remainingDays();
            if (BigDecimal.valueOf(days).compareTo(remaining) > 0) {
                throw new BusinessException("年假余额不足（剩余 " + plain(remaining) + " 天）");
            }
        }

        String departmentId = resolveDepartmentId(employeeId);

        // B60：按 semantic_rule 算审批链并快照。链不完整（某级没人）直接拒单——
        // 不许落一张"没人能批"的单，文案里带是哪一级缺人。
        LeaveApprovalService.Plan plan = leaveApprovalService.plan(
                employeeId, leaveType, (int) days, start.toString());

        String now = LocalDateTime.now().format(DB_DT);

        LeaveRequest leave = new LeaveRequest();
        leave.setId(TokenUtil.newUuid());
        leave.setEmployeeId(employeeId);
        leave.setDepartmentId(departmentId);
        leave.setLeaveType(leaveType);
        leave.setStartDate(start.toString());
        leave.setEndDate(end.toString());
        leave.setDurationDays((double) days);
        leave.setReason(dto.getReason());
        leave.setStatus(LeaveStateMachine.PENDING);
        leave.setCurrentLevel(1);
        leave.setTotalLevels(plan.steps().size());
        leave.setChainJson(plan.chainJson());
        leave.setCreatedAt(now);
        leave.setUpdatedAt(now);
        leaveRequestMapper.insert(leave);

        // 逐级审批行（第 1 级 pending，其余 waiting）+ 通知第 1 级候选人
        leaveApprovalService.insertSteps(leave.getId(), plan);
        leaveApprovalService.notifyLevel(leave, plan.steps().get(0));

        leaveLifecycleService.log(leave.getId(), null, LeaveStateMachine.PENDING, employeeId, "employee", "提交请假申请");

        log.info("请假申请成功: employeeId={}, id={}, type={}, {}~{}, {}天, 审批链 {} 级: {}",
                employeeId, leave.getId(), leaveType, start, end, days, plan.steps().size(),
                plan.steps().stream().map(LeaveApprovalService.PlannedStep::label).toList());
        return leave.getId();
    }

    @Override
    public IPage<LeaveRequest> myList(String employeeId, String status, int page, int pageSize) {
        QueryWrapper<LeaveRequest> qw = new QueryWrapper<LeaveRequest>()
                .eq("employee_id", employeeId)
                .eq(status != null && !status.isBlank(), "status", status)
                .orderByDesc("created_at");
        IPage<LeaveRequest> result = leaveRequestMapper.selectPage(new Page<>(page, pageSize), qw);
        // B60：补 currentLabel / chain（前端 67 直接渲染审批轨迹）
        leaveApprovalService.fillDisplay(result.getRecords());
        return result;
    }

    @Override
    public IPage<LeaveRequest> pendingList(String employeeId, int page, int pageSize) {
        // 老单：我是申请人的直属上级（B61 口径）；新单：我是当前级候选人（B60 口径）
        List<String> directSubIds = List.of();
        if (employeeId != null && !employeeId.isBlank()) {
            try {
                Result<List<String>> r = employeeFeignClient.getDirectSubordinateIds(employeeId);
                if (r != null && r.getData() != null) {
                    directSubIds = r.getData();
                }
            } catch (Exception e) {
                log.warn("Feign 查直属下属失败: {}", e.getMessage());
            }
        }

        IPage<LeaveRequest> result = leaveRequestMapper.selectPendingPage(
                new Page<>(page, pageSize), employeeId, String.join(",", directSubIds));
        leaveApprovalService.fillDisplay(result.getRecords());
        return result;
    }

    @Override
    public LeaveRequest detail(String leaveId, String employeeId) {
        LeaveRequest leave = leaveRequestMapper.selectById(leaveId);
        if (leave == null) {
            throw new BusinessException("请假申请不存在");
        }
        if (!canView(leave, employeeId)) {
            throw new PermissionDeniedException("无权查看该请假单");
        }
        leaveApprovalService.fillDisplay(leave);
        return leave;
    }

    /** 申请人本人、审批链上的人、或（老单）申请人的直属上级可以看详情。 */
    private boolean canView(LeaveRequest leave, String employeeId) {
        if (employeeId == null || employeeId.isBlank()) {
            return false;
        }
        if (Objects.equals(leave.getEmployeeId(), employeeId)) {
            return true;
        }
        if (leave.getChainJson() != null) {
            return leaveApprovalService.isInChain(leave.getId(), employeeId);
        }
        try {
            Result<List<String>> r = employeeFeignClient.getDirectSubordinateIds(employeeId);
            List<String> subIds = (r != null && r.getData() != null) ? r.getData() : List.of();
            return subIds.contains(leave.getEmployeeId());
        } catch (Exception e) {
            log.warn("Feign 校验详情可见性失败: {}", e.getMessage());
            return false;
        }
    }

    @Override
    @Transactional
    public void approve(String leaveId, String approverEmployeeId, String operatorRole, LeaveApproveDTO dto) {
        LeaveRequest leave = leaveRequestMapper.selectById(leaveId);
        if (leave == null) throw new BusinessException("请假申请不存在");

        // 只有 pending 能批（文案沿用既有「该申请已处理」），状态迁移仍统一过状态机
        if (!LeaveStateMachine.PENDING.equals(leave.getStatus())) {
            throw new BusinessException("该申请已处理");
        }

        boolean approved = dto.getApproved() != null && dto.getApproved();
        if (leave.getChainJson() == null) {
            // 历史单：chain_json 为空，行为与 B61 完全一致（直属上级一次批完）
            approveLegacy(leave, approverEmployeeId, operatorRole, dto, approved);
        } else {
            approveByChain(leave, approverEmployeeId, operatorRole, dto, approved);
        }
    }

    /** B61 老逻辑：审批人必须是申请人直属上级，批一次即终态。 */
    private void approveLegacy(LeaveRequest leave, String approverEmployeeId, String operatorRole,
                               LeaveApproveDTO dto, boolean approved) {
        String leaveId = leave.getId();

        // 校验权限：审批人必须是申请人的直属上级
        if (approverEmployeeId != null && !approverEmployeeId.isBlank()) {
            try {
                Result<List<String>> r = employeeFeignClient.getDirectSubordinateIds(approverEmployeeId);
                List<String> directSubIds = (r != null && r.getData() != null) ? r.getData() : List.of();
                if (!directSubIds.contains(leave.getEmployeeId())) {
                    throw new PermissionDeniedException("只能审批直属下属的请假");
                }
            } catch (PermissionDeniedException e) {
                throw e;
            } catch (Exception e) {
                log.warn("Feign 校验直属上级失败: {}", e.getMessage());
                throw new BusinessException("审批校验失败，请重试");
            }
        }

        String toStatus = approved ? LeaveStateMachine.APPROVED : LeaveStateMachine.REJECTED;
        LeaveStateMachine.assertCanTransit(leave.getStatus(), toStatus);

        // 批准年假：先扣额度（同事务），扣不动直接 400，状态不变
        if (LeaveStateMachine.APPROVED.equals(toStatus) && ANNUAL.equals(leave.getLeaveType())) {
            leaveBalanceService.deduct(leave.getEmployeeId(), ANNUAL,
                    LocalDate.parse(leave.getStartDate()).getYear(),
                    BigDecimal.valueOf(leave.getDurationDays()));
        }

        // 条件更新：并发下同一张单只迁移一次
        int rows = leaveRequestMapper.transitionApproval(leaveId, LeaveStateMachine.PENDING, toStatus,
                approverEmployeeId, dto.getComment());
        if (rows == 0) {
            throw new BusinessException("该申请已处理");
        }

        leaveLifecycleService.log(leaveId, LeaveStateMachine.PENDING, toStatus,
                approverEmployeeId, operatorRole, dto.getComment());

        if (LeaveStateMachine.APPROVED.equals(toStatus)) {
            leaveLifecycleService.emitApproved(leave, approverEmployeeId);
        }

        log.info("请假审批（历史单）: leaveId={}, result={}, approverId={}", leaveId, toStatus, approverEmployeeId);
    }

    /**
     * B60 新逻辑：按 {@code leave_approval_step} 逐级批。
     * <p>
     * 顺序固定为「状态 → 该级是否待批 → 我是不是该级候选人 → 条件更新该级」，
     * 每条错误文案对应验收里的一个用例（越级 / 重复批 / 已处理）。
     */
    private void approveByChain(LeaveRequest leave, String approverEmployeeId, String operatorRole,
                                LeaveApproveDTO dto, boolean approved) {
        String leaveId = leave.getId();
        int level = leave.getCurrentLevel() == null ? 1 : leave.getCurrentLevel();
        int total = leave.getTotalLevels() == null ? 1 : leave.getTotalLevels();

        LeaveApprovalStep step = leaveApprovalService.currentStep(leaveId, level);
        if (step == null) {
            throw new BusinessException("该单缺少第 " + level + " 级审批记录，请联系管理员");
        }
        if (!LeaveApprovalStep.PENDING.equals(step.getDecision())) {
            throw new BusinessException("该级已处理");
        }
        if (!leaveApprovalService.isCandidate(step, approverEmployeeId)) {
            throw new BusinessException("当前是第 " + level + " 级「" + step.getLabel() + "」，你不在该级审批人里");
        }
        // 该级落定（条件更新：两个候选人同时批只有一个成功）
        if (!leaveApprovalService.decide(leaveId, level, approved, approverEmployeeId, dto.getComment())) {
            throw new BusinessException("该级已处理");
        }

        if (!approved) {
            // 驳回：当前级之后全部 cancelled，整单 rejected，不扣额度
            leaveApprovalService.cancelFrom(leaveId, level + 1);
            if (leaveRequestMapper.transitionApproval(leaveId, LeaveStateMachine.PENDING,
                    LeaveStateMachine.REJECTED, approverEmployeeId, dto.getComment()) == 0) {
                throw new BusinessException("该申请已处理");
            }
            leaveLifecycleService.log(leaveId, LeaveStateMachine.PENDING, LeaveStateMachine.REJECTED,
                    approverEmployeeId, operatorRole, dto.getComment());
            log.info("请假审批（链）驳回: leaveId={}, level={}/{}, approverId={}",
                    leaveId, level, total, approverEmployeeId);
            return;
        }

        if (level < total) {
            // 过级：状态仍 pending，不扣额度，下一级置 pending 并通知
            if (leaveRequestMapper.advanceLevel(leaveId, level) == 0) {
                throw new BusinessException("该申请已处理");
            }
            if (!leaveApprovalService.activate(leaveId, level + 1)) {
                throw new BusinessException("该单状态已变更，请刷新重试");
            }
            LeaveApprovalStep next = leaveApprovalService.currentStep(leaveId, level + 1);
            if (next != null) {
                leaveApprovalService.notifyStep(leave, next);
            }
            log.info("请假审批（链）过级: leaveId={}, {}→{}/{}, approverId={}",
                    leaveId, level, level + 1, total, approverEmployeeId);
            return;
        }

        // 最后一级：先落 approved（条件更新，防与撤回/别人并发），再扣额度（同事务，扣不动一起回滚）
        if (leaveRequestMapper.transitionFinalApproval(leaveId, level, approverEmployeeId, dto.getComment()) == 0) {
            throw new BusinessException("该申请已处理");
        }
        if (ANNUAL.equals(leave.getLeaveType())) {
            leaveBalanceService.deduct(leave.getEmployeeId(), ANNUAL,
                    LocalDate.parse(leave.getStartDate()).getYear(),
                    BigDecimal.valueOf(leave.getDurationDays()));
        }
        leaveLifecycleService.log(leaveId, LeaveStateMachine.PENDING, LeaveStateMachine.APPROVED,
                approverEmployeeId, operatorRole, dto.getComment());
        leaveLifecycleService.emitApproved(leave, approverEmployeeId);
        log.info("请假审批（链）终审通过: leaveId={}, level={}/{}, approverId={}, 扣额度={}",
                leaveId, level, total, approverEmployeeId,
                ANNUAL.equals(leave.getLeaveType()) ? leave.getDurationDays() : 0);
    }

    @Override
    @Transactional
    public void cancel(String leaveId, String employeeId, String operatorRole, String reason) {
        LeaveRequest leave = leaveRequestMapper.selectById(leaveId);
        if (leave == null) throw new BusinessException("请假申请不存在");
        if (!Objects.equals(leave.getEmployeeId(), employeeId)) {
            throw new PermissionDeniedException("只能撤回自己的请假");
        }

        String fromStatus = leave.getStatus();
        LeaveStateMachine.assertCanTransit(fromStatus, LeaveStateMachine.CANCELLED);

        int rows = leaveRequestMapper.transitionCancel(leaveId, fromStatus);
        if (rows == 0) {
            throw new BusinessException("该申请状态已变更，请刷新重试");
        }

        // B60：多级单把当前级及其后的 step 一起置 cancelled，审批轨迹上能看出来"到哪一级撤的"
        if (leave.getChainJson() != null) {
            int level = leave.getCurrentLevel() == null ? 1 : leave.getCurrentLevel();
            leaveApprovalService.cancelFrom(leaveId, level);
        }

        if (LeaveStateMachine.APPROVED.equals(fromStatus) && ANNUAL.equals(leave.getLeaveType())) {
            leaveBalanceService.refund(leave.getEmployeeId(), ANNUAL,
                    LocalDate.parse(leave.getStartDate()).getYear(),
                    BigDecimal.valueOf(leave.getDurationDays()));
        }

        leaveLifecycleService.log(leaveId, fromStatus, LeaveStateMachine.CANCELLED, employeeId, operatorRole, reason);
        log.info("请假撤回: leaveId={}, from={}, employeeId={}", leaveId, fromStatus, employeeId);
    }

    @Override
    public IPage<Map<String, Object>> approvedList(int scope, String employeeId, String month,
                                                    String leaveType, int page, int pageSize) {
        QueryWrapper<LeaveRequest> qw = new QueryWrapper<>();
        qw.eq("status", LeaveStateMachine.APPROVED);

        // 月份筛选（交集）：请假区间与月份有交集
        if (month != null && !month.isBlank()) {
            YearMonth ym = YearMonth.parse(month);
            String firstDay = ym.atDay(1).toString();        // yyyy-MM-01
            String lastDay = ym.atEndOfMonth().toString();    // yyyy-MM-最后一天
            qw.le("start_date", lastDay);
            qw.ge("end_date", firstDay);
        }

        // 类型筛选（交集）
        if (leaveType != null && !leaveType.isBlank()) {
            qw.eq("leave_type", leaveType);
        }

        // scope 控制数据范围
        Set<String> allowedEmployeeIds = resolveEmployeeIdsByScope(scope, employeeId);
        if (allowedEmployeeIds != null) {
            if (allowedEmployeeIds.isEmpty()) {
                return new Page<>(page, pageSize, 0);
            }
            qw.in("employee_id", allowedEmployeeIds);
        }

        qw.orderByAsc("start_date");
        IPage<LeaveRequest> result = leaveRequestMapper.selectPage(new Page<>(page, pageSize), qw);
        List<LeaveRequest> records = result.getRecords();

        // 批量查员工姓名和部门名
        Map<String, String> nameMap = batchFetchEmployeeNames(
                records.stream().map(LeaveRequest::getEmployeeId).collect(Collectors.toSet()));
        Map<String, String> deptMap = batchFetchDepartmentNames(
                records.stream().map(LeaveRequest::getDepartmentId).filter(Objects::nonNull).collect(Collectors.toSet()));

        // 转换为 Map 列表
        List<Map<String, Object>> mapList = records.stream().map(lr -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", lr.getId());
            m.put("employeeId", lr.getEmployeeId());
            m.put("employeeName", nameMap.getOrDefault(lr.getEmployeeId(), ""));
            m.put("departmentId", lr.getDepartmentId());
            m.put("departmentName", deptMap.getOrDefault(lr.getDepartmentId(), ""));
            m.put("leaveType", lr.getLeaveType());
            m.put("startDate", lr.getStartDate());
            m.put("endDate", lr.getEndDate());
            m.put("durationDays", lr.getDurationDays());
            m.put("reason", lr.getReason());
            m.put("status", lr.getStatus());
            m.put("approverId", lr.getApproverId());
            m.put("approveTime", lr.getApproveTime());
            m.put("approveComment", lr.getApproveComment());
            m.put("createdAt", lr.getCreatedAt());
            return m;
        }).collect(Collectors.toList());

        IPage<Map<String, Object>> mapPage = new Page<>(page, pageSize, result.getTotal());
        mapPage.setRecords(mapList);
        return mapPage;
    }

    @Override
    public List<Map<String, Object>> balance(String employeeId, Integer year) {
        int targetYear = year == null ? LocalDate.now().getYear() : year;
        return leaveBalanceService.list(employeeId, targetYear).stream().map(b -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("leaveType", b.getLeaveType());
            m.put("year", b.getYear());
            m.put("totalDays", b.getTotalDays());
            m.put("usedDays", b.getUsedDays());
            m.put("remainingDays", b.remainingDays());
            return m;
        }).collect(Collectors.toList());
    }

    /** 与 pending / approved 的请假区间重叠则返回那一条（至多返回一条，按创建时间倒序）。 */
    private LeaveRequest findOverlapping(String employeeId, LocalDate start, LocalDate end, String excludeId) {
        return leaveRequestMapper.selectOne(new QueryWrapper<LeaveRequest>()
                .eq("employee_id", employeeId)
                .in("status", OPEN_STATUSES)
                .le("start_date", end.toString())
                .ge("end_date", start.toString())
                .ne(excludeId != null, "id", excludeId)
                .orderByDesc("created_at")
                .last("LIMIT 1"));
    }

    private String resolveDepartmentId(String employeeId) {
        try {
            Result<EmployeeInternalDTO> r = employeeFeignClient.getById(employeeId);
            if (r != null && r.getData() != null) {
                return r.getData().getDepartmentId();
            }
        } catch (Exception e) {
            log.warn("Feign 查员工失败，departId 留空: {}", e.getMessage());
        }
        return null;
    }

    private static LocalDate parseDate(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new BusinessException("请填写" + field);
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw new BusinessException(field + "格式应为 yyyy-MM-dd");
        }
    }

    private static String plain(BigDecimal value) {
        BigDecimal v = (value == null ? BigDecimal.ZERO : value).stripTrailingZeros();
        return v.scale() <= 0 ? v.toBigInteger().toString() : v.toPlainString();
    }

    /**
     * 根据 scope 确定可见的员工 ID 集合。
     * scope=1 → 仅自身
     * scope=2 → 当前员工所在部门及子部门的所有员工
     * scope=3 → 全公司（返回 null）
     */
    private Set<String> resolveEmployeeIdsByScope(int scope, String employeeId) {
        try {
            if (scope == 1) {
                return Set.of(employeeId);
            }

            if (scope == 2) {
                Result<EmployeeInternalDTO> empR = employeeFeignClient.getById(employeeId);
                if (empR == null || empR.getData() == null || empR.getData().getDepartmentId() == null) {
                    log.warn("查员工部门失败或无部门: employeeId={}", employeeId);
                    return Set.of(employeeId);
                }
                String myDeptId = empR.getData().getDepartmentId();
                return resolveDeptEmployeeIds(myDeptId);
            }

            if (scope == 3) {
                return null; // 全公司
            }

            return Set.of(employeeId);
        } catch (Exception e) {
            log.warn("解析员工范围失败, fallback 到仅个人: {}", e.getMessage());
            return Set.of(employeeId);
        }
    }

    private Set<String> resolveDeptEmployeeIds(String deptId) {
        try {
            Result<List<String>> subDeptR = departmentFeignClient.getSubDeptIds(deptId);
            List<String> deptIds = new ArrayList<>();
            deptIds.add(deptId);
            if (subDeptR != null && subDeptR.getData() != null) {
                deptIds.addAll(subDeptR.getData());
            }

            Result<List<String>> empR = employeeFeignClient.getEmployeeIdsByDepts(deptIds);
            if (empR != null && empR.getData() != null) {
                return new LinkedHashSet<>(empR.getData());
            }
        } catch (Exception e) {
            log.warn("查部门员工失败: deptId={}, msg={}", deptId, e.getMessage());
        }
        return Collections.emptySet();
    }

    private Map<String, String> batchFetchEmployeeNames(Set<String> empIds) {
        Map<String, String> nameMap = new LinkedHashMap<>();
        if (empIds.isEmpty()) return nameMap;

        for (String eid : empIds) {
            if (eid == null || eid.isBlank()) continue;
            try {
                Result<EmployeeInternalDTO> r = employeeFeignClient.getById(eid);
                if (r != null && r.getData() != null) {
                    nameMap.put(eid, r.getData().getRealName());
                }
            } catch (Exception e) {
                log.debug("查员工姓名失败: employeeId={}, msg={}", eid, e.getMessage());
            }
        }
        return nameMap;
    }

    private Map<String, String> batchFetchDepartmentNames(Set<String> deptIds) {
        Map<String, String> deptMap = new LinkedHashMap<>();
        if (deptIds.isEmpty()) return deptMap;

        for (String did : deptIds) {
            if (did == null || did.isBlank()) continue;
            try {
                Result<DepartmentInternalDTO> r = departmentFeignClient.getById(did);
                if (r != null && r.getData() != null) {
                    deptMap.put(did, r.getData().getName());
                }
            } catch (Exception e) {
                log.debug("查部门名失败: deptId={}, msg={}", did, e.getMessage());
            }
        }
        return deptMap;
    }
}
