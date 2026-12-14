package com.example.oa.business.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.oa.business.feign.DepartmentFeignClient;
import com.example.oa.business.feign.EmployeeFeignClient;
import com.example.oa.business.mapper.AttendanceMakeupMapper;
import com.example.oa.business.mapper.AttendanceRecordMapper;
import com.example.oa.business.mapper.AttendanceTimeConfigMapper;
import com.example.oa.business.mapper.LeaveRequestMapper;
import com.example.oa.business.mapper.NotificationMapper;
import com.example.oa.business.pojo.dto.AttendanceMakeupApplyDTO;
import com.example.oa.business.pojo.dto.AttendanceMakeupApproveDTO;
import com.example.oa.business.pojo.dto.AttendanceMakeupScanDTO;
import com.example.oa.business.pojo.dto.DepartmentInternalDTO;
import com.example.oa.business.pojo.dto.EmployeeInternalDTO;
import com.example.oa.business.pojo.dto.NotificationPublishDTO;
import com.example.oa.business.pojo.entity.AttendanceMakeup;
import com.example.oa.business.pojo.entity.AttendanceRecord;
import com.example.oa.business.pojo.entity.AttendanceTimeConfig;
import com.example.oa.business.pojo.entity.LeaveRequest;
import com.example.oa.business.semantic.service.PeopleDirectory;
import com.example.oa.business.service.AttendanceMakeupLifecycleService;
import com.example.oa.business.service.AttendanceMakeupService;
import com.example.oa.business.service.NotificationService;
import com.example.oa.business.support.AttendanceMakeupCandidates;
import com.example.oa.business.support.AttendanceMakeupStateMachine;
import com.example.oa.business.support.AttendanceWorkday;
import com.example.oa.business.support.LeaveStateMachine;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.exception.PermissionDeniedException;
import com.example.oa.common.result.Result;
import com.example.oa.common.utils.TokenUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * 考勤补卡闭环（B62）。
 * <p>
 * 关键口径：
 * <ul>
 *   <li>缺卡 = 工作日 − 当天已有任何 attendance_record − 已批准/已归档请假覆盖；
 *       与 {@code AttendanceServiceImpl.monthly} 用同一个 {@link AttendanceWorkday}，不另写一套；</li>
 *   <li>扫描**只发提醒**，不建单；每人每月一条（按 notification_user 留痕判定幂等）；</li>
 *   <li>审批通过插 {@code attendance_record(check_in_type='makeup')}，时间取配置时段中点，避免算迟到；</li>
 *   <li>月统计口径不动：记录存在 → checkedDays 自然 +1、absentDays 自然 −1。</li>
 * </ul>
 */
@Slf4j
@Service
public class AttendanceMakeupServiceImpl implements AttendanceMakeupService {

    static final String REMINDER_TYPE = "attendance_reminder";
    static final String REMINDER_TARGET_PREFIX = "补卡提醒 ";
    private static final String CHECK_IN = "check_in";
    private static final String CHECK_OUT = "check_out";
    private static final List<String> OPEN_STATUSES =
            List.of(AttendanceMakeupStateMachine.PENDING, AttendanceMakeupStateMachine.APPROVED);
    private static final List<String> LEAVE_EFFECTIVE = List.of(LeaveStateMachine.APPROVED, LeaveStateMachine.CLOSED);

    private static final DateTimeFormatter DB_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter MD = DateTimeFormatter.ofPattern("MM-dd");

    private final AttendanceMakeupMapper makeupMapper;
    private final AttendanceRecordMapper attendanceRecordMapper;
    private final AttendanceTimeConfigMapper timeConfigMapper;
    private final LeaveRequestMapper leaveRequestMapper;
    private final NotificationMapper notificationMapper;
    private final NotificationService notificationService;
    private final EmployeeFeignClient employeeFeignClient;
    private final DepartmentFeignClient departmentFeignClient;
    private final AttendanceMakeupLifecycleService lifecycleService;
    private final PeopleDirectory directory;
    private final int monthlyLimit;

