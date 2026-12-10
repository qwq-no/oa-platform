package com.example.oa.business.agent;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** B72：审批建议三态（通过 / 驳回 / 转人工）——纯规则，不调模型。 */
class ApprovalAdvisorTest {

    private static ApprovalAdvisor.Facts facts(String leaveType, double days, BigDecimal annualRemaining,
                                               String conflictId, boolean chainComplete) {
        return new ApprovalAdvisor.Facts("L1", "杨子涵", "人事组", leaveType, days,
                "2026-09-20", "2026-09-26", "家中有事处理", annualRemaining,
                conflictId, conflictId == null ? null : "09-19~09-20", chainComplete,
                chainComplete ? null : "缺少逐级审批行");
    }

    @Test
    void annual_enough_balance_is_approved_with_balance_fact() {
        ApprovalAdvisor.Advice advice = ApprovalAdvisor.advise(
                facts("annual", 2, new BigDecimal("5"), null, true));
        assertEquals(ApprovalAdvisor.APPROVE, advice.decision());
        assertTrue(advice.rationale().contains("年假余额 5 天 ≥ 本次 2 天"));
        assertTrue(advice.facts().stream().anyMatch(f -> f.contains("年假余额")));
    }

    @Test
    void annual_insufficient_balance_is_rejected() {
        ApprovalAdvisor.Advice advice = ApprovalAdvisor.advise(
                facts("annual", 7, new BigDecimal("5"), null, true));
        assertEquals(ApprovalAdvisor.REJECT, advice.decision());
        assertTrue(advice.rationale().contains("5 天 < 本次 7 天"));
    }

    @Test
    void overlapping_range_is_rejected_with_conflict_id() {
        ApprovalAdvisor.Advice advice = ApprovalAdvisor.advise(
                facts("personal", 2, null, "demo-leave-0001", true));
        assertEquals(ApprovalAdvisor.REJECT, advice.decision());
        assertTrue(advice.rationale().contains("demo-leave-0001"));
    }

    @Test
    void sick_leave_needs_human_because_materials_cannot_be_checked() {
        ApprovalAdvisor.Advice advice = ApprovalAdvisor.advise(
                facts("sick", 10, null, null, true));
        assertEquals(ApprovalAdvisor.NEEDS_HUMAN, advice.decision());
        assertTrue(advice.error().contains("病假条"));
        assertTrue(advice.rationale().contains("病假条"));
    }

    @Test
    void missing_chain_is_needs_human() {
        ApprovalAdvisor.Advice advice = ApprovalAdvisor.advise(
                facts("annual", 2, new BigDecimal("5"), null, false));
        assertEquals(ApprovalAdvisor.NEEDS_HUMAN, advice.decision());
        assertTrue(advice.error().contains("审批链不完整"));
    }

    @Test
    void annual_without_account_is_needs_human() {
        ApprovalAdvisor.Advice advice = ApprovalAdvisor.advise(
                facts("annual", 2, null, null, true));
        assertEquals(ApprovalAdvisor.NEEDS_HUMAN, advice.decision());
        assertTrue(advice.error().contains("余额查不到"));
    }

    @Test
    void non_annual_leave_without_conflict_is_approved() {
        ApprovalAdvisor.Advice advice = ApprovalAdvisor.advise(
                facts("personal", 3, null, null, true));
        assertEquals(ApprovalAdvisor.APPROVE, advice.decision());
        assertTrue(advice.rationale().contains("无需额度"));
    }

    @Test
    void plain_format_keeps_half_day() {
        assertEquals("2", ApprovalAdvisor.plain(2.0));
        assertEquals("0.5", ApprovalAdvisor.plain(0.5));
    }
}
