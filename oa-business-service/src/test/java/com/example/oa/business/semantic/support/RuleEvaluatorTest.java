package com.example.oa.business.semantic.support;

import com.example.oa.business.semantic.entity.SemanticRule;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 规则求值：命中 / 显式覆盖 / 同类取严 / 例外终局 / 确定性 / 导入期冲突。
 * <p>
 * 时间固定 {@code 2026-12-09}，避免"什么时候跑测试"影响结果。
 */
class RuleEvaluatorTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 9);

    @Test
    void 命中与未命中都带matched标记() {
        SemanticRule over3 = requirement("over3", "{\"all\":[{\"field\":\"duration_days\",\"op\":\"gt\",\"value\":3}]}",
                then("dept_manager", "parent_dept_manager"), 100);
        SemanticRule small = requirement("small", "{\"all\":[{\"field\":\"duration_days\",\"op\":\"lte\",\"value\":3}]}",
                then("dept_manager"), 100);

        RuleEvaluator.Evaluation eval =
                RuleEvaluator.evaluate(List.of(over3, small), Map.of("duration_days", 5), TODAY, List.of());

        assertEquals(2, eval.hits().size());
        SemanticRule[] rules = {over3, small};
        for (SemanticRule rule : rules) {
            RuleEvaluator.Hit hit = eval.hits().stream()
                    .filter(h -> h.key().equals(rule.getRuleKey())).findFirst().orElseThrow();
            assertEquals(rule.getRuleKey().equals("over3"), hit.matched());
        }
        assertNotNull(eval.strictest());
        assertEquals("over3", eval.strictest().key());
        assertNull(eval.strictestNote());
    }

    @Test
    void 显式覆盖剔除旧规并记录suppressed() {
        SemanticRule oldRule = requirement("old", "{\"all\":[{\"field\":\"duration_days\",\"op\":\"gt\",\"value\":3}]}",
                then("dept_manager", "parent_dept_manager"), 100);
        SemanticRule newRule = requirement("new", "{\"all\":[{\"field\":\"duration_days\",\"op\":\"gt\",\"value\":30}]}",
                then("dept_manager", "parent_dept_manager", "gm"), 120, "old");

        RuleEvaluator.Evaluation eval =
                RuleEvaluator.evaluate(List.of(oldRule, newRule), Map.of("duration_days", 40), TODAY, List.of());

        assertTrue(eval.suppressed().stream().anyMatch(s -> s.key().equals("old") && s.by().equals("new")));
        assertFalse(eval.hits().stream().anyMatch(h -> h.key().equals("old")));
        assertEquals("new", eval.strictest().key());
    }

    @Test
    void 同类叠加取更严并注明() {
        SemanticRule two = requirement("two", "{\"all\":[{\"field\":\"duration_days\",\"op\":\"gt\",\"value\":3}]}",
                then("dept_manager", "parent_dept_manager"), 100);
        SemanticRule three = requirement("three", "{\"all\":[{\"field\":\"duration_days\",\"op\":\"gt\",\"value\":7}]}",
                then("dept_manager", "parent_dept_manager", "hr_director"), 110);

        RuleEvaluator.Evaluation eval =
                RuleEvaluator.evaluate(List.of(two, three), Map.of("duration_days", 10), TODAY, List.of());

        assertEquals("three", eval.strictest().key());
        assertNotNull(eval.strictestNote());
        assertTrue(eval.strictestNote().contains("同类叠加"));
    }

    @Test
    void 例外命中即终局() {
        SemanticRule exception = rule("self", "{\"all\":[{\"field\":\"applicant_is_dept_manager\",\"op\":\"eq\",\"value\":true}]}",
                then("parent_dept_manager"), "exception", 100);
        SemanticRule normal = requirement("normal", "{\"all\":[{\"field\":\"duration_days\",\"op\":\"gt\",\"value\":3}]}",
                then("dept_manager"), 100);

        RuleEvaluator.Evaluation eval = RuleEvaluator.evaluate(List.of(exception, normal),
                Map.of("duration_days", 5, "applicant_is_dept_manager", true), TODAY, List.of());

        assertEquals(1, eval.hits().size());
        assertEquals("self", eval.hits().get(0).key());
        assertTrue(eval.hits().get(0).matched());
        assertNull(eval.strictest());
    }

    @Test
    void 同一输入连跑两次顺序与结果一致() {
        List<SemanticRule> rules = List.of(
                requirement("b", "{\"all\":[{\"field\":\"duration_days\",\"op\":\"gt\",\"value\":1}]}", then("dept_manager"), 100),
                requirement("a", "{\"all\":[{\"field\":\"duration_days\",\"op\":\"gt\",\"value\":1}]}", then("dept_manager"), 100),
                requirement("c", "{\"all\":[{\"field\":\"duration_days\",\"op\":\"gt\",\"value\":1}]}", then("gm"), 120));
        Map<String, Object> vars = Map.of("duration_days", 5);

        RuleEvaluator.Evaluation first = RuleEvaluator.evaluate(rules, vars, TODAY, List.of());
        RuleEvaluator.Evaluation second = RuleEvaluator.evaluate(rules, vars, TODAY, List.of());

        assertEquals(keys(first), keys(second));
        assertEquals(List.of("c", "a", "b"), keys(first));
    }

    @Test
    void 未生效的规则不参与求值() {
        SemanticRule future = requirement("future", "{\"all\":[{\"field\":\"duration_days\",\"op\":\"gt\",\"value\":1}]}",
                then("gm"), 100);
        future.setEffectiveFrom(LocalDate.of(2027, 1, 1));

        RuleEvaluator.Evaluation eval =
                RuleEvaluator.evaluate(List.of(future), Map.of("duration_days", 5), TODAY, List.of());
        assertTrue(eval.hits().isEmpty());
    }

    @Test
    void 同when不同结论且未声明覆盖判为冲突() {
        SemanticRule a = requirement("a", "{\"all\":[{\"field\":\"duration_days\",\"op\":\"gt\",\"value\":3}]}",
                then("dept_manager"), 100);
        SemanticRule b = requirement("b", "{\"all\":[{\"field\":\"duration_days\",\"op\":\"gt\",\"value\":3}]}",
                then("gm"), 110);

        assertEquals(1, RuleEvaluator.conflicts(List.of(a, b)).size());
        assertThrows(SemanticConflictException.class, () -> RuleEvaluator.assertNoConflict(List.of(a, b)));
    }

    @Test
    void 声明覆盖或结论相同都不算冲突() {
        SemanticRule a = requirement("a", "{\"all\":[{\"field\":\"duration_days\",\"op\":\"gt\",\"value\":3}]}",
                then("dept_manager"), 100);
        SemanticRule b = requirement("b", "{\"all\":[{\"field\":\"duration_days\",\"op\":\"gt\",\"value\":3}]}",
                then("dept_manager"), 100);
        assertTrue(RuleEvaluator.conflicts(List.of(a, b)).isEmpty());

        SemanticRule c = requirement("c", "{\"all\":[{\"field\":\"duration_days\",\"op\":\"gt\",\"value\":3}]}",
                then("gm"), 110, "a");
        assertTrue(RuleEvaluator.conflicts(List.of(a, c)).isEmpty());
    }

    @Test
    void 指定未知规则直接报错() {
        SemanticRule a = requirement("a", "{\"all\":[{\"field\":\"duration_days\",\"op\":\"gt\",\"value\":3}]}",
                then("dept_manager"), 100);
        assertThrows(SemanticRequestException.class,
                () -> RuleEvaluator.evaluate(List.of(a), Map.of("duration_days", 5), TODAY, List.of("nope")));
    }

    private static List<String> keys(RuleEvaluator.Evaluation eval) {
        return eval.hits().stream().map(RuleEvaluator.Hit::key).toList();
    }

    private static SemanticRule requirement(String key, String whenJson, String thenJson, int priority,
                                            String... supersedes) {
        return rule(key, whenJson, thenJson, "requirement", priority, supersedes);
    }

    private static SemanticRule rule(String key, String whenJson, String thenJson, String kind,
                                     int priority, String... supersedes) {
        SemanticRule rule = new SemanticRule();
        rule.setRuleKey(key);
        rule.setWhenJson(whenJson);
        rule.setThenJson(thenJson);
        rule.setKind(kind);
        rule.setScope("policy");
        rule.setLabelZh(key);
        rule.setSource("测试");
        rule.setPriority(priority);
        rule.setEffectiveFrom(LocalDate.of(2026, 1, 1));
        rule.setSupersedes(Json.write(List.of(supersedes)));
        rule.setEnabled(1);
        return rule;
    }

    private static String then(String... require) {
        return Json.write(Map.of("require", List.of(require), "conclusion", "需 " + String.join(" + ", require)));
    }
}
