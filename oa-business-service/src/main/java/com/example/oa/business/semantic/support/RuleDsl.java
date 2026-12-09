package com.example.oa.business.semantic.support;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 条件 DSL 的求值器：{@code {"all":[...]}} / {@code {"any":[...]}} 与叶子
 * {@code {"field":..,"op":..,"value":..}}。
 * <p>
 * 只支持 9 个运算符（eq/ne/gt/gte/lt/lte/in/not_in/contains），嵌套任意层。
 * <b>这里没有针对任何一条规则的 if</b>——新规则只加数据。变量来自请求 context
 * 与查询结果首行（首行只做兜底，context 优先）。
 */
public final class RuleDsl {

    public static final Set<String> OPS =
            Set.of("eq", "ne", "gt", "gte", "lt", "lte", "in", "not_in", "contains");

    private RuleDsl() {
    }

    public static boolean eval(Map<String, Object> expr, Map<String, Object> vars) {
        if (expr == null || expr.isEmpty()) {
            return true;
        }
        Object all = expr.get("all");
        if (all != null) {
            for (Object child : asList(all, "all")) {
                if (!eval(asMap(child), vars)) {
                    return false;
                }
            }
            return true;
        }
        Object any = expr.get("any");
        if (any != null) {
            for (Object child : asList(any, "any")) {
                if (eval(asMap(child), vars)) {
                    return true;
                }
            }
            return false;
        }
        return evalLeaf(expr, vars);
    }

    static boolean evalLeaf(Map<String, Object> expr, Map<String, Object> vars) {
        Object fieldObj = expr.get("field");
        Object opObj = expr.get("op");
        if (fieldObj == null || opObj == null) {
            throw new SemanticRequestException("条件缺少 field/op：" + expr);
        }
        String field = String.valueOf(fieldObj);
        String op = String.valueOf(opObj);
        if (!OPS.contains(op)) {
            throw new SemanticRequestException("不支持的条件运算符：" + op + "（可用：" + OPS + "）");
        }
        Object expected = expr.get("value");
        Object actual = vars.get(field);
        return switch (op) {
            case "eq" -> sameValue(actual, expected);
            case "ne" -> !sameValue(actual, expected);
            case "gt" -> compare(actual, expected) != null && compare(actual, expected) > 0;
            case "gte" -> compare(actual, expected) != null && compare(actual, expected) >= 0;
            case "lt" -> compare(actual, expected) != null && compare(actual, expected) < 0;
            case "lte" -> compare(actual, expected) != null && compare(actual, expected) <= 0;
            case "in" -> anyOf(actual, expected);
            case "not_in" -> !anyOf(actual, expected);
            case "contains" -> contains(actual, expected);
            default -> throw new SemanticRequestException("不支持的条件运算符：" + op);
        };
    }

    private static boolean sameValue(Object actual, Object expected) {
        if (actual == null || expected == null) {
            return actual == expected;
        }
        if (actual instanceof Number a && expected instanceof Number b) {
            return toDecimal(a).compareTo(toDecimal(b)) == 0;
        }
        return Objects.equals(actual, expected) || String.valueOf(actual).equals(String.valueOf(expected));
    }

    /** 不可比较（任一侧为空或非数值文本）返回 null，调用方按"没命中"处理。 */
    private static Integer compare(Object actual, Object expected) {
        if (actual == null || expected == null) {
            return null;
        }
        if (actual instanceof Number a && expected instanceof Number b) {
            return toDecimal(a).compareTo(toDecimal(b));
        }
        if (actual instanceof Comparable<?> && expected instanceof Comparable<?>) {
            try {
                @SuppressWarnings("unchecked")
                Comparable<Object> ca = (Comparable<Object>) actual;
                return Integer.signum(ca.compareTo(expected));
            } catch (ClassCastException e) {
                // 落到字符串比较
            }
        }
        return Integer.signum(String.valueOf(actual).compareTo(String.valueOf(expected)));
    }

    private static boolean anyOf(Object actual, Object expected) {
        if (!(expected instanceof Collection<?> values)) {
            throw new SemanticRequestException("in/not_in 的 value 必须是数组：" + expected);
        }
        for (Object v : values) {
            if (sameValue(actual, v)) {
                return true;
            }
        }
        return false;
    }

    private static boolean contains(Object actual, Object expected) {
        if (actual == null || expected == null) {
            return false;
        }
        if (actual instanceof Collection<?> values) {
            return values.contains(expected);
        }
        return String.valueOf(actual).contains(String.valueOf(expected));
    }

    private static BigDecimal toDecimal(Number n) {
        return new BigDecimal(String.valueOf(n));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object o) {
        if (!(o instanceof Map)) {
            throw new SemanticRequestException("条件结构必须是对象：" + o);
        }
        return (Map<String, Object>) o;
    }

    private static List<?> asList(Object o, String key) {
        if (!(o instanceof List<?> list)) {
            throw new SemanticRequestException(key + " 的值必须是数组：" + o);
        }
        return list;
    }
}
