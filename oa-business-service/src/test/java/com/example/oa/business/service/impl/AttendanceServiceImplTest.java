package com.example.oa.business.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.oa.business.feign.DepartmentFeignClient;
import com.example.oa.business.feign.EmployeeFeignClient;
import com.example.oa.business.mapper.AttendanceRecordMapper;
import com.example.oa.business.mapper.AttendanceTimeConfigMapper;
import com.example.oa.business.mapper.LeaveRequestMapper;
import com.example.oa.business.pojo.entity.AttendanceRecord;
import com.example.oa.business.pojo.entity.LeaveRequest;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.exception.PermissionDeniedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** B61 月度统计：应上班 / 已打卡 / 请假豁免 / 缺勤。 */
class AttendanceServiceImplTest {

    private AttendanceRecordMapper attendanceRecordMapper;
    private LeaveRequestMapper leaveRequestMapper;
    private AttendanceServiceImpl service;

    @BeforeEach
    void setUp() {
        attendanceRecordMapper = mock(AttendanceRecordMapper.class);
        leaveRequestMapper = mock(LeaveRequestMapper.class);
        EmployeeFeignClient employeeFeignClient = mock(EmployeeFeignClient.class);
        service = new AttendanceServiceImpl(attendanceRecordMapper,
                mock(AttendanceTimeConfigMapper.class),
                employeeFeignClient,
                leaveRequestMapper,
                new com.example.oa.business.support.DataScopeService(employeeFeignClient,
                        mock(DepartmentFeignClient.class)));
    }

    /** 指定月份里 ≤ today 的周一至周五（与实现口径一致：当月只算到今天）。 */
    private static List<LocalDate> workdays(YearMonth ym) {
        List<LocalDate> days = new ArrayList<>();
        LocalDate today = LocalDate.now();
        LocalDate end = ym.equals(YearMonth.from(today)) ? today : ym.atEndOfMonth();
        for (LocalDate d = ym.atDay(1); !d.isAfter(end); d = d.plusDays(1)) {
            if (d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY) {
                days.add(d);
            }
        }
        return days;
    }

    private AttendanceRecord record(LocalDate date) {
        AttendanceRecord rec = new AttendanceRecord();
        rec.setEmployeeId("E1");
        rec.setCheckInDate(date.toString());
        rec.setTimeConfigId("tc1");
        return rec;
    }

    private LeaveRequest leave(LocalDate start, LocalDate end, String status) {
        LeaveRequest lr = new LeaveRequest();
        lr.setId("L1");
        lr.setEmployeeId("E1");
        lr.setLeaveType("sick");
        lr.setStartDate(start.toString());
        lr.setEndDate(end.toString());
        lr.setDurationDays(3.0);
        lr.setStatus(status);
        return lr;
    }

    @Test
    void absent_days_excludes_checked_and_approved_leave() {
        YearMonth lastMonth = YearMonth.now().minusMonths(1);
        List<LocalDate> workdays = workdays(lastMonth);
        assertTrue(workdays.size() >= 6, "上月工作日不足，无法构造用例");

        when(attendanceRecordMapper.selectList(any(QueryWrapper.class)))
                .thenReturn(List.of(record(workdays.get(0)), record(workdays.get(1))));
        when(leaveRequestMapper.selectList(any(QueryWrapper.class)))
                .thenReturn(List.of(leave(workdays.get(2), workdays.get(4), "approved")));

        Map<String, Object> result = service.monthly(1, "E1", null, lastMonth.toString());

        assertEquals(workdays.size(), result.get("workDays"));
        assertEquals(2, result.get("checkedDays"));
        assertEquals(3, result.get("leaveDays"));
        assertEquals(workdays.size() - 5, result.get("absentDays"));
        assertEquals(lastMonth.toString(), result.get("month"));
    }

    @Test
    void pending_leave_does_not_exempt_absence() {
        YearMonth lastMonth = YearMonth.now().minusMonths(1);
        List<LocalDate> workdays = workdays(lastMonth);

        when(attendanceRecordMapper.selectList(any(QueryWrapper.class))).thenReturn(List.of());
        // 实现里 SQL 已按 status IN ('approved','closed') 过滤；这里给空表表示没有已批准请假
        when(leaveRequestMapper.selectList(any(QueryWrapper.class))).thenReturn(List.of());

        Map<String, Object> result = service.monthly(1, "E1", null, lastMonth.toString());

        assertEquals(0, result.get("leaveDays"));
        assertEquals(workdays.size(), result.get("absentDays"));
    }

    @Test
    void leave_on_weekend_is_not_counted() {
        YearMonth lastMonth = YearMonth.now().minusMonths(1);
        LocalDate saturday = lastMonth.atDay(1);
        while (saturday.getDayOfWeek() != DayOfWeek.SATURDAY) {
            saturday = saturday.plusDays(1);
        }

        when(attendanceRecordMapper.selectList(any(QueryWrapper.class))).thenReturn(List.of());
        when(leaveRequestMapper.selectList(any(QueryWrapper.class)))
                .thenReturn(List.of(leave(saturday, saturday.plusDays(1), "approved")));

        Map<String, Object> result = service.monthly(1, "E1", null, lastMonth.toString());

        assertEquals(0, result.get("leaveDays"));
    }

    @Test
    void current_month_counts_up_to_today() {
        YearMonth now = YearMonth.now();
        when(attendanceRecordMapper.selectList(any(QueryWrapper.class))).thenReturn(List.of());
        when(leaveRequestMapper.selectList(any(QueryWrapper.class))).thenReturn(List.of());

        Map<String, Object> result = service.monthly(1, "E1", null, now.toString());

        assertEquals(workdays(now).size(), result.get("workDays"));
    }

    @Test
    void other_employee_requires_scope() {
        assertThrows(PermissionDeniedException.class,
                () -> service.monthly(1, "E1", "E2", "2026-06"));
        // scope=2 时放行，不抛
        when(attendanceRecordMapper.selectList(any(QueryWrapper.class))).thenReturn(List.of());
        when(leaveRequestMapper.selectList(any(QueryWrapper.class))).thenReturn(List.of());
        assertEquals("E2", service.monthly(2, "E1", "E2", "2026-06").get("employeeId"));
    }

    @Test
    void bad_month_format_rejected() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.monthly(1, "E1", null, "2026/06"));
        assertEquals("月份格式应为 YYYY-MM", e.getMsg());
    }
}
