package com.example.oa.business.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.oa.business.mapper.LeaveApprovalStepMapper;
import com.example.oa.business.pojo.dto.NotificationPublishDTO;
import com.example.oa.business.pojo.entity.LeaveApprovalStep;
import com.example.oa.business.pojo.entity.LeaveRequest;
import com.example.oa.business.pojo.vo.LeaveChainStepVO;
import com.example.oa.business.semantic.dto.ApprovalChainRequest;
import com.example.oa.business.semantic.service.ApprovalChainService;
import com.example.oa.business.semantic.service.PeopleDirectory;
import com.example.oa.business.semantic.support.Json;
import com.example.oa.business.semantic.vo.ApprovalChainVO;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.utils.TokenUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 请假审批链的落地（B60）：**提交时快照、逐级推进、字段补全、逐级通知**。
 * <p>
 * 与 {@link ApprovalChainService} 的分工：那边只回答"这单要经过谁"（不改语义），
 * 这边负责把它落到 {@code leave_request.chain_json} + {@code leave_approval_step}，
 * 并在"提交 / 过级"两个时机通知该级的候选人。
 * <p>
 * 历史单（{@code chain_json IS NULL}）不经过这里——老单没有 step 行，走 {@code LeaveServiceImpl} 的旧逻辑。
 */
@Slf4j
@Service
public class LeaveApprovalService {

    private static final DateTimeFormatter DB_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final ApprovalChainService chainService;
    private final PeopleDirectory directory;
    private final LeaveApprovalStepMapper stepMapper;
    private final NotificationService notificationService;

    public LeaveApprovalService(ApprovalChainService chainService,
                                PeopleDirectory directory,
                                LeaveApprovalStepMapper stepMapper,
                                NotificationService notificationService) {
        this.chainService = chainService;
        this.directory = directory;
        this.stepMapper = stepMapper;
        this.notificationService = notificationService;
    }

    /** 候选人（员工 id / 工号 / 姓名 / 部门 / 账号 id；账号 id 只用于发通知，不入快照）。 */
    public record Candidate(String employeeId, String employeeNo, String realName, String deptName, String userId) {
    }

    /** 计划中的一级。 */
    public record PlannedStep(int level, String approver, String label, String mode,
                              List<Candidate> candidates) {
    }

    /** 计划：级序 + 可直接落库的 {@code chain_json}。 */
    public record Plan(List<PlannedStep> steps, String chainJson, List<String> warnings) {
    }

    /** {@code candidates_json} 里存一项。 */
    public record SnapshotCandidate(String employeeId, String employeeNo, String realName, String deptName) {
    }

    // ------------------------------------------------------------------ 提交

    /**
     * 按 {@code semantic_rule} 算链并解析出具体候选人。
     * <p>
     * 链为空或 {@code incomplete} → 直接拒单（{@code code=0}）：不许落一张没人能批的单。
     *
     * @param days 单次请假天数（日历天，与 {@code duration_days} 同口径）
     */
    public Plan plan(String employeeId, String leaveType, int days, String startDate) {
        PeopleDirectory.Employee applicant = directory.byId(employeeId);
        if (applicant == null) {
            throw new BusinessException("申请人不存在，无法计算审批链");
        }

        ApprovalChainRequest request = new ApprovalChainRequest();
        request.setEmployeeNo(applicant.employeeNo());
        request.setLeaveType(leaveType);
        request.setDays(days);
        request.setStartDate(startDate);

        // 约束规则（天数 ≤0）会在这里抛 BusinessException，文案就是规则原话
        ApprovalChainVO chain = chainService.resolve(request);

        if (chain.getSteps() == null || chain.getSteps().isEmpty() || chain.isIncomplete()) {
            throw new BusinessException(incompleteMessage(chain));
        }

        List<PlannedStep> steps = new ArrayList<>();
        for (ApprovalChainVO.Step step : chain.getSteps()) {
            List<Candidate> candidates = new ArrayList<>();
            for (ApprovalChainVO.Candidate candidate : step.getCandidates()) {
                PeopleDirectory.Employee person = directory.byNo(candidate.getEmployeeNo());
                if (person == null) {
                    log.warn("审批链候选人不在员工表: employeeNo={}", candidate.getEmployeeNo());
                    continue;
                }
                candidates.add(new Candidate(person.id(), person.employeeNo(), person.realName(),
                        candidate.getDeptName(), person.userId()));
            }
            if (candidates.isEmpty()) {
                throw new BusinessException("未配置审批人：第 " + step.getLevel() + " 级「"
                        + step.getLabel() + "」的候选人已不在职，请先补齐组织架构");
            }
            steps.add(new PlannedStep(step.getLevel(), step.getApprover(), step.getLabel(),
                    step.getMode(), candidates));
        }

        return new Plan(steps, chainJson(steps, chain.getWarnings()), chain.getWarnings());
    }

