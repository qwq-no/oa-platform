package com.example.oa.business.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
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
import com.example.oa.business.semantic.service.PeopleDirectory;
import com.example.oa.business.service.AttendanceMakeupLifecycleService;
import com.example.oa.business.service.NotificationService;
import com.example.oa.business.support.AttendanceMakeupCandidates;
import com.example.oa.business.support.AttendanceMakeupStateMachine;
import com.example.oa.business.support.AttendanceWorkday;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.exception.PermissionDeniedException;
import com.example.oa.common.result.Result;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** B62 补卡闭环：发起校验（工作日/记录/请假/重复/上限）、审批插记录、撤销、扫描提醒幂等。 */
class AttendanceMakeupServiceImplTest {

    private AttendanceMakeupMapper makeupMapper;
    private AttendanceRecordMapper attendanceRecordMapper;
    private AttendanceTimeConfigMapper timeConfigMapper;
    private LeaveRequestMapper leaveRequestMapper;
    private NotificationMapper notificationMapper;
    private NotificationService notificationService;
    private EmployeeFeignClient employeeFeignClient;
    private DepartmentFeignClient departmentFeignClient;
    private AttendanceMakeupLifecycleService lifecycleService;
    private PeopleDirectory directory;
    private AttendanceMakeupServiceImpl service;

    @BeforeEach
    void setUp() {
        makeupMapper = mock(AttendanceMakeupMapper.class);
        attendanceRecordMapper = mock(AttendanceRecordMapper.class);
        timeConfigMapper = mock(AttendanceTimeConfigMapper.class);
        leaveRequestMapper = mock(LeaveRequestMapper.class);
        notificationMapper = mock(NotificationMapper.class);
        notificationService = mock(NotificationService.class);
        employeeFeignClient = mock(EmployeeFeignClient.class);
        departmentFeignClient = mock(DepartmentFeignClient.class);
        lifecycleService = mock(AttendanceMakeupLifecycleService.class);
        directory = mock(PeopleDirectory.class);
        service = new AttendanceMakeupServiceImpl(makeupMapper, attendanceRecordMapper, timeConfigMapper,
                leaveRequestMapper, notificationMapper, notificationService, employeeFeignClient,
                departmentFeignClient, lifecycleService, directory, 3);

        EmployeeInternalDTO self = new EmployeeInternalDTO();
        self.setId("E1");
        self.setUserId("u-1");
        self.setRealName("张三");
        self.setDepartmentId("d10");
        when(employeeFeignClient.getById("E1")).thenReturn(Result.success(self));
    }

    // ---------- 小工具 ----------

    /** 上一个月的第一个工作日（落在过去，避免"不能晚于今天"）。 */
    private static LocalDate lastMonthWorkday() {
        LocalDate d = LocalDate.now().minusMonths(1).withDayOfMonth(1);
        while (!AttendanceWorkday.isWorkday(d)) {
            d = d.plusDays(1);
        }
        return d;
    }

    /** 最近一个已经过去的周末。 */
    private static LocalDate lastWeekend() {
        LocalDate d = LocalDate.now().minusDays(1);
        while (AttendanceWorkday.isWorkday(d)) {
            d = d.minusDays(1);
        }
        return d;
    }

    private AttendanceMakeupApplyDTO applyDto(LocalDate date, String type, String reason) {
        AttendanceMakeupApplyDTO dto = new AttendanceMakeupApplyDTO();
        dto.setCheckDate(date.toString());
        dto.setCheckType(type);
        dto.setReason(reason);
        return dto;
    }

    private AttendanceMakeup existing(String status) {
        AttendanceMakeup m = new AttendanceMakeup();
        m.setId("M1");
        m.setEmployeeId("E1");
        m.setCheckDate(lastMonthWorkday().toString());
        m.setCheckType("check_in");
        m.setStatus(status);
        return m;
    }