    public AttendanceMakeupServiceImpl(AttendanceMakeupMapper makeupMapper,
                                       AttendanceRecordMapper attendanceRecordMapper,
                                       AttendanceTimeConfigMapper timeConfigMapper,
                                       LeaveRequestMapper leaveRequestMapper,
                                       NotificationMapper notificationMapper,
                                       NotificationService notificationService,
                                       EmployeeFeignClient employeeFeignClient,
                                       DepartmentFeignClient departmentFeignClient,
                                       AttendanceMakeupLifecycleService lifecycleService,
                                       PeopleDirectory directory,
                                       @Value("${attendance.makeup.monthly-limit:3}") int monthlyLimit) {
        this.makeupMapper = makeupMapper;
        this.attendanceRecordMapper = attendanceRecordMapper;
        this.timeConfigMapper = timeConfigMapper;
        this.leaveRequestMapper = leaveRequestMapper;
        this.notificationMapper = notificationMapper;
        this.notificationService = notificationService;
        this.employeeFeignClient = employeeFeignClient;
        this.departmentFeignClient = departmentFeignClient;
        this.lifecycleService = lifecycleService;
        this.directory = directory;
        this.monthlyLimit = monthlyLimit;
    }

    // ------------------------------------------------------------------ 扫描

    @Override
    @Transactional
    public Map<String, Object> scan(AttendanceMakeupScanDTO dto, String operatorId) {
        YearMonth month = resolveScanMonth(dto == null ? null : dto.getMonth());
        List<String> employees = resolveTargetEmployees(dto == null ? null : dto.getEmployeeIds());

        int withGap = 0;
        int reminders = 0;
        int totalGapDays = 0;
        String monthText = month.toString();
        String targetInfo = REMINDER_TARGET_PREFIX + monthText;

        for (String employeeId : employees) {
            List<LocalDate> gaps = gapDates(employeeId, month);
            if (gaps.isEmpty()) {
                continue;
            }
            withGap++;
            totalGapDays += gaps.size();

            EmployeeInternalDTO employee = fetchEmployee(employeeId);
            String userId = employee == null ? null : employee.getUserId();
            if (userId == null || userId.isBlank()) {
                log.warn("缺卡员工无账号，跳过提醒: employeeId={}, gapDays={}", employeeId, gaps.size());
                continue;
            }

            // 幂等：同月已给该用户发过提醒就不再发（多轮补卡不重复打扰）
            if (notificationMapper.countTargetedByInfo(REMINDER_TYPE, targetInfo, userId) > 0) {
                log.debug("同月提醒已存在，跳过: employeeId={}, month={}", employeeId, monthText);
                continue;
            }

            NotificationPublishDTO notice = new NotificationPublishDTO();
            notice.setTitle(String.format("你有 %d 天缺卡待补", gaps.size()));
            notice.setContent(reminderContent(monthText, gaps));
            notice.setType(REMINDER_TYPE);
            notice.setTargetType("specific");
            notice.setTargetMode("subordinates");
            notice.setTargetUserIds(List.of(userId));
            notice.setTargetInfo(targetInfo);
            notificationService.publish(operatorId, notice);
            reminders++;
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("month", monthText);
        result.put("scanned", employees.size());
        result.put("withGap", withGap);
        result.put("reminders", reminders);
        result.put("totalGapDays", totalGapDays);
        log.info("补卡扫描: month={}, scanned={}, withGap={}, reminders={}, totalGapDays={}",
                monthText, employees.size(), withGap, reminders, totalGapDays);
        return result;
    }

    /** 某人某月的缺卡日期（升序）。规则与 monthly 完全一致。 */
    private List<LocalDate> gapDates(String employeeId, YearMonth month) {
        Set<LocalDate> workDates = AttendanceWorkday.workDatesOfMonth(month, LocalDate.now());
        if (workDates.isEmpty()) {
            return List.of();
        }
        LocalDate first = month.atDay(1);
        LocalDate last = month.atEndOfMonth();

        Set<LocalDate> gaps = new TreeSet<>(workDates);

        List<AttendanceRecord> records = attendanceRecordMapper.selectList(
                new QueryWrapper<AttendanceRecord>()
                        .eq("employee_id", employeeId)
                        .between("check_in_date", first.toString(), last.toString()));
        for (AttendanceRecord rec : records) {
            gaps.remove(parseRecordDate(rec.getCheckInDate()));
        }

        List<LeaveRequest> leaves = leaveRequestMapper.selectList(
                new QueryWrapper<LeaveRequest>()
                        .eq("employee_id", employeeId)
                        .in("status", LEAVE_EFFECTIVE)
                        .le("start_date", last.toString())
                        .ge("end_date", first.toString()));
        for (LeaveRequest leave : leaves) {
            LocalDate from = LocalDate.parse(leave.getStartDate());
            LocalDate to = LocalDate.parse(leave.getEndDate());
            if (from.isBefore(first)) from = first;
            if (to.isAfter(last)) to = last;
            for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
                gaps.remove(d);
            }
        }
        return new ArrayList<>(gaps);
    }

