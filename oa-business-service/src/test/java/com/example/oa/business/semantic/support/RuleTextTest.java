package com.example.oa.business.semantic.support;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 规则文本化：模型看的是 whenText，人看的是 explain，两者都从这里生成。
 */
class RuleTextTest {

    @Test
    void 同字段连续条件折叠字段名() {
        Map<String, Object> when = Json.read(
                "{\"all\":[{\"field\":\"duration_days\",\"op\":\"gt\",\"value\":3},"
                        + "{\"field\":\"duration_days\",\"op\":\"lte\",\"value\":7}]}", Map.class);
        assertEquals("请假天数 > 3 且 ≤ 7", RuleText.whenText(when));
    }

    @Test
    void 或条件与布尔值() {
        Map<String, Object> when = Json.read(
                "{\"any\":[{\"field\":\"applicant_is_dept_manager\",\"op\":\"eq\",\"value\":true},"
                        + "{\"field\":\"duration_days\",\"op\":\"gt\",\"value\":30}]}", Map.class);
        assertEquals("申请人是否为部门负责人 = 是 或 请假天数 > 30", RuleText.whenText(when));
    }

    @Test
    void 结论优先用conclusion没有则拼审批人() {
        Map<String, Object> then = Json.read(
                "{\"require\":[\"dept_manager\",\"parent_dept_manager\"],"
                        + "\"conclusion\":\"需部门负责人 + 上级部门负责人审批\"}", Map.class);
        assertEquals("需部门负责人 + 上级部门负责人审批", RuleText.thenText(then));

        Map<String, Object> noConclusion = Json.read(
                "{\"require\":[\"dept_manager\",\"hr_director\"]}", Map.class);
        assertEquals("需部门负责人 + 人事总监", RuleText.thenText(noConclusion));
    }
}
