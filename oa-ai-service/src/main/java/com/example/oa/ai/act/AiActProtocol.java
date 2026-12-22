package com.example.oa.ai.act;

import com.example.oa.common.dto.AiActParseResponse;
import com.example.oa.common.dto.AiActPatch;
import com.example.oa.common.dto.AiActQueryPlanResponse;
import com.example.oa.common.dto.AiActReviseResponse;
import com.example.oa.common.dto.AiActRouteResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * B72：动作解析 / 修订的 JSON 协议；B105 增加「问 or 办」路由结果解析；
 * B121 增加员工查询计划解析，B124 扩展到考勤/请假/额度四个受限实体。
 * <p>
 * 只做三件事：剥代码围栏、解析 JSON、把结果收敛成**调用方可以直接判空**的结构。
 * 模型输出不可信：动作不在白名单、参数不是对象、patch 步号缺失，一律降级成 clarify / 空 patch，
 * 由 business 侧再校验一遍（plans/71 §六「绝不猜参数」）。
 */
public final class AiActProtocol {

    /** 唯一白名单，与 business 侧 ActionRegistry 保持一致。 */
    public static final Set<String> ACTION_TYPES = Set.of(
            "leave.apply", "leave.cancel", "approval.batch", "notice.publish");

    /** B121：模型查询计划允许的请求范围；未说范围时用 unspecified。 */
    public static final Set<String> REQUESTED_SCOPES = Set.of("self", "department", "company", "unspecified");
    /** B126：允许的考勤统计指标；普通明细查询的 metric 为 null。 */
    public static final Set<String> QUERY_METRICS = Set.of("attendance_rate", "late_count");
    private static final int MAX_ATTENDANCE_RATE_DAYS = 62;
    private static final int MAX_LATE_COUNT_DAYS = 366;
    /** B121/B124：四个允许实体各自的过滤字段白名单；身份字段永远由 business 按登录态重算。 */
    public static final Map<String, Set<String>> QUERY_FIELDS = Map.of(
            "employee", Set.of("real_name", "employee_no", "position", "status"),
            "attendance_record", Set.of("real_name", "employee_no", "check_in_date", "check_in_time",
                    "check_in_type", "time_label"),
            "leave_request", Set.of("real_name", "employee_no", "leave_type", "status", "start_date",
                    "end_date", "duration_days"),
            "leave_balance", Set.of("real_name", "employee_no", "leave_type", "year", "total_days",
                    "used_days", "remaining_days"));
    private static final Set<String> QUERY_OPS =
            Set.of("eq", "ne", "gt", "gte", "lt", "lte", "in", "not_in", "contains");
    private static final Set<String> IDENTITY_FIELDS = Set.of("id", "department_id", "employee_id");

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private AiActProtocol() {
    }

    /** 解析 `POST /ai/act/parse` 的正文；失败时写 clarify，不抛异常。 */
    public static void fillParse(String content, AiActParseResponse response) {
        JsonNode node = read(content);
        if (node == null) {
            response.setClarify("解析结果不是合法 JSON，请换个说法");
            return;
        }
        String actionType = text(node, "actionType");
        String clarify = text(node, "clarify");
        if (actionType == null || actionType.isBlank() || !ACTION_TYPES.contains(actionType)) {
            response.setActionType(null);
            response.setClarify(clarify == null || clarify.isBlank()
                    ? "没听出要执行哪个动作（支持：提交请假、撤回请假、批量审批、发通知）"
                    : clarify);
            return;
        }
        response.setActionType(actionType);
        response.setParams(map(node.get("params")));
        response.setClarify(clarify == null || clarify.isBlank() ? null : clarify);
    }

