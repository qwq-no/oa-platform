package com.example.oa.business.support;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** B62 补卡状态机 + 工作日口径（与月度统计共用）。 */
class AttendanceMakeupSupportTest {

    @Test
    void state_machine_allows_only_pending_transitions() {
        assertTrue(AttendanceMakeupStateMachine.canTransit("pending", "approved"));
        assertTrue(AttendanceMakeupStateMachine.canTransit("pending", "rejected"));
        assertTrue(AttendanceMakeupStateMachine.canTransit("pending", "cancelled"));
        assertFalse(AttendanceMakeupStateMachine.canTransit("approved", "approved"));
        assertFalse(AttendanceMakeupStateMachine.canTransit("rejected", "pending"));
        assertFalse(AttendanceMakeupStateMachine.canTransit("cancelled", "approved"));
    }

    @Test
    void state_machine_assert_throws_on_illegal_transition() {
        com.example.oa.common.exception.BusinessException e = assertThrows(
                com.example.oa.common.exception.BusinessException.class,
                () -> AttendanceMakeupStateMachine.assertCanTransit("approved", "pending"));
        assertTrue(e.getMsg().contains("非法状态迁移"), e.getMsg());
    }

    @Test
    void workday_excludes_weekend() {
        assertTrue(AttendanceWorkday.isWorkday(LocalDate.of(2026, 12, 9)));  // 周三
        assertFalse(AttendanceWorkday.isWorkday(LocalDate.of(2026, 12, 12))); // 周六
        assertFalse(AttendanceWorkday.isWorkday(LocalDate.of(2026, 12, 13))); // 周日
    }

    @Test
    void month_workdays_for_past_month_is_whole_month() {
        YearMonth month = YearMonth.of(2026, 11);
        Set<LocalDate> days = AttendanceWorkday.workDatesOfMonth(month, LocalDate.of(2026, 12, 9));
        assertEquals(21, days.size()); // 2026-11 共 21 个工作日
        assertTrue(days.contains(LocalDate.of(2026, 11, 2)));
        assertFalse(days.contains(LocalDate.of(2026, 11, 1))); // 周日
    }

    @Test
    void current_month_stops_at_today_and_future_month_is_empty() {
        LocalDate today = LocalDate.of(2026, 12, 9);
        Set<LocalDate> current = AttendanceWorkday.workDatesOfMonth(YearMonth.of(2026, 12), today);
        assertFalse(current.isEmpty());
        assertTrue(current.stream().allMatch(d -> !d.isAfter(today)));
        assertTrue(AttendanceWorkday.workDatesOfMonth(YearMonth.of(2027, 1), today).isEmpty());
    }

    @Test
    void dates_between_is_inclusive_and_sorted() {
        List<LocalDate> days = List.copyOf(AttendanceWorkday.datesBetween(
                LocalDate.of(2026, 11, 6), LocalDate.of(2026, 11, 10)));
        assertEquals(List.of(LocalDate.of(2026, 11, 6), LocalDate.of(2026, 11, 9),
                LocalDate.of(2026, 11, 10)), days);
    }
}