    private static LocalDate parseRecordDate(String value) {
        String text = value == null ? "" : value;
        return LocalDate.parse(text.length() > 10 ? text.substring(0, 10) : text);
    }

    private YearMonth resolveScanMonth(String month) {
        YearMonth target;
        if (month == null || month.isBlank()) {
            target = YearMonth.now().minusMonths(1);
        } else {
            try {
                target = YearMonth.parse(month);
            } catch (DateTimeParseException e) {
                throw new BusinessException("月份格式应为 YYYY-MM");
            }
        }
        if (target.isAfter(YearMonth.now())) {
            throw new BusinessException("不能扫描未来月份");
        }
        return target;
    }

    /** employeeIds 为空 = 全员（部门树 → 部门员工 ID）。 */
    private List<String> resolveTargetEmployees(List<String> employeeIds) {
        if (employeeIds != null && !employeeIds.isEmpty()) {
            return new ArrayList<>(new LinkedHashSet<>(employeeIds));
        }
        Set<String> deptIds = new LinkedHashSet<>();
        try {
            Result<List<DepartmentInternalDTO>> r = departmentFeignClient.listAll();
            if (r != null && r.getData() != null) {
                for (DepartmentInternalDTO d : r.getData()) {
                    collectDeptIds(d, deptIds);
                }
            }
        } catch (Exception e) {
            log.warn("Feign 查部门树失败: {}", e.getMessage());
            throw new BusinessException("查部门树失败，无法扫描全员");
        }
        if (deptIds.isEmpty()) {
            return List.of();
        }
        try {
            Result<List<String>> r = employeeFeignClient.getEmployeeIdsByDepts(new ArrayList<>(deptIds));
            if (r != null && r.getData() != null) {
                return new ArrayList<>(new LinkedHashSet<>(r.getData()));
            }
        } catch (Exception e) {
            log.warn("Feign 查部门员工失败: {}", e.getMessage());
            throw new BusinessException("查部门员工失败，无法扫描全员");
        }
        return List.of();
    }

    private static void collectDeptIds(DepartmentInternalDTO dept, Set<String> out) {
        if (dept == null || dept.getId() == null) {
            return;
        }
        out.add(dept.getId());
        if (dept.getChildren() != null) {
            for (DepartmentInternalDTO child : dept.getChildren()) {
                collectDeptIds(child, out);
            }
        }
    }

    private static String reminderContent(String month, List<LocalDate> gaps) {
        String dates = gaps.stream().map(d -> MD.format(d)).collect(Collectors.joining("、"));
        return String.format("%s 有 %d 天缺卡：%s。请发起补卡，每人每月上限 3 次。",
                month, gaps.size(), dates);
    }

    // ------------------------------------------------------------------ 可补卡清单