    /** 写 step 行：第 1 级 pending，其余 waiting。 */
    public void insertSteps(String leaveId, Plan plan) {
        String now = LocalDateTime.now().format(DB_DT);
        for (PlannedStep step : plan.steps()) {
            LeaveApprovalStep row = new LeaveApprovalStep();
            row.setId(TokenUtil.newUuid());
            row.setLeaveId(leaveId);
            row.setLevel(step.level());
            row.setApproverType(step.approver());
            row.setLabel(step.label());
            row.setCandidatesJson(Json.write(step.candidates().stream()
                    .map(c -> new SnapshotCandidate(c.employeeId(), c.employeeNo(), c.realName(), c.deptName()))
                    .toList()));
            row.setDecision(step.level() == 1 ? LeaveApprovalStep.PENDING : LeaveApprovalStep.WAITING);
            row.setCreatedAt(now);
            row.setUpdatedAt(now);
            stepMapper.insert(row);
        }
    }

    // ------------------------------------------------------------------ 审批

    /** 取当前级那一行（没有 step 行 = 数据异常，返回 null 由调用方报错）。 */
    public LeaveApprovalStep currentStep(String leaveId, int currentLevel) {
        return stepMapper.selectOne(new QueryWrapper<LeaveApprovalStep>()
                .eq("leave_id", leaveId)
                .eq("level", currentLevel)
                .last("LIMIT 1"));
    }

    /** 该级是否已有人处理过（用于"该级已处理"）。 */
    public boolean decide(String leaveId, int level, boolean approved, String approverId, String comment) {
        int rows = stepMapper.decide(leaveId, level, approved ? LeaveApprovalStep.APPROVED : LeaveApprovalStep.REJECTED,
                approverId, truncate(comment, 500));
        return rows > 0;
    }

    /** 下一级 waiting → pending。 */
    public boolean activate(String leaveId, int level) {
        return stepMapper.activate(leaveId, level) > 0;
    }

    /** 驳回/撤回：当前级及之后全部 cancelled。 */
    public int cancelFrom(String leaveId, int fromLevel) {
        return stepMapper.cancelFrom(leaveId, fromLevel);
    }

    // ------------------------------------------------------------------ 校验/展示

    /** 当前登录人是否在该级候选人里（按 employee id，不看姓名）。 */
    public boolean isCandidate(LeaveApprovalStep step, String employeeId) {
        if (step == null || employeeId == null) {
            return false;
        }
        return snapshot(step).stream().anyMatch(c -> employeeId.equals(c.employeeId()));
    }

    /** 我是这张单任一已批/待批级的候选人（详情可见性用）。 */
    public boolean isInChain(String leaveId, String employeeId) {
        if (leaveId == null || employeeId == null) {
            return false;
        }
        return stepMapper.selectByLeave(leaveId).stream()
                .anyMatch(step -> snapshot(step).stream().anyMatch(c -> employeeId.equals(c.employeeId())));
    }

