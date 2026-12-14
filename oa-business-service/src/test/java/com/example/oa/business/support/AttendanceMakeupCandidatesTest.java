package com.example.oa.business.support;

import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.example.oa.business.support.AttendanceMakeupCandidates.CHECK_IN;
import static com.example.oa.business.support.AttendanceMakeupCandidates.CHECK_OUT;
import static com.example.oa.business.support.AttendanceMakeupCandidates.applyKey;
import static com.example.oa.business.support.AttendanceMakeupCandidates.recordKey;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** B90 补卡候选：工作日/未来/请假/已申请/按卡类型/排序/参数归一。 */
class AttendanceMakeupCandidatesTest {

    /** 2026-12-14 是周一，往前 7 天的窗口内工作日为 12-08、09、10、11、14。 */
    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 14);

    private static final AttendanceMakeupCandidates.Card IN_CARD =
            new AttendanceMakeupCandidates.Card("tc1", "上午签到", "07:00:00", "09:30:00");
    private static final AttendanceMakeupCandidates.Card OUT_CARD =
            new AttendanceMakeupCandidates.Card("tc2", "下午签退", "17:00:00", "20:00:00");
    private static final Map<String, AttendanceMakeupCandidates.Card> BOTH_CARDS =
            Map.of(CHECK_IN, IN_CARD, CHECK_OUT, OUT_CARD);

    private static List<AttendanceMakeupCandidates.Slot> build(
            int days,
            Map<String, AttendanceMakeupCandidates.Card> cards,
            Set<String> recorded,
            Set<LocalDate> leaves,
            Set<String> applied) {
        return AttendanceMakeupCandidates.build(MONDAY, days, cards, recorded, leaves, applied);
    }

    private static List<AttendanceMakeupCandidates.Slot> buildEmpty(int days) {
        return build(days, BOTH_CARDS, Set.of(), Set.of(), Set.of());
    }

    @Test
    void build_skips_weekend_and_future() {
        List<AttendanceMakeupCandidates.Slot> slots = buildEmpty(7);

        List<LocalDate> dates = slots.stream().map(AttendanceMakeupCandidates.Slot::checkDate).distinct().toList();
        assertEquals(List.of(
                LocalDate.of(2026, 12, 14),
                LocalDate.of(2026, 12, 11),
                LocalDate.of(2026, 12, 10),
                LocalDate.of(2026, 12, 9),
                LocalDate.of(2026, 12, 8)), dates);
        for (AttendanceMakeupCandidates.Slot slot : slots) {
            assertFalse(slot.checkDate().isAfter(MONDAY), "不能出现未来日期: " + slot);
            DayOfWeek dow = slot.checkDate().getDayOfWeek();
            assertTrue(dow != DayOfWeek.SATURDAY && dow != DayOfWeek.SUNDAY, "不能出现周末: " + slot);
        }
    }

    @Test
    void build_reports_missing_check_out_when_only_check_in_recorded() {
        List<AttendanceMakeupCandidates.Slot> slots = build(7, BOTH_CARDS,
                Set.of(recordKey(LocalDate.of(2026, 12, 11), "tc1")), Set.of(), Set.of());

        List<AttendanceMakeupCandidates.Slot> onThatDay = slots.stream()
                .filter(s -> s.checkDate().equals(LocalDate.of(2026, 12, 11)))
                .toList();
        assertEquals(1, onThatDay.size(), "上班卡已打，只该剩一张下班卡");
        AttendanceMakeupCandidates.Slot slot = onThatDay.get(0);
        assertEquals(CHECK_OUT, slot.checkType());
        assertEquals("下班卡", slot.label());
        assertEquals("下午签退(17:00-20:00)", slot.timeConfigLabel());
    }

    @Test
    void build_reports_check_in_when_only_check_out_recorded() {
        List<AttendanceMakeupCandidates.Slot> slots = build(7, BOTH_CARDS,
                Set.of(recordKey(LocalDate.of(2026, 12, 10), "tc2")), Set.of(), Set.of());

        List<String> types = slots.stream()
                .filter(s -> s.checkDate().equals(LocalDate.of(2026, 12, 10)))
                .map(AttendanceMakeupCandidates.Slot::checkType)
                .toList();
        assertEquals(List.of(CHECK_IN), types);
    }

    @Test
    void build_skips_days_covered_by_leave() {
        List<AttendanceMakeupCandidates.Slot> slots = build(7, BOTH_CARDS, Set.of(),
                Set.of(LocalDate.of(2026, 12, 10)), Set.of());

        assertTrue(slots.stream().noneMatch(s -> s.checkDate().equals(LocalDate.of(2026, 12, 10))),
                "整天请假的日子两种卡都不该出现");
    }

    @Test
    void build_skips_applied_makeup() {
        List<AttendanceMakeupCandidates.Slot> slots = build(7, BOTH_CARDS, Set.of(), Set.of(),
                Set.of(applyKey(LocalDate.of(2026, 12, 9), CHECK_IN)));

        List<String> types = slots.stream()
                .filter(s -> s.checkDate().equals(LocalDate.of(2026, 12, 9)))
                .map(AttendanceMakeupCandidates.Slot::checkType)
                .toList();
        assertEquals(List.of(CHECK_OUT), types, "已申请过的上班卡不该再出现");
    }

    @Test
    void build_skips_card_type_without_config() {
        List<AttendanceMakeupCandidates.Slot> slots = build(7, Map.of(CHECK_IN, IN_CARD),
                Set.of(), Set.of(), Set.of());

        assertEquals(5, slots.size());
        assertTrue(slots.stream().allMatch(s -> CHECK_IN.equals(s.checkType())));
    }

    @Test
    void build_sorts_date_desc_and_check_in_first() {
        List<AttendanceMakeupCandidates.Slot> slots = buildEmpty(7);

        // 7 天窗口：12-14(周一)、12-11、12-10、12-09、12-08 → 每天两条
        assertEquals(10, slots.size());
        assertEquals(LocalDate.of(2026, 12, 14), slots.get(0).checkDate());
        assertEquals(CHECK_IN, slots.get(0).checkType());
        assertEquals(CHECK_OUT, slots.get(1).checkType());
        assertEquals(LocalDate.of(2026, 12, 11), slots.get(2).checkDate());
        assertEquals(LocalDate.of(2026, 12, 8), slots.get(9).checkDate());
    }

    @Test
    void window_start_counts_today() {
        assertEquals(LocalDate.of(2026, 12, 8), AttendanceMakeupCandidates.windowStart(MONDAY, 7));
        assertEquals(MONDAY, AttendanceMakeupCandidates.windowStart(MONDAY, 1));
    }

    @Test
    void normalize_days_clamps() {
        assertEquals(30, AttendanceMakeupCandidates.normalizeDays(null));
        assertEquals(1, AttendanceMakeupCandidates.normalizeDays(0));
        assertEquals(1, AttendanceMakeupCandidates.normalizeDays(-5));
        assertEquals(45, AttendanceMakeupCandidates.normalizeDays(45));
        assertEquals(90, AttendanceMakeupCandidates.normalizeDays(90));
        assertEquals(90, AttendanceMakeupCandidates.normalizeDays(3650));
    }

    @Test
    void weekday_label_is_chinese() {
        assertEquals("周一", AttendanceMakeupCandidates.weekdayLabel(LocalDate.of(2026, 12, 14)));
        assertEquals("周四", AttendanceMakeupCandidates.weekdayLabel(LocalDate.of(2026, 12, 10)));
        assertEquals("周日", AttendanceMakeupCandidates.weekdayLabel(LocalDate.of(2026, 12, 13)));
    }
}
