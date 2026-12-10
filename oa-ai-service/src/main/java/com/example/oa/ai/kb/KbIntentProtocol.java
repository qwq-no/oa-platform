package com.example.oa.ai.kb;

import com.example.oa.common.dto.KbIntentResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 意图判定输出的解析（B59）。
 * <p>
 * 模型输出不可全信：可能带 ```json 围栏、可能多一句解释、可能把天数写成 "5" 或 5。
 * 这里的口径是"能救就救，救不回来就降级"——判不出意图时返回 {@code policy}，
 * 因为检索链路是稳定的，而按 instance 乱调人员数据会让答案跑偏。
 */
public final class KbIntentProtocol {

    static final Set<String> INTENTS = Set.of("policy", "instance", "mixed");
    static final int MAX_DAYS = 365;
    static final int MAX_TEXT = 20;
    static final int MAX_QUERY = 60;
    private static final Pattern EMPLOYEE_NO = Pattern.compile("^[A-Za-z]{2,6}\\d{3,6}$");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private KbIntentProtocol() {
    }

    /** 解析失败不抛异常：把 {@code degraded=true} 与原因写进 {@code response}，调用方照常走 policy。 */
    public static void fill(String content, KbIntentResponse response) {
        String json = slice(content);
        if (json == null) {
            degrade(response, "输出里没有 JSON");
            return;
        }
        JsonNode root;
        try {
            root = MAPPER.readTree(json);
        } catch (Exception e) {
            degrade(response, "JSON 不合法: " + e.getMessage());
            return;
        }
        String intent = text(root, "intent").toLowerCase(Locale.ROOT);
        if (!INTENTS.contains(intent)) {
            degrade(response, "intent 非法: " + intent);
            return;
        }
        response.setIntent(intent);
        String employeeNo = text(root, "employeeNo");
        if (EMPLOYEE_NO.matcher(employeeNo).matches()) {
            response.setEmployeeNo(employeeNo.toUpperCase(Locale.ROOT));
        }
        response.setDeptName(limit(text(root, "deptName")));
        response.setLeaveType(limit(text(root, "leaveType")));
        String policyQuery = text(root, "policyQuery");
        if (!policyQuery.isBlank()) {
            response.setPolicyQuery(policyQuery.length() <= MAX_QUERY ? policyQuery
                    : policyQuery.substring(0, MAX_QUERY));
        }
        response.setDays(days(root));
    }

    /** 从"可能带闲聊/围栏"的正文里抠出第一个 JSON 对象。 */
    private static String slice(String content) {
        if (content == null || content.isBlank()) {
            return null;
        }
        int open = content.indexOf('{');
        int close = content.lastIndexOf('}');
        return open >= 0 && close > open ? content.substring(open, close + 1) : null;
    }

    private static Integer days(JsonNode root) {
        JsonNode node = root.path("days");
        if (node.isMissingNode() || node.isNull()) {
            return null;
        }
        Integer value = node.isNumber() ? Integer.valueOf(node.asInt()) : parseInt(node.asText(""));
        return value != null && value >= 1 && value <= MAX_DAYS ? value : null;
    }

    private static Integer parseInt(String raw) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String text(JsonNode root, String field) {
        JsonNode node = root.path(field);
        return node.isMissingNode() || node.isNull() ? "" : node.asText("").trim();
    }

    private static String limit(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.length() <= MAX_TEXT ? value : value.substring(0, MAX_TEXT);
    }

    private static void degrade(KbIntentResponse response, String reason) {
        response.setIntent("policy");
        response.setDegraded(true);
        response.setReason(reason);
    }
}