    @Override
    public Map<String, Object> candidates(String employeeId, Integer days) {
        int window = AttendanceMakeupCandidates.normalizeDays(days);
        LocalDate today = LocalDate.now();
        LocalDate from = AttendanceMakeupCandidates.windowStart(today, window);

        Map<String, AttendanceMakeupCandidates.Card> cardByType = resolveActiveCards();

        // 已有打卡：按 time_config_id 区分是上班卡还是下班卡
        Set<String> recorded = new HashSet<>();
        List<AttendanceRecord> records = attendanceRecordMapper.selectList(
                new QueryWrapper<AttendanceRecord>()
                        .eq("employee_id", employeeId)
                        .between("check_in_date", from.toString(), today.toString()));
        for (AttendanceRecord rec : records) {
            recorded.add(AttendanceMakeupCandidates.recordKey(
                    parseRecordDate(rec.getCheckInDate()), rec.getTimeConfigId()));
        }

        // 已申请过补卡：任何状态都算（apply() 对已申请过的日期/类型一律拒绝，列出来也点不动）
        Set<String> applied = new HashSet<>();
        List<AttendanceMakeup> makes = makeupMapper.selectList(new QueryWrapper<AttendanceMakeup>()
                .eq("employee_id", employeeId)
                .between("check_date", from.toString(), today.toString()));
        for (AttendanceMakeup makeup : makes) {
            applied.add(AttendanceMakeupCandidates.applyKey(
                    LocalDate.parse(makeup.getCheckDate()), makeup.getCheckType()));
        }

        List<Map<String, Object>> items = new ArrayList<>();
        for (AttendanceMakeupCandidates.Slot slot
                : AttendanceMakeupCandidates.build(today, window, cardByType,
                recorded, leaveCoveredDates(employeeId, from, today), applied)) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("checkDate", slot.checkDate().toString());
            item.put("weekday", AttendanceMakeupCandidates.weekdayLabel(slot.checkDate()));
            item.put("checkType", slot.checkType());
            item.put("label", slot.label());
            item.put("timeConfigLabel", slot.timeConfigLabel());
            items.add(item);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("monthUsed", monthUsed(employeeId, YearMonth.now()));
        result.put("monthlyLimit", monthlyLimit);
        result.put("days", window);
        result.put("items", items);
        return result;
    }

    /** 每个卡类型取一条生效配置（sort_order 最小），与 {@link #resolveTimeConfig} 同一口径。 */
    private Map<String, AttendanceMakeupCandidates.Card> resolveActiveCards() {
        List<AttendanceTimeConfig> configs = timeConfigMapper.selectList(
                new QueryWrapper<AttendanceTimeConfig>()
                        .in("type", List.of(CHECK_IN, CHECK_OUT))
                        .eq("status", 1)
                        .orderByAsc("sort_order"));
        Map<String, AttendanceMakeupCandidates.Card> cards = new LinkedHashMap<>();
        for (AttendanceTimeConfig config : configs) {
            cards.putIfAbsent(config.getType(), new AttendanceMakeupCandidates.Card(
                    config.getId(), config.getLabel(), config.getStartTime(), config.getEndTime()));
        }
        return cards;
    }

