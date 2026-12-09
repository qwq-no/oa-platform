package com.example.oa.business.semantic.support;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 把 DSL / 结论翻译成中文人话——catalog 里的 {@code whenText} 是给模型看的，
 * 模型看不懂 {@code {"all":[{"field":"duration_days"...}]}}。
 * <p>
 * 字段与审批角色的中文名是一张固定词表（不是规则分支）：新增字段时补词表即可，
 * 查不到时退回字段原名，不会因为少一个译名就求值失败。
 */
public final class RuleText {

    private static final Map<String, String> FIELD_LABELS = new HashMap<>();
    private static final Map<String, String> APPROVER_LABELS = new HashMap<>();

    static {
        FIELD_LABELS.put("duration_days", "请假天数");
        FIELD_LABELS.put("applicant_is_dept_manager", "申请人是否为部门负责人");
        FIELD_LABELS.put("applicant_id", "申请人");
        FIELD_LABELS.put("department_id", "部门");
        FIELD_LABELS.put("today", "今天");
        FIELD_LABELS.put("days", "天数");

        APPROVER_LABELS.put("dept_manager", "部门负责人");
        APPROVER_LABELS.put("parent_dept_manager", "上级部门负责人");
        APPROVER_LABELS.put("hr_director", "人事总监");
        APPROVER_LABELS.put("gm", "总经理");
    }

    private RuleText() {
    }

    public static String fieldLabel(String field) {
        return FIELD_LABELS.getOrDefault(field, field);
    }

    public static String approverLabel(String key) {
        return APPROVER_LABELS.getOrDefault(key, key);
    }

    /** "请假天数 > 3 且 ≤ 7"：同字段连续出现时第二次省略字段名。 */
    public static String whenText(Map<String, Object> when) {
        Node node = toNode(when);
        return node.text;
    }

    public static String thenText(Map<String, Object> then) {
        if (then == null) {
            return "";
        }
        Object conclusion = then.get("conclusion");
        if (conclusion != null && !String.valueOf(conclusion).isBlank()) {
            return String.valueOf(conclusion);
        }
        Object require = then.get("require");
        if (require instanceof Collection<?> list && !list.isEmpty()) {
            StringBuilder sb = new StringBuilder("需");
            boolean first = true;
            for (Object o : list) {
                if (!first) {
                    sb.append(" + ");
                }
                sb.append(approverLabel(String.valueOf(o)));
                first = false;
            }
            return sb.toString();
        }
        return "";
    }

    private static Node toNode(Map<String, Object> expr) {
        if (expr == null || expr.isEmpty()) {
            return new Node(null, "无条件");
        }
        if (expr.containsKey("all")) {
            return combine(expr.get("all"), " 且 ");
        }
        if (expr.containsKey("any")) {
            return combine(expr.get("any"), " 或 ");
        }
        String field = String.valueOf(expr.get("field"));
        String op = String.valueOf(expr.get("op"));
        Object value = expr.get("value");
        String text = fieldLabel(field) + " " + opText(op) + " " + valueText(op, value);
        return new Node(field, text);
    }

    private static Node combine(Object raw, String joiner) {
        if (!(raw instanceof List<?> list)) {
            return new Node(null, String.valueOf(raw));
        }
        StringBuilder sb = new StringBuilder();
        String previousField = null;
        String commonField = null;
        for (int i = 0; i < list.size(); i++) {
            @SuppressWarnings("unchecked")
            Map<String, Object> child = (Map<String, Object>) list.get(i);
            Node node = toNode(child);
            if (i > 0) {
                sb.append(joiner);
            }
            if (i > 0 && node.field != null && node.field.equals(previousField)) {
                // 同一字段的第二个条件不再重复字段名："请假天数 > 3 且 ≤ 7"
                sb.append(stripField(node.text, node.field));
            } else {
                sb.append(node.text);
            }
            if (i == 0) {
                commonField = node.field;
            } else if (node.field == null || !node.field.equals(commonField)) {
                commonField = null;
            }
            previousField = node.field;
        }
        return new Node(commonField, sb.toString());
    }

    private static String stripField(String text, String field) {
        String label = fieldLabel(field);
        return text.startsWith(label) ? text.substring(label.length()).trim() : text;
    }

    private static String opText(String op) {
        return switch (op) {
            case "eq" -> "=";
            case "ne" -> "≠";
            case "gt" -> ">";
            case "gte" -> "≥";
            case "lt" -> "<";
            case "lte" -> "≤";
            case "in" -> "属于";
            case "not_in" -> "不属于";
            case "contains" -> "包含";
            default -> op;
        };
    }

    private static String valueText(String op, Object value) {
        if (value instanceof Boolean b) {
            return b ? "是" : "否";
        }
        if (value instanceof Collection<?> list) {
            StringBuilder sb = new StringBuilder();
            for (Object o : list) {
                if (sb.length() > 0) {
                    sb.append("、");
                }
                sb.append(valueText("", o));
            }
            return sb.toString();
        }
        if (value instanceof Number n) {
            String s = String.valueOf(n);
            return s.endsWith(".0") ? s.substring(0, s.length() - 2) : s;
        }
        return String.valueOf(value);
    }

    private static final class Node {
        /** 该子表达式只涉及同一个字段时记住它，供父层折叠字段名。 */
        private final String field;
        private final String text;

        private Node(String field, String text) {
            this.field = field;
            this.text = text;
        }
    }
}