    private AttendanceTimeConfig checkInConfig() {
        AttendanceTimeConfig cfg = new AttendanceTimeConfig();
        cfg.setId("tc-in");
        cfg.setType("check_in");
        cfg.setStartTime("07:00:00");
        cfg.setEndTime("09:30:00");
        cfg.setStatus(1);
        return cfg;
    }

    private AttendanceMakeupApproveDTO approveDto(boolean approved) {
        AttendanceMakeupApproveDTO dto = new AttendanceMakeupApproveDTO();
        dto.setApproved(approved);
        dto.setComment(approved ? "同意补卡" : "材料不足");
        return dto;
    }

    private void passPrechecks() {
        when(attendanceRecordMapper.selectCount(any())).thenReturn(0L);
        when(leaveRequestMapper.selectCount(any())).thenReturn(0L);
        when(makeupMapper.selectOne(any(QueryWrapper.class))).thenReturn(null);
        when(makeupMapper.countOpenInMonth(anyString(), anyString())).thenReturn(0);
        // B90：补卡记录校验要按卡类型落到具体时段配置，先给一个 check_in 配置
        when(timeConfigMapper.selectOne(any(QueryWrapper.class))).thenReturn(checkInConfig());
    }

    // ---------- 发起 ----------

    @Test
    void apply_rejects_future_date() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.apply("E1", applyDto(LocalDate.now().plusDays(3), "check_in", "忘记打卡")));
        assertEquals("补卡日期不能晚于今天", e.getMsg());
    }

    @Test
    void apply_rejects_non_workday() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.apply("E1", applyDto(lastWeekend(), "check_in", "忘记打卡")));
        assertEquals("补卡日期必须是工作日", e.getMsg());
    }

    @Test
    void apply_rejects_when_record_exists() {
        when(timeConfigMapper.selectOne(any(QueryWrapper.class))).thenReturn(checkInConfig());
        when(attendanceRecordMapper.selectCount(any())).thenReturn(1L);
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.apply("E1", applyDto(lastMonthWorkday(), "check_in", "忘记打卡")));
        assertEquals("该日已有打卡记录", e.getMsg());
    }

    /** B90：只打了上班卡（tc-in）时，补下班卡要通过校验，且记录校验必须带 time_config_id。 */
    @Test
    void apply_allows_makeup_of_other_card_and_scopes_record_check_to_card_type() {
        when(attendanceRecordMapper.selectCount(any())).thenReturn(0L);
        when(leaveRequestMapper.selectCount(any())).thenReturn(0L);
        when(makeupMapper.selectOne(any(QueryWrapper.class))).thenReturn(null);
        when(makeupMapper.countOpenInMonth(anyString(), anyString())).thenReturn(0);
        AttendanceTimeConfig outConfig = checkInConfig();
        outConfig.setId("tc-out");
        outConfig.setType("check_out");
        when(timeConfigMapper.selectOne(any(QueryWrapper.class))).thenReturn(outConfig);

        service.apply("E1", applyDto(lastMonthWorkday(), "check_out", "忘记打下班卡"));

        ArgumentCaptor<QueryWrapper<AttendanceRecord>> captor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(attendanceRecordMapper).selectCount(captor.capture());
        QueryWrapper<AttendanceRecord> wrapper = captor.getValue();
        assertTrue(wrapper.getSqlSegment().contains("time_config_id"),
                () -> "记录校验要按卡类型收敛: " + wrapper.getSqlSegment());
        assertTrue(wrapper.getParamNameValuePairs().containsValue("tc-out"),
                "记录校验要落到 check_out 的时段配置");
    }

    @Test
    void apply_rejects_when_covered_by_approved_leave() {
        when(timeConfigMapper.selectOne(any(QueryWrapper.class))).thenReturn(checkInConfig());
        when(attendanceRecordMapper.selectCount(any())).thenReturn(0L);
        when(leaveRequestMapper.selectCount(any())).thenReturn(1L);
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.apply("E1", applyDto(lastMonthWorkday(), "check_in", "忘记打卡")));
        assertEquals("该日在请假期间，无需补卡", e.getMsg());
    }

    @Test
    void apply_rejects_duplicate_open_request() {
        when(timeConfigMapper.selectOne(any(QueryWrapper.class))).thenReturn(checkInConfig());
        when(attendanceRecordMapper.selectCount(any())).thenReturn(0L);
        when(leaveRequestMapper.selectCount(any())).thenReturn(0L);
        when(makeupMapper.selectOne(any(QueryWrapper.class))).thenReturn(existing("pending"));
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.apply("E1", applyDto(lastMonthWorkday(), "check_in", "忘记打卡")));
        assertEquals("该日该类型已有补卡申请", e.getMsg());
    }

    @Test
    void apply_rejects_previously_rejected_request_with_friendly_message() {
        when(timeConfigMapper.selectOne(any(QueryWrapper.class))).thenReturn(checkInConfig());
        when(attendanceRecordMapper.selectCount(any())).thenReturn(0L);
        when(leaveRequestMapper.selectCount(any())).thenReturn(0L);
        when(makeupMapper.selectOne(any(QueryWrapper.class))).thenReturn(existing("rejected"));
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.apply("E1", applyDto(lastMonthWorkday(), "check_in", "忘记打卡")));
        assertTrue(e.getMsg().contains("已驳回"), e.getMsg());
    }

    @Test
    void apply_rejects_when_monthly_limit_reached() {
        when(timeConfigMapper.selectOne(any(QueryWrapper.class))).thenReturn(checkInConfig());
        when(attendanceRecordMapper.selectCount(any())).thenReturn(0L);
        when(leaveRequestMapper.selectCount(any())).thenReturn(0L);
        when(makeupMapper.selectOne(any(QueryWrapper.class))).thenReturn(null);
        when(makeupMapper.countOpenInMonth(anyString(), anyString())).thenReturn(3);
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.apply("E1", applyDto(lastMonthWorkday(), "check_in", "忘记打卡")));
        assertEquals("本月补卡次数已用完（3/3）", e.getMsg());
    }

    @Test
    void apply_success_inserts_pending_and_logs_and_returns_id() {
        passPrechecks();

        LocalDate date = lastMonthWorkday();
        String id = service.apply("E1", applyDto(date, "check_in", "忘记打卡"));

        ArgumentCaptor<AttendanceMakeup> captor = ArgumentCaptor.forClass(AttendanceMakeup.class);
        verify(makeupMapper).insert(captor.capture());
        AttendanceMakeup saved = captor.getValue();
        assertEquals(id, saved.getId());
        assertEquals("pending", saved.getStatus());
        assertEquals("check_in", saved.getCheckType());
        assertEquals(date.toString(), saved.getCheckDate());
        assertEquals("d10", saved.getDepartmentId());
        assertEquals("manual", saved.getSource());
        verify(lifecycleService).log(id, null, "pending", "E1", "employee", "提交补卡申请");
    }

    @Test
    void apply_rejects_bad_check_type_and_blank_reason() {
        BusinessException type = assertThrows(BusinessException.class,
                () -> service.apply("E1", applyDto(lastMonthWorkday(), "normal", "忘记打卡")));
        assertEquals("补卡类型只能是 check_in 或 check_out", type.getMsg());

        BusinessException reason = assertThrows(BusinessException.class,
                () -> service.apply("E1", applyDto(lastMonthWorkday(), "check_in", "  ")));
        assertEquals("请填写补卡原因", reason.getMsg());
    }

    // ---------- 可补卡清单 ----------

    private AttendanceTimeConfig timeConfig(String id, String type, String label, String start, String end) {
        AttendanceTimeConfig cfg = new AttendanceTimeConfig();
        cfg.setId(id);
        cfg.setType(type);
        cfg.setLabel(label);
        cfg.setStartTime(start);
        cfg.setEndTime(end);
        cfg.setSortOrder(1);
        cfg.setStatus(1);
        return cfg;
    }

    @Test
    void candidates_lists_items_and_reuses_month_counter() {
        when(timeConfigMapper.selectList(any())).thenReturn(List.of(
                timeConfig("tc-in", "check_in", "上午签到", "07:00:00", "09:30:00"),
                timeConfig("tc-out", "check_out", "下午签退", "17:00:00", "20:00:00")));

        AttendanceRecord todayRecord = new AttendanceRecord();
        todayRecord.setCheckInDate(LocalDate.now().toString());
        todayRecord.setTimeConfigId("tc-in");
        when(attendanceRecordMapper.selectList(any())).thenReturn(List.of(todayRecord));

        AttendanceMakeup yesterdayMakeup = new AttendanceMakeup();
        yesterdayMakeup.setCheckDate(LocalDate.now().minusDays(1).toString());
        yesterdayMakeup.setCheckType("check_in");
        when(makeupMapper.selectList(any())).thenReturn(List.of(yesterdayMakeup));
        when(leaveRequestMapper.selectList(any())).thenReturn(List.of());
        when(makeupMapper.countOpenInMonth("E1", YearMonth.now().toString())).thenReturn(2);

        Map<String, Object> result = service.candidates("E1", 7);

        assertEquals(7, result.get("days"));
        assertEquals(2, result.get("monthUsed"));
        assertEquals(3, result.get("monthlyLimit"));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) result.get("items");
        LocalDate today = LocalDate.now();
        for (Map<String, Object> item : items) {
            LocalDate date = LocalDate.parse((String) item.get("checkDate"));
            assertFalse(date.isAfter(today), "不该有未来日期");
            assertTrue(AttendanceWorkday.isWorkday(date), "不该有周末: " + date);
            assertEquals(AttendanceMakeupCandidates.weekdayLabel(date), item.get("weekday"));
            assertTrue(List.of("上班卡", "下班卡").contains(item.get("label")));
            assertFalse(((String) item.get("timeConfigLabel")).isBlank());
        }
        assertTrue(items.stream().noneMatch(i -> today.toString().equals(i.get("checkDate"))
                && "check_in".equals(i.get("checkType"))), "当天上班卡已打，不该再出现");
        assertTrue(items.stream().noneMatch(i -> today.minusDays(1).toString().equals(i.get("checkDate"))
                && "check_in".equals(i.get("checkType"))), "昨天已申请过上班卡补卡，不该再出现");
    }

    @Test
    void candidates_clamps_days_and_tolerates_missing_config() {
        when(timeConfigMapper.selectList(any())).thenReturn(List.of());

        Map<String, Object> result = service.candidates("E1", 500);

        assertEquals(90, result.get("days"));
        assertEquals(List.of(), result.get("items"));
        assertEquals(0, result.get("monthUsed"));
    }

    // ---------- 撤销 ----------

    @Test
    void cancel_rejects_other_peoples_request() {
        AttendanceMakeup makeup = existing("pending");
        makeup.setEmployeeId("E2");
        when(makeupMapper.selectById("M1")).thenReturn(makeup);

        PermissionDeniedException e = assertThrows(PermissionDeniedException.class,
                () -> service.cancel("M1", "E1", "employee", "撤销"));
        assertEquals("只能撤销自己的补卡申请", e.getMessage());
    }

    @Test
    void cancel_pending_transitions_and_logs() {
        when(makeupMapper.selectById("M1")).thenReturn(existing("pending"));
        when(makeupMapper.transitionCancel("M1", "pending")).thenReturn(1);

        service.cancel("M1", "E1", "employee", "不去补了");

        verify(makeupMapper).transitionCancel("M1", "pending");
        verify(lifecycleService).log("M1", "pending", "cancelled", "E1", "employee", "不去补了");
    }

    @Test
    void cancel_rejects_already_handled_request() {
        when(makeupMapper.selectById("M1")).thenReturn(existing("cancelled"));
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.cancel("M1", "E1", "employee", "再撤一次"));
        assertEquals("该申请已处理", e.getMsg());
    }

    // ---------- 审批 ----------

    @Test
    void approve_rejects_already_handled_request() {
        when(makeupMapper.selectById("M1")).thenReturn(existing("approved"));
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.approve("M1", "M1", "manager", approveDto(true)));
        assertEquals("该申请已处理", e.getMsg());
    }

    @Test
    void approve_rejects_non_direct_supervisor() {
        when(makeupMapper.selectById("M1")).thenReturn(existing("pending"));
        when(employeeFeignClient.getDirectSubordinateIds("M9")).thenReturn(Result.success(List.of("E2")));
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.approve("M1", "M9", "manager", approveDto(true)));
        assertEquals("只能审批直属下属的补卡", e.getMsg());
    }

    @Test
    void approve_success_inserts_makeup_record_at_midpoint_and_emits_event() {
        LocalDate date = lastMonthWorkday();
        AttendanceMakeup makeup = existing("pending");
        makeup.setCheckDate(date.toString());
        when(makeupMapper.selectById("M1")).thenReturn(makeup);
        when(employeeFeignClient.getDirectSubordinateIds("M1")).thenReturn(Result.success(List.of("E1")));
        when(timeConfigMapper.selectOne(any(QueryWrapper.class))).thenReturn(checkInConfig());
        when(makeupMapper.transitionApproval("M1", "pending", "approved", "M1", "同意补卡")).thenReturn(1);
        when(attendanceRecordMapper.selectCount(any())).thenReturn(0L);

        service.approve("M1", "M1", "manager", approveDto(true));

        ArgumentCaptor<AttendanceRecord> captor = ArgumentCaptor.forClass(AttendanceRecord.class);
        verify(attendanceRecordMapper).insert(captor.capture());
        AttendanceRecord record = captor.getValue();
        assertEquals("makeup", record.getCheckInType());
        assertEquals(date.toString(), record.getCheckInDate());
        assertEquals(date + " 08:15:00", record.getCheckInTime());
        assertEquals("tc-in", record.getTimeConfigId());
        assertNull(record.getCheckInIp(), "补卡不伪造真实 IP");
        verify(lifecycleService).log("M1", "pending", "approved", "M1", "manager", "同意补卡");
        verify(lifecycleService).emitApproved(makeup, "M1");
    }

    @Test
    void approve_reject_does_not_insert_record_and_logs() {
        when(makeupMapper.selectById("M1")).thenReturn(existing("pending"));
        when(employeeFeignClient.getDirectSubordinateIds("M1")).thenReturn(Result.success(List.of("E1")));
        when(makeupMapper.transitionApproval("M1", "pending", "rejected", "M1", "材料不足")).thenReturn(1);

        service.approve("M1", "M1", "manager", approveDto(false));

        verify(attendanceRecordMapper, never()).insert(any(AttendanceRecord.class));
        verify(lifecycleService, never()).emitApproved(any(), anyString());
        verify(lifecycleService).log("M1", "pending", "rejected", "M1", "manager", "材料不足");
    }

    @Test
    void approve_fails_when_time_config_missing_without_changing_status() {
        when(makeupMapper.selectById("M1")).thenReturn(existing("pending"));
        when(employeeFeignClient.getDirectSubordinateIds("M1")).thenReturn(Result.success(List.of("E1")));
        when(timeConfigMapper.selectOne(any(QueryWrapper.class))).thenReturn(null);
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.approve("M1", "M1", "manager", approveDto(true)));
        assertEquals("未找到 check_in 的考勤时段配置", e.getMsg());
        verify(makeupMapper, never()).transitionApproval(anyString(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void midpoint_is_0815_for_0730_to_0930() {
        AttendanceTimeConfig cfg = new AttendanceTimeConfig();
        cfg.setStartTime("07:00:00");
        cfg.setEndTime("09:30:00");
        assertEquals("08:15", AttendanceMakeupServiceImpl.midpoint(cfg));
    }

    // ---------- 扫描 ----------

    @Test
    void scan_publishes_one_reminder_per_employee_and_counts_gaps() {
        YearMonth month = YearMonth.now().minusMonths(1);
        int workdays = AttendanceWorkday.datesBetween(month.atDay(1), month.atEndOfMonth()).size();
        when(attendanceRecordMapper.selectList(any())).thenReturn(List.of());
        when(leaveRequestMapper.selectList(any())).thenReturn(List.of());
        when(notificationMapper.countTargetedByInfo(anyString(), anyString(), anyString())).thenReturn(0);

        AttendanceMakeupScanDTO dto = new AttendanceMakeupScanDTO();
        dto.setMonth(month.toString());
        dto.setEmployeeIds(List.of("E1"));
        Map<String, Object> result = service.scan(dto, "admin-1");

        assertEquals(month.toString(), result.get("month"));
        assertEquals(1, result.get("scanned"));
        assertEquals(1, result.get("withGap"));
        assertEquals(1, result.get("reminders"));
        assertEquals(workdays, result.get("totalGapDays"));

        ArgumentCaptor<NotificationPublishDTO> captor = ArgumentCaptor.forClass(NotificationPublishDTO.class);
        verify(notificationService).publish(eq("admin-1"), captor.capture());
        NotificationPublishDTO notice = captor.getValue();
        assertEquals("attendance_reminder", notice.getType());
        assertEquals("补卡提醒 " + month, notice.getTargetInfo());
        assertTrue(notice.getTitle().startsWith("你有 " + workdays + " 天缺卡待补"), notice.getTitle());
    }

    @Test
    void scan_skips_employee_already_reminded_this_month() {
        YearMonth month = YearMonth.now().minusMonths(1);
        when(attendanceRecordMapper.selectList(any())).thenReturn(List.of());
        when(leaveRequestMapper.selectList(any())).thenReturn(List.of());
        when(notificationMapper.countTargetedByInfo(anyString(), anyString(), eq("u-1"))).thenReturn(1);

        AttendanceMakeupScanDTO dto = new AttendanceMakeupScanDTO();
        dto.setMonth(month.toString());
        dto.setEmployeeIds(List.of("E1"));
        Map<String, Object> result = service.scan(dto, "admin-1");

        assertEquals(1, result.get("withGap"));
        assertEquals(0, result.get("reminders"));
        verify(notificationService, never()).publish(anyString(), any());
    }

    @Test
    void scan_all_employees_walks_department_tree() {
        YearMonth month = YearMonth.now().minusMonths(1);
        DepartmentInternalDTO root = new DepartmentInternalDTO();
        root.setId("d1");
        DepartmentInternalDTO child = new DepartmentInternalDTO();
        child.setId("d2");
        root.setChildren(List.of(child));
        when(departmentFeignClient.listAll()).thenReturn(Result.success(List.of(root)));
        when(employeeFeignClient.getEmployeeIdsByDepts(any())).thenReturn(Result.success(List.of("E1")));
        when(attendanceRecordMapper.selectList(any())).thenReturn(List.of());
        when(leaveRequestMapper.selectList(any())).thenReturn(List.of());
        when(notificationMapper.countTargetedByInfo(anyString(), anyString(), anyString())).thenReturn(0);

        AttendanceMakeupScanDTO dto = new AttendanceMakeupScanDTO();
        dto.setMonth(month.toString());
        Map<String, Object> result = service.scan(dto, "admin-1");

        assertEquals(1, result.get("scanned"));
        ArgumentCaptor<List<String>> deptCaptor = ArgumentCaptor.forClass(List.class);
        verify(employeeFeignClient).getEmployeeIdsByDepts(deptCaptor.capture());
        assertEquals(List.of("d1", "d2"), deptCaptor.getValue());
    }

    @Test
    void scan_rejects_future_month() {
        AttendanceMakeupScanDTO dto = new AttendanceMakeupScanDTO();
        dto.setMonth(YearMonth.now().plusMonths(1).toString());
        BusinessException e = assertThrows(BusinessException.class, () -> service.scan(dto, "admin-1"));
        assertEquals("不能扫描未来月份", e.getMsg());
    }

    // ---------- 列表展示字段（B80） ----------

    @Test
    void my_list_fills_employee_department_and_approver_names() {
        Page<AttendanceMakeup> page = new Page<>(1, 10, 1);
        page.setRecords(List.of(listed("M1", "E1", "d10", "E2")));
        when(makeupMapper.selectPage(any(), any())).thenReturn(page);
        when(directory.employeeNames(any())).thenReturn(Map.of("E1", "张三", "E2", "李四"));
        when(directory.departmentNames(any())).thenReturn(Map.of("d10", "产品研发部"));

        Map<String, Object> item = service.myList("E1", null, 1, 10).getRecords().get(0);

        assertEquals("张三", item.get("employeeName"));
        assertEquals("产品研发部", item.get("departmentName"));
        assertEquals("李四", item.get("approverName"));
        // 一页只发两条批量查询：申请人 id 与审批人 id 合并成一次
        ArgumentCaptor<Collection<String>> ids = ArgumentCaptor.forClass(Collection.class);
        verify(directory).employeeNames(ids.capture());
        assertEquals(List.of("E1", "E2"), new ArrayList<>(ids.getValue()), "申请人与审批人要合并成一条查询");
    }

    @Test
    void pending_list_keeps_approverName_null_before_decision() {
        Page<AttendanceMakeup> page = new Page<>(1, 10, 1);
        page.setRecords(List.of(listed("M2", "E3", "d20", null)));
        when(employeeFeignClient.getDirectSubordinateIds("E1")).thenReturn(Result.success(List.of("E3")));
        when(makeupMapper.selectPage(any(), any())).thenReturn(page);
        when(directory.employeeNames(any())).thenReturn(Map.of("E3", "王五"));
        when(directory.departmentNames(any())).thenReturn(Map.of("d20", "人事组"));

        Map<String, Object> item = service.pendingList("E1", 1, 10).getRecords().get(0);

        assertEquals("王五", item.get("employeeName"));
        assertEquals("人事组", item.get("departmentName"));
        assertNull(item.get("approverName"), "待审批单的审批人还没产生，必须是 null");
    }

    @Test
    void list_returns_null_names_when_directory_misses() {
        Page<AttendanceMakeup> page = new Page<>(1, 10, 1);
        page.setRecords(List.of(listed("M3", "E9", "d99", null)));
        when(makeupMapper.selectPage(any(), any())).thenReturn(page);
        when(directory.employeeNames(any())).thenReturn(Map.of());
        when(directory.departmentNames(any())).thenReturn(Map.of());

        Map<String, Object> item = service.myList("E9", null, 1, 10).getRecords().get(0);

        assertNull(item.get("employeeName"), "查不到就是 null，不填空串");
        assertNull(item.get("departmentName"));
        assertNull(item.get("approverName"));
    }

    private AttendanceMakeup listed(String id, String employeeId, String departmentId, String approverId) {
        AttendanceMakeup m = new AttendanceMakeup();
        m.setId(id);
        m.setEmployeeId(employeeId);
        m.setDepartmentId(departmentId);
        m.setApproverId(approverId);
        m.setCheckDate(lastMonthWorkday().toString());
        m.setCheckType("check_in");
        m.setReason("忘记打卡");
        m.setStatus(approverId == null
                ? AttendanceMakeupStateMachine.PENDING : AttendanceMakeupStateMachine.APPROVED);
        m.setCreatedAt("2026-12-01 09:00:00");
        return m;
    }
}