    /** 解析 `POST /ai/act/revise` 的正文；失败时返回空 patch（business 报「没听懂怎么改」）。 */
    public static void fillRevise(String content, AiActReviseResponse response) {
        JsonNode node = read(content);
        JsonNode patchNode = node == null ? null : node.get("patch");
        if (patchNode == null || !patchNode.isArray()) {
            response.setPatch(List.of());
            return;
        }
        List<AiActPatch> patches = new ArrayList<>();
        for (JsonNode item : patchNode) {
            if (item == null || !item.isObject()) {
                continue;
            }
            Integer stepNo = item.hasNonNull("stepNo") && item.get("stepNo").canConvertToInt()
                    ? item.get("stepNo").asInt() : null;
            if (stepNo == null || stepNo < 1) {
                continue;
            }
            AiActPatch patch = new AiActPatch();
            patch.setStepNo(stepNo);
            String action = text(item, "action");
            patch.setAction(action == null || action.isBlank() ? null : action);
            patch.setParams(map(item.get("params")));
            patch.setRationale(text(item, "rationale"));
            patches.add(patch);
        }
        response.setPatch(patches);
    }

    /**
     * B105：解析 `POST /ai/act/route` 的正文——只认 {@code act}/{@code query}，
     * 其余（非法值/空内容/不是 JSON）一律当 {@code ask}。
     * <p>
     * 降级是安全的：误判成提问只会走知识库检索，不产生任何写操作。
     */
    public static void fillRoute(String content, AiActRouteResponse response) {
        JsonNode node = read(content);
        String kind = node == null ? null : text(node, "kind");
        response.setKind("act".equals(kind) || "query".equals(kind) ? kind : "ask");
    }

    /**
     * B121/B124/B126：解析 {@code POST /ai/act/query-plan} 的正文（明细或考勤统计）。
     * <p>
     * 不合法、实体/范围/过滤字段/运算符不在白名单、模型标记 degraded 时标记 degraded，query 置空；
     * 模型偷塞的 id / department_id / employee_id 过滤一律丢弃（business 还会再丢弃一次并加自己的范围条件）。
     * traverse 强制为空数组，只允许四个受限实体的明细筛选，不做关联跳转。
     * metric 存在时只认 attendance_rate / late_count 及合法日期区间（62 / 366 天上限），不再要求 query。
     */
    public static void fillQueryPlan(String content, AiActQueryPlanResponse response) {
        JsonNode node = read(content);
        if (node == null || !node.isObject()) {
            degrade(response, "查询计划不是合法 JSON");
            return;
        }
        JsonNode degradedNode = node.get("degraded");
        if (degradedNode != null && degradedNode.asBoolean(false)) {
            degrade(response, "模型标记为不支持");
            return;
        }
        String requested = text(node, "requestedScope");
        requested = requested == null ? "unspecified" : requested.trim().toLowerCase();
        if (requested.isBlank()) {
            requested = "unspecified";
        }
        if (!REQUESTED_SCOPES.contains(requested)) {
            degrade(response, "查询计划的范围不在白名单");
            return;
        }
        String metricRaw = text(node, "metric");
        String metric = metricRaw == null || metricRaw.isBlank() ? null : metricRaw.trim().toLowerCase();
        if (metric != null) {
            if (!QUERY_METRICS.contains(metric)) {
                degrade(response, "查询计划的统计指标不在白名单");
                return;
            }
            DateRange range = parseDateRange(text(node, "dateFrom"), text(node, "dateTo"));
            if (range == null) {
                degrade(response, "查询计划的日期范围不合法");
                return;
            }
            int maxDays = "attendance_rate".equals(metric)
                    ? MAX_ATTENDANCE_RATE_DAYS : MAX_LATE_COUNT_DAYS;
            if (ChronoUnit.DAYS.between(range.from(), range.to()) + 1 > maxDays) {
                degrade(response, "查询计划的日期范围超过上限");
                return;
            }
            response.setRequestedScope(requested);
            response.setTargetDepartmentName(blankToNull(text(node, "targetDepartmentName")));
            response.setMetric(metric);
            response.setDateFrom(range.from().toString());
            response.setDateTo(range.to().toString());
            response.setQuery(null);
            response.setDegraded(false);
            response.setReason(null);
            return;
        }
        JsonNode queryNode = node.get("query");
        if (queryNode == null || !queryNode.isObject()) {
            degrade(response, "查询计划缺少 query");
            return;
        }
        String entity = text(queryNode, "entity");
        entity = entity == null ? null : entity.trim();
        Set<String> allowedFields = entity == null ? null : QUERY_FIELDS.get(entity);
        if (allowedFields == null) {
            degrade(response, "查询计划实体不在白名单");
            return;
        }
        JsonNode filtersNode = queryNode.get("filters");
        if (filtersNode != null && !filtersNode.isNull() && !filtersNode.isArray()) {
            degrade(response, "查询计划的 filters 必须是数组");
            return;
        }
        List<AiActQueryPlanResponse.Filter> filters = new ArrayList<>();
        if (filtersNode != null && filtersNode.isArray()) {
            for (JsonNode item : filtersNode) {
                if (item == null || !item.isObject()) {
                    degrade(response, "查询计划的 filter 必须是对象");
                    return;
                }
                String field = text(item, "field");
                if (field == null || field.isBlank()) {
                    degrade(response, "查询计划的 filter 缺 field");
                    return;
                }
                field = field.trim();
                if (IDENTITY_FIELDS.contains(field)) {
                    continue;
                }
                if (!allowedFields.contains(field)) {
                    degrade(response, "查询计划包含不允许的过滤字段");
                    return;
                }
                String op = text(item, "op");
                op = op == null || op.isBlank() ? "eq" : op.trim().toLowerCase();
                if (!QUERY_OPS.contains(op)) {
                    degrade(response, "查询计划包含不允许的过滤运算符");
                    return;
                }
                JsonNode valueNode = item.get("value");
                if (valueNode == null || valueNode.isNull() || valueNode.isObject()) {
                    degrade(response, "查询计划的 filter 缺 value");
                    return;
                }
                Object value = MAPPER.convertValue(valueNode, Object.class);
                if (("in".equals(op) || "not_in".equals(op))
                        && (!(value instanceof List<?> values) || values.isEmpty())) {
                    degrade(response, "查询计划的 in/not_in 需要非空数组");
                    return;
                }
                AiActQueryPlanResponse.Filter filter = new AiActQueryPlanResponse.Filter();
                filter.setField(field);
                filter.setOp(op);
                filter.setValue(value);
                filters.add(filter);
            }
        }
        AiActQueryPlanResponse.Query query = new AiActQueryPlanResponse.Query();
        query.setEntity(entity);
        query.setFilters(filters);
        query.setTraverse(List.of());

        String target = text(node, "targetDepartmentName");
        response.setRequestedScope(requested);
        response.setTargetDepartmentName(blankToNull(target));
        response.setMetric(null);
        response.setDateFrom(null);
        response.setDateTo(null);
        response.setQuery(query);
        response.setDegraded(false);
        response.setReason(null);
    }

