package com.example.oa.business.agent;

import com.example.oa.common.exception.BusinessException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** B72：白名单 + 参数校验（非法参数必须在 dry-run 阶段就被拒，不生成动作）。 */
class ActionRegistryTest {

    private static Map<String, Object> params(Object... kv) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            map.put((String) kv[i], kv[i + 1]);
        }
        return map;
    }

    @Test
    void unknown_action_is_rejected() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> ActionRegistry.validate("sql.exec", Map.of()));
        assertTrue(e.getMsg().contains("不支持的动作"));
        assertFalse(ActionRegistry.isSupported("notice.delete"));
    }

    @Test
    void leave_apply_normalizes_dates_and_days() {
        Map<String, Object> p = ActionRegistry.validate(ActionRegistry.LEAVE_APPLY,
                params("leaveType", "annual", "startDate", "2027-12-01",
                        "endDate", "2027-12-02", "reason", "  "));
        assertEquals("2027-12-01", p.get("startDate"));
        assertEquals(2, p.get("days"));
        assertEquals("", p.get("reason"));
    }

    @Test
    void leave_apply_rejects_bad_date_format() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> ActionRegistry.validate(ActionRegistry.LEAVE_APPLY,
                        params("leaveType", "annual", "startDate", "2027-13-01",
                                "endDate", "2027-12-02")));
        assertTrue(e.getMsg().contains("yyyy-MM-dd"));
    }

    @Test
    void leave_apply_rejects_reversed_range() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> ActionRegistry.validate(ActionRegistry.LEAVE_APPLY,
                        params("leaveType", "annual", "startDate", "2027-12-05",
                                "endDate", "2027-12-02")));
        assertTrue(e.getMsg().contains("不能早于"));
    }

    @Test
    void leave_apply_rejects_more_than_365_days() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> ActionRegistry.validate(ActionRegistry.LEAVE_APPLY,
                        params("leaveType", "annual", "startDate", "2027-01-01",
                                "endDate", "2028-01-02")));
        assertTrue(e.getMsg().contains("1–365"));
    }

    @Test
    void leave_apply_rejects_unknown_leave_type() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> ActionRegistry.validate(ActionRegistry.LEAVE_APPLY,
                        params("leaveType", "vacation", "startDate", "2027-12-01",
                                "endDate", "2027-12-02")));
        assertTrue(e.getMsg().contains("annual"));
    }

    @Test
    void leave_cancel_requires_leave_id() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> ActionRegistry.validate(ActionRegistry.LEAVE_CANCEL, params("reason", "有事")));
        assertTrue(e.getMsg().contains("leaveId"));
    }

    @Test
    void approval_batch_requires_items() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> ActionRegistry.validate(ActionRegistry.APPROVAL_BATCH, Map.of()));
        assertTrue(e.getMsg().contains("items"));
    }

    @Test
    void approval_batch_rejects_more_than_20_items() {
        List<Map<String, Object>> items = new ArrayList<>();
        for (int i = 0; i < 21; i++) {
            items.add(params("leaveId", "L" + i, "decision", "approve"));
        }
        BusinessException e = assertThrows(BusinessException.class,
                () -> ActionRegistry.validate(ActionRegistry.APPROVAL_BATCH, params("items", items)));
        assertTrue(e.getMsg().contains("20"));
    }

    @Test
    void approval_batch_rejects_unknown_decision() {
        Map<String, Object> item = params("leaveId", "L1", "decision", "skip");
        BusinessException e = assertThrows(BusinessException.class,
                () -> ActionRegistry.validate(ActionRegistry.APPROVAL_BATCH,
                        params("items", List.of(item))));
        assertTrue(e.getMsg().contains("approve"));
    }

    @Test
    void notice_title_length_is_capped() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> ActionRegistry.validate(ActionRegistry.NOTICE_PUBLISH,
                        params("title", "x".repeat(201), "content", "正文",
                                "targetType", "all")));
        assertTrue(e.getMsg().contains("200"));
    }

    @Test
    void notice_specific_rejects_more_than_50_users() {
        List<String> users = new ArrayList<>();
        for (int i = 0; i < 51; i++) {
            users.add("u" + i);
        }
        BusinessException e = assertThrows(BusinessException.class,
                () -> ActionRegistry.validate(ActionRegistry.NOTICE_PUBLISH,
                        params("title", "标题", "content", "正文", "targetType", "specific",
                                "userIds", users)));
        assertTrue(e.getMsg().contains("50"));
    }

    @Test
    void notice_all_ignores_user_ids_and_dedupes() {
        Map<String, Object> p = ActionRegistry.validate(ActionRegistry.NOTICE_PUBLISH,
                params("title", "标题", "content", "正文", "targetType", "specific",
                        "userIds", List.of("u1", "u1", "u2")));
        assertEquals("specific", p.get("targetType"));
        assertEquals(List.of("u1", "u2"), p.get("userIds"));

        Map<String, Object> all = ActionRegistry.validate(ActionRegistry.NOTICE_PUBLISH,
                params("title", "标题", "content", "正文", "targetType", "all"));
        assertEquals(List.of(), all.get("userIds"));
    }

    @Test
    void days_between_is_inclusive() {
        assertEquals(10, ActionRegistry.daysBetween("2026-09-13", "2026-09-22"));
        assertEquals(1, ActionRegistry.daysBetween("2026-09-13", "2026-09-13"));
    }

    @Test
    void repeated_validate_does_not_mutate_input() {
        Map<String, Object> raw = new HashMap<>(params("leaveType", "sick",
                "startDate", "2026-09-13", "endDate", "2026-09-22"));
        Map<String, Object> snapshot = new HashMap<>(raw);
        ActionRegistry.validate(ActionRegistry.LEAVE_APPLY, raw);
        assertEquals(snapshot, raw);
    }
}
