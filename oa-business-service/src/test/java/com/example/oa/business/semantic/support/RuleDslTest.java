package com.example.oa.business.semantic.support;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 条件 DSL：9 个运算符、任意层嵌套、字段缺失按"没命中"处理。
 */
class RuleDslTest {

    private final Map<String, Object> vars = Map.of(
            "n", 5,
            "s", "技术研发部",
            "list", List.of("a", "b"),
            "flag", true);

    @Test
    void 数值比较九个运算符() {
        assertTrue(RuleDsl.eval(leaf("n", "eq", 5), vars));
        assertTrue(RuleDsl.eval(leaf("n", "ne", 4), vars));
        assertTrue(RuleDsl.eval(leaf("n", "gt", 4), vars));
        assertTrue(RuleDsl.eval(leaf("n", "gte", 5), vars));
        assertTrue(RuleDsl.eval(leaf("n", "lt", 6), vars));
        assertTrue(RuleDsl.eval(leaf("n", "lte", 5), vars));
        assertFalse(RuleDsl.eval(leaf("n", "gt", 5), vars));
        assertFalse(RuleDsl.eval(leaf("n", "lte", 4), vars));
    }

    @Test
    void 整数与小数按数值比较() {
        Map<String, Object> decimal = Map.of("n", 5.0);
        assertTrue(RuleDsl.eval(leaf("n", "eq", 5), decimal));
    }

    @Test
    void 集合与文本运算符() {
        assertTrue(RuleDsl.eval(leaf("n", "in", List.of(4, 5)), vars));
        assertFalse(RuleDsl.eval(leaf("n", "not_in", List.of(4, 5)), vars));
        assertTrue(RuleDsl.eval(leaf("s", "contains", "技术"), vars));
        assertFalse(RuleDsl.eval(leaf("s", "contains", "财务"), vars));
    }

    @Test
    void 布尔与缺失字段() {
        assertTrue(RuleDsl.eval(leaf("flag", "eq", true), vars));
        assertFalse(RuleDsl.eval(leaf("flag", "eq", false), vars));
        // 字段缺失：不报错，按没命中
        assertFalse(RuleDsl.eval(leaf("nobody", "eq", 1), vars));
        assertFalse(RuleDsl.eval(leaf("nobody", "gt", 1), vars));
    }

    @Test
    void all与any嵌套() {
        Map<String, Object> expr = new LinkedHashMap<>();
        List<Object> any = new ArrayList<>();
        any.add(all(leaf("n", "gt", 10), leaf("s", "contains", "技术")));
        any.add(all(leaf("n", "lt", 6), leaf("flag", "eq", true)));
        expr.put("any", any);
        assertTrue(RuleDsl.eval(expr, vars));

        Map<String, Object> fail = new LinkedHashMap<>();
        fail.put("all", List.of(leaf("n", "gt", 10), leaf("s", "contains", "技术")));
        assertFalse(RuleDsl.eval(fail, vars));
    }

    @Test
    void 不支持的运算符直接报错() {
        assertThrows(SemanticRequestException.class,
                () -> RuleDsl.eval(leaf("n", "between", 1), vars));
        assertThrows(SemanticRequestException.class,
                () -> RuleDsl.eval(Map.of("field", "n"), vars));
    }

    private static Map<String, Object> leaf(String field, String op, Object value) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("field", field);
        map.put("op", op);
        map.put("value", value);
        return map;
    }

    private static Map<String, Object> all(Map<String, Object>... children) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("all", List.of(children));
        return map;
    }
}