    /** 补全展示字段：{@code currentLabel} + {@code chain} + 三个姓名（批量，一次查完）。 */
    public void fillDisplay(List<LeaveRequest> records) {
        if (records == null || records.isEmpty()) {
            return;
        }
        fillPeopleNames(records);
        List<String> ids = records.stream().map(LeaveRequest::getId).filter(Objects::nonNull).toList();
        if (ids.isEmpty()) {
            return;
        }
        Map<String, List<LeaveApprovalStep>> byLeave = stepMapper.selectList(
                        new QueryWrapper<LeaveApprovalStep>().in("leave_id", ids).orderByAsc("level"))
                .stream().collect(Collectors.groupingBy(LeaveApprovalStep::getLeaveId, LinkedHashMap::new, Collectors.toList()));

        for (LeaveRequest leave : records) {
            List<LeaveApprovalStep> steps = byLeave.getOrDefault(leave.getId(), List.of());
            leave.setChain(chainView(steps));
            leave.setCurrentLabel(steps.stream()
                    .filter(s -> Objects.equals(s.getLevel(), leave.getCurrentLevel()))
                    .map(LeaveApprovalStep::getLabel)
                    .findFirst()
                    .orElse(null));
        }
    }

    /**
     * 回填申请人 / 部门 / 审批人姓名（B69）。
     * <p>
     * 一页最多 2 条 SQL（员工一条、部门一条）：申请人 id 与审批人 id 合并到同一个员工查询里，
     * 不按行查、不循环发 SQL。查不到就是 {@code null}，不填空串。
     */
    private void fillPeopleNames(List<LeaveRequest> records) {
        Set<String> employeeIds = new LinkedHashSet<>();
        Set<String> departmentIds = new LinkedHashSet<>();
        for (LeaveRequest leave : records) {
            employeeIds.add(leave.getEmployeeId());
            employeeIds.add(leave.getApproverId());
            departmentIds.add(leave.getDepartmentId());
        }
        Map<String, String> personNames = directory.employeeNames(employeeIds);
        Map<String, String> deptNames = directory.departmentNames(departmentIds);
        if (personNames == null) {
            personNames = Map.of();
        }
        if (deptNames == null) {
            deptNames = Map.of();
        }
        for (LeaveRequest leave : records) {
            leave.setEmployeeName(leave.getEmployeeId() == null ? null : personNames.get(leave.getEmployeeId()));
            leave.setApproverName(leave.getApproverId() == null ? null : personNames.get(leave.getApproverId()));
            leave.setDepartmentName(leave.getDepartmentId() == null ? null : deptNames.get(leave.getDepartmentId()));
        }
    }

    /** 详情：补全展示字段（单条）。 */
    public void fillDisplay(LeaveRequest leave) {
        if (leave != null) {
            fillDisplay(List.of(leave));
        }
    }

    private List<LeaveChainStepVO> chainView(List<LeaveApprovalStep> steps) {
        List<LeaveChainStepVO> out = new ArrayList<>();
        for (LeaveApprovalStep step : steps) {
            LeaveChainStepVO vo = new LeaveChainStepVO();
            vo.setLevel(step.getLevel());
            vo.setLabel(step.getLabel());
            vo.setDecision(step.getDecision());
            vo.setDecidedAt(step.getDecidedAt());
            vo.setComment(step.getComment());
            if (step.getDecidedBy() != null) {
                PeopleDirectory.Employee person = directory.byId(step.getDecidedBy());
                vo.setDecidedByName(person == null ? step.getDecidedBy() : person.realName());
            }
            out.add(vo);
        }
        return out;
    }

    // ------------------------------------------------------------------ 通知

    /** 提交后通知第 1 级候选人。 */
    public void notifyLevel(LeaveRequest leave, PlannedStep step) {
        notifyNames(leave, step.level(), step.label(),
                step.candidates().stream()
                        .map(c -> new SnapshotCandidate(c.employeeId(), c.employeeNo(), c.realName(), c.deptName()))
                        .toList());
    }