    /** 区间内被生效请假整天覆盖的日期（口径同 {@code gapDates} 的请假段）。 */
    private Set<LocalDate> leaveCoveredDates(String employeeId, LocalDate from, LocalDate to) {
        Set<LocalDate> dates = new HashSet<>();
        List<LeaveRequest> leaves = leaveRequestMapper.selectList(
                new QueryWrapper<LeaveRequest>()
                        .eq("employee_id", employeeId)
                        .in("status", LEAVE_EFFECTIVE)
                        .le("start_date", to.toString())
                        .ge("end_date", from.toString()));
        for (LeaveRequest leave : leaves) {
            LocalDate start = LocalDate.parse(leave.getStartDate());
            LocalDate end = LocalDate.parse(leave.getEndDate());
            if (start.isBefore(from)) start = from;
            if (end.isAfter(to)) end = to;
            for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
                dates.add(d);
            }
        }
        return dates;
    }

    /** 当月已用次数（pending + approved）——申请超限判断与候选展示共用这一个口径。 */
    private int monthUsed(String employeeId, YearMonth month) {
        return makeupMapper.countOpenInMonth(employeeId, month.toString());
    }

    // ------------------------------------------------------------------ 员工发起

    @Override
    @Transactional
    public String apply(String employeeId, AttendanceMakeupApplyDTO dto) {
        if (dto == null) {
            throw new BusinessException("请填写补卡信息");
        }
        LocalDate checkDate = parseDate(dto.getCheckDate());
        LocalDate today = LocalDate.now();

        // ① 工作日、且不晚于今天
        if (checkDate.isAfter(today)) {
            throw new BusinessException("补卡日期不能晚于今天");
        }
        if (!AttendanceWorkday.isWorkday(checkDate)) {
            throw new BusinessException("补卡日期必须是工作日");
        }

        // 类型对齐 attendance_time_config.type
        String checkType = dto.getCheckType() == null ? "" : dto.getCheckType().trim();
        if (!CHECK_IN.equals(checkType) && !CHECK_OUT.equals(checkType)) {
            throw new BusinessException("补卡类型只能是 check_in 或 check_out");
        }

        String reason = dto.getReason() == null ? null : dto.getReason().trim();
        if (reason == null || reason.isBlank()) {
            throw new BusinessException("请填写补卡原因");
        }
        if (reason.length() > 200) {
            throw new BusinessException("补卡原因不能超过 200 字");
        }

        // ② 该卡类型当天还没有记录：补卡是按卡补的，另一张卡已打不影响本卡
        //    （B90 前这里不带 time_config_id，导致"早上打了卡就补不了下班卡"）
        AttendanceTimeConfig cardConfig = resolveTimeConfig(checkType);
        if (attendanceRecordMapper.selectCount(new QueryWrapper<AttendanceRecord>()
                .eq("employee_id", employeeId)
                .eq("check_in_date", checkDate.toString())
                .eq("time_config_id", cardConfig.getId())) > 0) {
            throw new BusinessException("该日已有打卡记录");
        }

        // ③ 当天不在已批准请假期间
        if (coveredByApprovedLeave(employeeId, checkDate)) {
            throw new BusinessException("该日在请假期间，无需补卡");
        }

        // ④ 同 (员工,日期,类型) 不得已有单（唯一键兜底，撞了给友好文案）
        AttendanceMakeup existing = makeupMapper.selectOne(new QueryWrapper<AttendanceMakeup>()
                .eq("employee_id", employeeId)
                .eq("check_date", checkDate.toString())
                .eq("check_type", checkType)
                .last("LIMIT 1"));
        if (existing != null) {
            if (OPEN_STATUSES.contains(existing.getStatus())) {
                throw new BusinessException("该日该类型已有补卡申请");
            }
            throw new BusinessException("该日该类型此前已申请过（"
                    + statusLabel(existing.getStatus()) + "），如需重新申请请联系人事");
        }

        // ⑤ 月度上限（pending + approved 合计；与候选接口的 monthUsed 同一个方法）
        int used = monthUsed(employeeId, YearMonth.from(checkDate));
        if (used >= monthlyLimit) {
            throw new BusinessException(String.format("本月补卡次数已用完（%d/%d）", used, monthlyLimit));
        }

        String now = LocalDateTime.now().format(DB_DT);
        AttendanceMakeup makeup = new AttendanceMakeup();
        makeup.setId(TokenUtil.newUuid());
        makeup.setEmployeeId(employeeId);
        makeup.setDepartmentId(resolveDepartmentId(employeeId));
        makeup.setCheckDate(checkDate.toString());
        makeup.setCheckType(checkType);
        makeup.setReason(reason);
        makeup.setStatus(AttendanceMakeupStateMachine.PENDING);
        makeup.setSource("reminder".equals(dto.getSource()) ? "reminder" : "manual");
        makeup.setCreatedAt(now);
        makeup.setUpdatedAt(now);
        try {
            makeupMapper.insert(makeup);
        } catch (DuplicateKeyException e) {
            throw new BusinessException("该日该类型已有补卡申请");
        }

        lifecycleService.log(makeup.getId(), null, AttendanceMakeupStateMachine.PENDING,
                employeeId, "employee", "提交补卡申请");

        log.info("补卡申请成功: makeupId={}, employeeId={}, date={}, type={}",
                makeup.getId(), employeeId, checkDate, checkType);
        return makeup.getId();
    }

    @Override
    @Transactional
    public void cancel(String makeupId, String employeeId, String operatorRole, String reason) {
        AttendanceMakeup makeup = makeupMapper.selectById(makeupId);
        if (makeup == null) {
            throw new BusinessException("补卡申请不存在");
        }
        if (!Objects.equals(makeup.getEmployeeId(), employeeId)) {
            throw new PermissionDeniedException("只能撤销自己的补卡申请");
        }

        String fromStatus = makeup.getStatus();
        if (!AttendanceMakeupStateMachine.PENDING.equals(fromStatus)) {
            throw new BusinessException("该申请已处理");
        }
        AttendanceMakeupStateMachine.assertCanTransit(fromStatus, AttendanceMakeupStateMachine.CANCELLED);

        int rows = makeupMapper.transitionCancel(makeupId, fromStatus);
        if (rows == 0) {
            throw new BusinessException("该申请状态已变更，请刷新重试");
        }

        lifecycleService.log(makeupId, fromStatus, AttendanceMakeupStateMachine.CANCELLED,
                employeeId, operatorRole, reason);
        log.info("补卡撤销: makeupId={}, from={}, employeeId={}", makeupId, fromStatus, employeeId);
    }

    private boolean coveredByApprovedLeave(String employeeId, LocalDate date) {
        return leaveRequestMapper.selectCount(new QueryWrapper<LeaveRequest>()
                .eq("employee_id", employeeId)
                .in("status", LEAVE_EFFECTIVE)
                .le("start_date", date.toString())
                .ge("end_date", date.toString())) > 0;
    }

    // ------------------------------------------------------------------ 审批

    @Override
    @Transactional
    public void approve(String makeupId, String approverId, String operatorRole, AttendanceMakeupApproveDTO dto) {
        AttendanceMakeup makeup = makeupMapper.selectById(makeupId);
        if (makeup == null) {
            throw new BusinessException("补卡申请不存在");
        }
        if (!AttendanceMakeupStateMachine.PENDING.equals(makeup.getStatus())) {
            throw new BusinessException("该申请已处理");
        }

        // 权限：审批人必须是申请人的直属上级（与 61 请假审批同一套）
        if (approverId != null && !approverId.isBlank()) {
            try {
                Result<List<String>> r = employeeFeignClient.getDirectSubordinateIds(approverId);
                List<String> directSubIds = (r != null && r.getData() != null) ? r.getData() : List.of();
                if (!directSubIds.contains(makeup.getEmployeeId())) {
                    throw new BusinessException("只能审批直属下属的补卡");
                }
            } catch (BusinessException e) {
                throw e;
            } catch (Exception e) {
                log.warn("Feign 校验直属上级失败: {}", e.getMessage());
                throw new BusinessException("审批校验失败，请重试");
            }
        }

        boolean approved = dto != null && Boolean.TRUE.equals(dto.getApproved());
        String toStatus = approved ? AttendanceMakeupStateMachine.APPROVED : AttendanceMakeupStateMachine.REJECTED;
        AttendanceMakeupStateMachine.assertCanTransit(makeup.getStatus(), toStatus);

        // 通过前先确认能算出补记时间（配置缺失就直接失败，状态不变）
        AttendanceTimeConfig config = approved ? resolveTimeConfig(makeup.getCheckType()) : null;

        int rows = makeupMapper.transitionApproval(makeupId, AttendanceMakeupStateMachine.PENDING, toStatus,
                approverId, dto == null ? null : dto.getComment());
        if (rows == 0) {
            throw new BusinessException("该申请已处理");
        }

        lifecycleService.log(makeupId, AttendanceMakeupStateMachine.PENDING, toStatus,
                approverId, operatorRole, dto == null ? null : dto.getComment());

        if (approved) {
            insertMakeupRecord(makeup, config);
            lifecycleService.emitApproved(makeup, approverId);
        }

        log.info("补卡审批: makeupId={}, result={}, approverId={}", makeupId, toStatus, approverId);
    }

    /** 通过时补一条考勤记录：时间取配置时段中点，避免被算迟到/早退。 */
    private void insertMakeupRecord(AttendanceMakeup makeup, AttendanceTimeConfig config) {
        long exists = attendanceRecordMapper.selectCount(new QueryWrapper<AttendanceRecord>()
                .eq("employee_id", makeup.getEmployeeId())
                .eq("check_in_date", makeup.getCheckDate())
                .eq("time_config_id", config.getId()));
        if (exists > 0) {
            // 审批期间该时段已被打卡/补记：不再插第二条，审批本身仍然有效
            log.warn("补卡通过但记录已存在，跳过插入: makeupId={}, employeeId={}, date={}, config={}",
                    makeup.getId(), makeup.getEmployeeId(), makeup.getCheckDate(), config.getId());
            return;
        }

        String now = LocalDateTime.now().format(DB_DT);
        AttendanceRecord record = new AttendanceRecord();
        record.setId(TokenUtil.newUuid());
        record.setEmployeeId(makeup.getEmployeeId());
        record.setTimeConfigId(config.getId());
        record.setCheckInDate(makeup.getCheckDate());
        record.setCheckInTime(makeup.getCheckDate() + " " + midpoint(config) + ":00");
        record.setCheckInType("makeup");
        // 不伪造真实 IP：补卡不是现场打卡，客户端地址无意义
        record.setCheckInIp(null);
        record.setCreatedAt(now);
        try {
            attendanceRecordMapper.insert(record);
        } catch (DuplicateKeyException e) {
            log.warn("补卡记录并发已插入，跳过: makeupId={}", makeup.getId());
        }
    }

    private AttendanceTimeConfig resolveTimeConfig(String checkType) {
        AttendanceTimeConfig config = timeConfigMapper.selectOne(new QueryWrapper<AttendanceTimeConfig>()
                .eq("type", checkType)
                .eq("status", 1)
                .orderByAsc("sort_order")
                .last("LIMIT 1"));
        if (config == null) {
            throw new BusinessException("未找到 " + checkType + " 的考勤时段配置");
        }
        return config;
    }

    /** 时段中点：07:00–09:30 → 08:15。 */
    static String midpoint(AttendanceTimeConfig config) {
        LocalTime start = LocalTime.parse(config.getStartTime());
        LocalTime end = LocalTime.parse(config.getEndTime());
        long seconds = Duration.between(start, end).getSeconds();
        return start.plusSeconds(seconds / 2).format(DateTimeFormatter.ofPattern("HH:mm"));
    }

    // ------------------------------------------------------------------ 列表

    @Override
    public IPage<Map<String, Object>> myList(String employeeId, String status, int page, int pageSize) {
        QueryWrapper<AttendanceMakeup> qw = new QueryWrapper<AttendanceMakeup>()
                .eq("employee_id", employeeId)
                .eq(status != null && !status.isBlank(), "status", status)
                .orderByDesc("created_at");
        IPage<AttendanceMakeup> result = makeupMapper.selectPage(new Page<>(page, pageSize), qw);
        return toMapPage(result, page, pageSize);
    }

    @Override
    public IPage<Map<String, Object>> pendingList(String employeeId, int page, int pageSize) {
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
        if (directSubIds.isEmpty()) {
            return new Page<>(page, pageSize, 0);
        }
        IPage<AttendanceMakeup> result = makeupMapper.selectPage(new Page<>(page, pageSize),
                new QueryWrapper<AttendanceMakeup>()
                        .in("employee_id", directSubIds)
                        .eq("status", AttendanceMakeupStateMachine.PENDING)
                        .orderByAsc("created_at"));
        return toMapPage(result, page, pageSize);
    }

    /**
     * 出参补展示姓名（B80，口径照 B69 请假列表）。
     * <p>
     * 一页最多 2 条 SQL：申请人 id 与审批人 id 合并成一条员工查询、部门一条。
     * 查不到就是 {@code null}（不填空串），{@code approverId} 为空时 {@code approverName} 也为 {@code null}。
     */
    private IPage<Map<String, Object>> toMapPage(IPage<AttendanceMakeup> result, int page, int pageSize) {
        List<AttendanceMakeup> records = result.getRecords();
        Set<String> employeeIds = new LinkedHashSet<>();
        Set<String> departmentIds = new LinkedHashSet<>();
        for (AttendanceMakeup m : records) {
            employeeIds.add(m.getEmployeeId());
            employeeIds.add(m.getApproverId());
            departmentIds.add(m.getDepartmentId());
        }
        Map<String, String> personNames = records.isEmpty() ? Map.of() : directory.employeeNames(employeeIds);
        Map<String, String> deptNames = records.isEmpty() ? Map.of() : directory.departmentNames(departmentIds);

        List<Map<String, Object>> list = records.stream().map(m -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", m.getId());
            item.put("employeeId", m.getEmployeeId());
            item.put("employeeName", m.getEmployeeId() == null ? null : personNames.get(m.getEmployeeId()));
            item.put("departmentId", m.getDepartmentId());
            item.put("departmentName", m.getDepartmentId() == null ? null : deptNames.get(m.getDepartmentId()));
            item.put("checkDate", m.getCheckDate());
            item.put("checkType", m.getCheckType());
            item.put("reason", m.getReason());
            item.put("status", m.getStatus());
            item.put("approverId", m.getApproverId());
            item.put("approverName", m.getApproverId() == null ? null : personNames.get(m.getApproverId()));
            item.put("approveTime", m.getApproveTime());
            item.put("approveComment", m.getApproveComment());
            item.put("source", m.getSource());
            item.put("createdAt", m.getCreatedAt());
            return item;
        }).collect(Collectors.toList());

        IPage<Map<String, Object>> mapPage = new Page<>(page, pageSize, result.getTotal());
        mapPage.setRecords(list);
        return mapPage;
    }

    // ------------------------------------------------------------------ 小工具

    private EmployeeInternalDTO fetchEmployee(String employeeId) {
        try {
            Result<EmployeeInternalDTO> r = employeeFeignClient.getById(employeeId);
            return r == null ? null : r.getData();
        } catch (Exception e) {
            log.warn("Feign 查员工失败: employeeId={}, msg={}", employeeId, e.getMessage());
            return null;
        }
    }

    private String resolveDepartmentId(String employeeId) {
        EmployeeInternalDTO employee = fetchEmployee(employeeId);
        return employee == null ? null : employee.getDepartmentId();
    }

    private static LocalDate parseDate(String value) {
        if (value == null || value.isBlank()) {
            throw new BusinessException("请填写补卡日期");
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw new BusinessException("补卡日期格式应为 yyyy-MM-dd");
        }
    }

    private static String statusLabel(String status) {
        return switch (status == null ? "" : status) {
            case AttendanceMakeupStateMachine.APPROVED -> "已批准";
            case AttendanceMakeupStateMachine.REJECTED -> "已驳回";
            case AttendanceMakeupStateMachine.CANCELLED -> "已撤销";
            default -> "已处理";
        };
    }
}
