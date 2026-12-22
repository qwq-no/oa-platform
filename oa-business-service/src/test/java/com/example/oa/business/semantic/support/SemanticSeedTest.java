package com.example.oa.business.semantic.support;

import com.example.oa.business.semantic.entity.SemanticRule;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.InputStream;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * seed.json 的形状校验：它不是"示例数据"，而是运行时规则的唯一来源，
 * 所以关系端点、占位符、冲突、人话文本都要在这里钉住。
 */
class SemanticSeedTest {

    @Test
    void 种子可解析且实体关系规则数量符合预期() throws Exception {
        SemanticSeed seed = read();
        assertEquals(7, seed.getEntities().size());
        assertEquals(6, seed.getRelations().size());
        assertEquals(6, seed.getRules().size());
    }

    @Test
    void 新增考勤请假额度实体指向只读视图且列与迁移契约一致() throws Exception {
        SemanticSeed seed = read();
        Map<String, List<String>> expected = Map.of(
                "attendance_record", List.of("id", "employee_id", "employee_no", "real_name",
                        "department_id", "dept_name", "check_in_date", "check_in_time", "time_label",
                        "check_in_type", "check_in_type_label"),
                "leave_request", List.of("id", "employee_id", "employee_no", "real_name",
                        "department_id", "dept_name", "leave_type", "leave_type_label", "start_date",
                        "end_date", "duration_days", "status", "status_label", "reason", "created_at"),
                "leave_balance", List.of("id", "employee_id", "employee_no", "real_name",
                        "department_id", "dept_name", "leave_type", "leave_type_label", "year",
                        "total_days", "used_days", "remaining_days"));
        for (Map.Entry<String, List<String>> entry : expected.entrySet()) {
            SemanticSeed.EntitySeed entity = seed.getEntities().stream()
                    .filter(e -> entry.getKey().equals(e.getKey()))
                    .findFirst().orElseThrow();
            assertEquals("v_semantic_" + entry.getKey(), entity.getTable());
            assertEquals(entry.getValue(), entity.getColumns());
        }
    }

    @Test
    void 关系的两端实体都存在且片段只含白名单占位符() throws Exception {
        SemanticSeed seed = read();
        Set<String> entityKeys = new HashSet<>();
        seed.getEntities().forEach(e -> entityKeys.add(e.getKey()));
        for (SemanticSeed.RelationSeed relation : seed.getRelations()) {
            assertTrue(entityKeys.contains(relation.getFrom()), "起点实体未登记: " + relation.getKey());
            assertTrue(entityKeys.contains(relation.getTo()), "终点实体未登记: " + relation.getKey());
            SemanticSqlBuilder.validateFragment(relation.getFragment());
        }
    }

    @Test
    void 规则都有中文whenText且结论非空且导入无冲突() throws Exception {
        SemanticSeed seed = read();
        List<SemanticRule> rules = new ArrayList<>();
        for (SemanticSeed.RuleSeed r : seed.getRules()) {
            @SuppressWarnings("unchecked")
            Map<String, Object> when = r.getWhen();
            String whenText = RuleText.whenText(when);
            assertFalse(whenText.isBlank(), "规则缺 whenText: " + r.getKey());
            assertFalse(RuleText.thenText(r.getThen()).isBlank(), "规则缺结论: " + r.getKey());

            SemanticRule rule = new SemanticRule();
            rule.setRuleKey(r.getKey());
            rule.setWhenJson(Json.write(r.getWhen()));
            rule.setThenJson(Json.write(r.getThen()));
            rule.setKind(r.getKind());
            rule.setPriority(r.getPriority());
            rule.setEffectiveFrom(LocalDate.parse(r.getEffectiveFrom()));
            rule.setSupersedes(Json.write(r.getSupersedes() == null ? List.of() : r.getSupersedes()));
            rule.setEnabled(1);
            rules.add(rule);
        }
        RuleEvaluator.assertNoConflict(rules);
    }

    @Test
    void 五天的请假命中超过三天规则且取严逻辑成立() throws Exception {
        SemanticSeed seed = read();
        List<SemanticRule> rules = new ArrayList<>();
        for (SemanticSeed.RuleSeed r : seed.getRules()) {
            SemanticRule rule = new SemanticRule();
            rule.setRuleKey(r.getKey());
            rule.setWhenJson(Json.write(r.getWhen()));
            rule.setThenJson(Json.write(r.getThen()));
            rule.setKind(r.getKind());
            rule.setScope(r.getScope());
            rule.setLabelZh(r.getLabel());
            rule.setSource(r.getSource());
            rule.setPriority(r.getPriority());
            rule.setEffectiveFrom(LocalDate.parse(r.getEffectiveFrom()));
            rule.setSupersedes(Json.write(r.getSupersedes() == null ? List.of() : r.getSupersedes()));
            rule.setEnabled(1);
            rules.add(rule);
        }

        RuleEvaluator.Evaluation eval = RuleEvaluator.evaluate(rules,
                Map.of("duration_days", 5, "applicant_is_dept_manager", false),
                LocalDate.of(2026, 12, 9), List.of());

        RuleEvaluator.Hit over3 = eval.hits().stream()
                .filter(h -> h.key().equals("leave_over_3_days_needs_dept_and_parent"))
                .findFirst().orElseThrow();
        assertTrue(over3.matched());
        assertEquals(List.of("dept_manager", "parent_dept_manager"), over3.require());
        assertNotNull(eval.strictest());
    }

    private static SemanticSeed read() throws Exception {
        try (InputStream in = new ClassPathResource("semantic/seed.json").getInputStream()) {
            return Json.mapper().readValue(in, SemanticSeed.class);
        }
    }
}
