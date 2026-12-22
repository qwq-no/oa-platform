package com.example.oa.business.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.oa.business.mapper.AttendanceRecordMapper;
import com.example.oa.business.pojo.entity.AttendanceRecord;
import com.example.oa.business.service.AssistantAttendanceStatsService.StatsResult;
import com.example.oa.business.support.AttendanceRateCalculator;
import com.example.oa.business.support.AttendanceWorkday;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * B126：考勤统计口径——工作日、人次加权、截到今天、分母 0 不冒充 0%、迟到只数 late 且含范围过滤。
 */
class AssistantAttendanceStatsServiceTest {

    private AttendanceRateCalculator calculator;
    private AttendanceRecordMapper attendanceRecordMapper;
    private AssistantAttendanceStatsService service;

    @BeforeEach
    void setUp() {
        calculator = mock(AttendanceRateCalculator.class);
        attendanceRecordMapper = mock(AttendanceRecordMapper.class);
        service = new AssistantAttendanceStatsService(calculator, attendanceRecordMapper);
    }

    @Test
    void attendance_rate_aggregates_workdays_by_person_times_and_clips_to_today() {
        LocalDate today = LocalDate.now();
        LocalDate from = today.minusDays(7);
        LocalDate to = today.plusDays(3);
        List<LocalDate> workdays = new ArrayList<>(AttendanceWorkday.datesBetween(from, today));
        assertTrue(workdays.size() >= 2);
        when(calculator.daily(anyString(), anyList())).thenAnswer(invocation -> {
            String date = invocation.getArgument(0);
            if (date.equals(workdays.get(0).toString())) {
                return day(4, 4, 0, 100);
            }
            if (date.equals(workdays.get(1).toString())) {
                return day(2, 0, 2, 0);
            }
            return day(0, 0, 0, 0);
        });

        StatsResult result = service.calculate("attendance_rate", from.toString(), to.toString(),
                Set.of("E1", "E2")).orElseThrow();

        assertEquals(from.toString(), result.dateFrom());
        assertEquals(today.toString(), result.dateTo());
        assertEquals(workdays.size(), result.workdays());
        assertEquals(6, result.total());
        assertEquals(4, result.attended());
        assertEquals(2, result.onLeave());
        assertEquals(66, result.rate());
        assertEquals(from + " 至 " + today + "（" + workdays.size()
                + " 个工作日）出勤率为 66%：应出勤 6 人次，达标 4 人次，请假 2 人次。", result.answerTail());

        ArgumentCaptor<String> dateCaptor = ArgumentCaptor.forClass(String.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> idsCaptor = ArgumentCaptor.forClass(List.class);
        verify(calculator, times(workdays.size())).daily(dateCaptor.capture(), idsCaptor.capture());
        assertEquals(workdays.stream().map(LocalDate::toString).toList(), dateCaptor.getAllValues());
        for (List<String> ids : idsCaptor.getAllValues()) {
            assertEquals(Set.of("E1", "E2"), Set.copyOf(ids));
        }
        verifyNoInteractions(attendanceRecordMapper);
    }

    @Test
    void attendance_rate_accepts_62_days_and_rejects_63_days() {
        LocalDate today = LocalDate.now();
        when(calculator.daily(anyString(), anyList())).thenReturn(day(0, 0, 0, 0));

        Optional<StatsResult> allowed = service.calculate("attendance_rate",
                today.minusDays(61).toString(), today.toString(), Set.of("E1"));
        assertTrue(allowed.isPresent());
        assertFalse(service.calculate("attendance_rate",
                today.minusDays(62).toString(), today.toString(), Set.of("E1")).isPresent());
    }

    @Test
    void attendance_rate_denominator_zero_never_claims_zero_percent() {
        LocalDate today = LocalDate.now();
        LocalDate from = today.minusDays(6);
        int workdays = AttendanceWorkday.datesBetween(from, today).size();
        when(calculator.daily(anyString(), anyList())).thenReturn(day(0, 0, 1, 0));

        StatsResult result = service.calculate("attendance_rate", from.toString(), today.toString(),
                Set.of("E1")).orElseThrow();

        assertEquals(workdays, result.workdays());
        assertEquals(0, result.total());
        assertEquals(0, result.attended());
        assertEquals(workdays, result.onLeave());
        assertEquals(0, result.rate());
        assertTrue(result.answerTail().contains("没有可统计的应出勤人员（区间内无工作日或应出勤人员均在请假）"));
        assertFalse(result.answerTail().contains("出勤率为"));
        assertFalse(result.answerTail().contains("0%"));
    }

    @Test
    void attendance_rate_without_workdays_is_zero_denominator_without_queries() {
        LocalDate saturday = LocalDate.now();
        while (saturday.getDayOfWeek() != DayOfWeek.SATURDAY) {
            saturday = saturday.minusDays(1);
        }
        LocalDate sunday = saturday.plusDays(1);

        StatsResult result = service.calculate("attendance_rate", saturday.toString(),
                sunday.toString(), Set.of("E1")).orElseThrow();

        assertEquals(0, result.workdays());
        assertEquals(0, result.total());
        assertEquals(saturday + " 至 " + sunday
                + "（0 个工作日）没有可统计的应出勤人员（区间内无工作日或应出勤人员均在请假）。",
                result.answerTail());
        verifyNoInteractions(calculator, attendanceRecordMapper);
    }

    @Test
    void invalid_metric_or_dates_returns_empty_without_queries() {
        LocalDate day = LocalDate.of(2026, 12, 10);
        assertTrue(service.calculate("overtime_rank", day.toString(), day.toString(), Set.of("E1")).isEmpty());
        assertTrue(service.calculate("attendance_rate", null, day.toString(), Set.of("E1")).isEmpty());
        assertTrue(service.calculate("attendance_rate", "2026/12/10", day.toString(), Set.of("E1")).isEmpty());
        assertTrue(service.calculate("attendance_rate", day.plusDays(1).toString(), day.toString(),
                Set.of("E1")).isEmpty());
        assertTrue(service.calculate("attendance_rate", day.toString(), day.toString(), null).isEmpty());
        verifyNoInteractions(calculator, attendanceRecordMapper);
    }

    @Test
    void late_count_filters_type_date_range_and_allowed_ids() {
        when(attendanceRecordMapper.selectCount(any())).thenReturn(7L);

        StatsResult result = service.calculate("late_count", "2026-12-01", "2026-12-31",
                Set.of("E1", "E2")).orElseThrow();

        assertEquals("late_count", result.metric());
        assertEquals("2026-12-01", result.dateFrom());
        assertEquals("2026-12-31", result.dateTo());
        assertEquals(7, result.lateCount());
        assertEquals("2026-12-01 至 2026-12-31 共迟到 7 次。", result.answerTail());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<QueryWrapper<AttendanceRecord>> captor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(attendanceRecordMapper).selectCount(captor.capture());
        String sql = captor.getValue().getSqlSegment();
        assertTrue(sql.contains("check_in_type"));
        assertTrue(sql.contains("check_in_date"));
        assertTrue(sql.contains("employee_id"));
        assertTrue(captor.getValue().getParamNameValuePairs().values().containsAll(
                List.of("late", "2026-12-01", "2026-12-31", "E1", "E2")));
        verifyNoInteractions(calculator);
    }

    @Test
    void late_count_company_has_no_employee_filter_and_empty_scope_returns_zero() {
        when(attendanceRecordMapper.selectCount(any())).thenReturn(5L);
        StatsResult company = service.calculate("late_count", "2026-12-01", "2026-12-31", null).orElseThrow();
        assertEquals(5, company.lateCount());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<QueryWrapper<AttendanceRecord>> captor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(attendanceRecordMapper).selectCount(captor.capture());
        assertFalse(captor.getValue().getSqlSegment().contains("employee_id"));
        assertFalse(captor.getValue().getParamNameValuePairs().values().contains("employee_id"));

        StatsResult empty = service.calculate("late_count", "2026-12-01", "2026-12-31",
                Set.of()).orElseThrow();
        assertEquals(0, empty.lateCount());
        assertEquals("2026-12-01 至 2026-12-31 共迟到 0 次。", empty.answerTail());
        verify(attendanceRecordMapper, times(1)).selectCount(any());
        verifyNoInteractions(calculator);
    }

    @Test
    void late_count_accepts_366_days_and_rejects_367_days() {
        LocalDate from = LocalDate.of(2026, 1, 1);
        when(attendanceRecordMapper.selectCount(any())).thenReturn(0L);
        assertTrue(service.calculate("late_count", from.toString(), from.plusDays(365).toString(), null).isPresent());
        assertFalse(service.calculate("late_count", from.toString(), from.plusDays(366).toString(), null).isPresent());
        assertTrue(service.calculate("late_count", from.plusDays(1).toString(), from.toString(), null).isEmpty());
        assertTrue(service.calculate("late_count", null, from.toString(), null).isEmpty());
        assertTrue(service.calculate("late_count", from.toString(), "bad-date", null).isEmpty());
    }

    private static Map<String, Object> day(int total, int attended, int onLeave, int rate) {
        Map<String, Object> day = new LinkedHashMap<>();
        day.put("total", total);
        day.put("attended", attended);
        day.put("onLeave", onLeave);
        day.put("rate", rate);
        return day;
    }
}