    private static void degrade(AiActQueryPlanResponse response, String reason) {
        response.setRequestedScope(null);
        response.setTargetDepartmentName(null);
        response.setMetric(null);
        response.setDateFrom(null);
        response.setDateTo(null);
        response.setQuery(null);
        response.setDegraded(true);
        response.setReason(reason);
    }

    private static DateRange parseDateRange(String fromRaw, String toRaw) {
        if (fromRaw == null || toRaw == null) {
            return null;
        }
        try {
            LocalDate from = LocalDate.parse(fromRaw.trim());
            LocalDate to = LocalDate.parse(toRaw.trim());
            return from.isAfter(to) ? null : new DateRange(from, to);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private record DateRange(LocalDate from, LocalDate to) {
    }

    /** 从模型正文里抽 JSON：容忍 ```json 围栏与前后解释文字。 */
    static JsonNode read(String content) {
        if (content == null) {
            return null;
        }
        String cleaned = stripFence(content.trim());
        int start = cleaned.indexOf('{');
        int end = cleaned.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        try {
            return MAPPER.readTree(cleaned.substring(start, end + 1));
        } catch (Exception e) {
            return null;
        }
    }

    private static String stripFence(String value) {
        if (!value.startsWith("```")) {
            return value;
        }
        int firstLine = value.indexOf('\n');
        if (firstLine < 0) {
            return value;
        }
        String body = value.substring(firstLine + 1);
        int fence = body.lastIndexOf("```");
        return fence >= 0 ? body.substring(0, fence) : body;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private static Map<String, Object> map(JsonNode node) {
        if (node == null || !node.isObject()) {
            return new LinkedHashMap<>();
        }
        return MAPPER.convertValue(node, MAPPER.getTypeFactory()
                .constructMapType(LinkedHashMap.class, String.class, Object.class));
    }
}