    /** 过级后通知下一级候选人（从快照读，不重新解析组织架构）。 */
    public void notifyStep(LeaveRequest leave, LeaveApprovalStep step) {
        notifyNames(leave, step.getLevel(), step.getLabel(), snapshot(step));
    }

    private void notifyNames(LeaveRequest leave, int level, String label, List<SnapshotCandidate> candidates) {
        try {
            Set<String> userIds = new LinkedHashSet<>();
            for (SnapshotCandidate candidate : candidates) {
                PeopleDirectory.Employee person = directory.byId(candidate.employeeId());
                if (person != null && person.userId() != null) {
                    userIds.add(person.userId());
                }
            }
            if (userIds.isEmpty()) {
                log.warn("请假审批通知无人可发: leaveId={}, level={}", leave.getId(), level);
                return;
            }
            NotificationPublishDTO dto = new NotificationPublishDTO();
            dto.setTitle("请假待审批");
            dto.setContent(String.format("你有一张请假单待审批（第 %d 级「%s」）：%s ~ %s，共 %s 天。",
                    level, label, leave.getStartDate(), leave.getEndDate(), plainDays(leave.getDurationDays())));
            dto.setType("notice");
            dto.setBizType("leave_approval");
            dto.setBizId(leave.getId());
            dto.setTargetType("specific");
            dto.setTargetMode("subordinates");
            dto.setTargetUserIds(new ArrayList<>(userIds));
            dto.setTargetInfo("请假审批通知");
            notificationService.publish(leave.getEmployeeId(), dto);
            log.info("请假审批通知已发: leaveId={}, level={}, 人数={}", leave.getId(), level, userIds.size());
        } catch (Exception e) {
            // 通知是副产品：发不出去只记日志，不能让提交/审批回滚
            log.warn("请假审批通知失败（不影响单据）: leaveId={}, level={}, msg={}",
                    leave.getId(), level, e.getMessage());
        }
    }

    // ------------------------------------------------------------------ 内部

    private List<SnapshotCandidate> snapshot(LeaveApprovalStep step) {
        if (step == null || step.getCandidatesJson() == null || step.getCandidatesJson().isBlank()) {
            return List.of();
        }
        try {
            List<SnapshotCandidate> list = Json.mapper().readValue(step.getCandidatesJson(),
                    Json.mapper().getTypeFactory().constructCollectionType(List.class, SnapshotCandidate.class));
            return list == null ? List.of() : list;
        } catch (Exception e) {
            log.warn("候选人快照解析失败: stepId={}, msg={}", step.getId(), e.getMessage());
            return List.of();
        }
    }

    private String chainJson(List<PlannedStep> steps, Collection<String> warnings) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("steps", steps.stream().map(step -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("level", step.level());
            m.put("approver", step.approver());
            m.put("label", step.label());
            m.put("mode", step.mode());
            m.put("candidates", step.candidates().stream().map(c -> {
                Map<String, Object> cm = new LinkedHashMap<>();
                cm.put("employeeId", c.employeeId());
                cm.put("employeeNo", c.employeeNo());
                cm.put("realName", c.realName());
                cm.put("deptName", c.deptName());
                return cm;
            }).toList());
            return m;
        }).toList());
        root.put("warnings", warnings == null ? List.of() : new ArrayList<>(warnings));
        return Json.write(root);
    }

    private static String incompleteMessage(ApprovalChainVO chain) {
        String detail = chain.getWarnings() == null ? null : chain.getWarnings().stream()
                .filter(w -> w.contains("无可用审批人") || w.contains("未配置") || w.contains("不在职"))
                .findFirst()
                .orElse(null);
        if (detail == null) {
            detail = "未匹配到可用的审批人";
        }
        return "未配置审批人：" + detail;
    }

    private static String plainDays(Double days) {
        if (days == null) {
            return "-";
        }
        return days == Math.rint(days) ? String.valueOf(days.intValue()) : String.valueOf(days);
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
