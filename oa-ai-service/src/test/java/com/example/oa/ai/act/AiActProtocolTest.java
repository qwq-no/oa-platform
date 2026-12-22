package com.example.oa.ai.act;

import com.example.oa.common.dto.AiActParseResponse;
import com.example.oa.common.dto.AiActQueryPlanResponse;
import com.example.oa.common.dto.AiActReviseResponse;
import com.example.oa.common.dto.AiActRouteResponse;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** B72：模型正文 → 结构化动作；不可信输出必须降级成 clarify，绝不猜参数。 */
class AiActProtocolTest {

    @Test
    void parses_action_with_params() {
        AiActParseResponse response = new AiActParseResponse();
        AiActProtocol.fillParse("""
                {"actionType":"leave.apply","params":{"leaveType":"annual","startDate":"2027-12-01","endDate":"2027-12-02"},"clarify":""}
                """, response);
        assertEquals("leave.apply", response.getActionType());
        assertEquals("annual", response.getParams().get("leaveType"));
        assertNull(response.getClarify());
    }

    @Test
    void strips_code_fence_and_explanation() {
        AiActParseResponse response = new AiActParseResponse();
        AiActProtocol.fillParse("好的，结果如下：\n```json\n{\"actionType\":\"approval.batch\",\"params\":{}}\n```\n以上。",
                response);
        assertEquals("approval.batch", response.getActionType());
    }

    @Test
    void unknown_action_becomes_clarify() {
        AiActParseResponse response = new AiActParseResponse();
        AiActProtocol.fillParse("{\"actionType\":\"sql.exec\",\"params\":{},\"clarify\":\"\"}", response);
        assertNull(response.getActionType());
        assertNotNull(response.getClarify());
        assertTrue(response.getClarify().contains("动作"));
    }

    @Test
    void invalid_json_becomes_clarify() {
        AiActParseResponse response = new AiActParseResponse();
        AiActProtocol.fillParse("我不太确定", response);
        assertNull(response.getActionType());
        assertTrue(response.getClarify().contains("JSON"));
    }

    @Test
    void revise_keeps_only_valid_patches() {
        AiActReviseResponse response = new AiActReviseResponse();
        AiActProtocol.fillRevise("""
                {"patch":[
                  {"stepNo":2,"action":"approval.batch","params":{"items":[{"leaveId":"L1","decision":"approve"}]},"rationale":"改为通过"},
                  {"stepNo":0,"action":"notice.publish"},
                  {"rationale":"没有步号"}
                ]}
                """, response);
        assertEquals(1, response.getPatch().size());
        assertEquals(2, response.getPatch().get(0).getStepNo());
        assertEquals("改为通过", response.getPatch().get(0).getRationale());
    }

    @Test
    void revise_without_patch_returns_empty() {
        AiActReviseResponse response = new AiActReviseResponse();
        AiActProtocol.fillRevise("{\"nothing\":1}", response);
        assertNotNull(response.getPatch());
        assertTrue(response.getPatch().isEmpty());
    }

    @Test
    void route_act() {
        AiActRouteResponse response = new AiActRouteResponse();
        AiActProtocol.fillRoute("{\"kind\":\"act\"}", response);
        assertEquals("act", response.getKind());
    }

    @Test
    void route_ask() {
        AiActRouteResponse response = new AiActRouteResponse();
        AiActProtocol.fillRoute("{\"kind\":\"ask\"}", response);
        assertEquals("ask", response.getKind());
    }

    @Test
    void route_invalid_kind_becomes_ask() {
        AiActRouteResponse response = new AiActRouteResponse();
        AiActProtocol.fillRoute("{\"kind\":\"execute\"}", response);
        assertEquals("ask", response.getKind());
    }

    @Test
    void route_strips_code_fence() {
        AiActRouteResponse response = new AiActRouteResponse();
        AiActProtocol.fillRoute("好的：\n```json\n{\"kind\":\"act\"}\n```", response);
        assertEquals("act", response.getKind());
    }

    @Test
    void route_empty_content_becomes_ask() {
        AiActRouteResponse response = new AiActRouteResponse();
        AiActProtocol.fillRoute("", response);
        assertEquals("ask", response.getKind());
    }

    @Test
    void route_query() {
        AiActRouteResponse response = new AiActRouteResponse();
        AiActProtocol.fillRoute("{\"kind\":\"query\"}", response);
        assertEquals("query", response.getKind());
    }

    @Test
    void query_plan_parses_employee_plan_and_drops_identity_filters() {
        AiActQueryPlanResponse response = new AiActQueryPlanResponse();
        AiActProtocol.fillQueryPlan("""
                {"requestedScope":"department","targetDepartmentName":"","query":{
                  "entity":"employee",
                  "filters":[
                    {"field":"status","op":"eq","value":1},
                    {"field":"id","op":"in","value":["E9"]},
                    {"field":"department_id","op":"eq","value":"d9"}
                  ],
                  "traverse":[{"relation":"employee_in_department","depth":1}]
                }}
                """, response);
        assertEquals(false, response.isDegraded());
        assertEquals("department", response.getRequestedScope());
        assertNotNull(response.getQuery());
        assertEquals("employee", response.getQuery().getEntity());
        assertEquals(1, response.getQuery().getFilters().size());
        assertEquals("status", response.getQuery().getFilters().get(0).getField());
        assertEquals("eq", response.getQuery().getFilters().get(0).getOp());
        assertEquals(1, response.getQuery().getFilters().get(0).getValue());
        assertTrue(response.getQuery().getTraverse().isEmpty());
    }

    @Test
    void query_plan_missing_scope_defaults_to_unspecified() {
        AiActQueryPlanResponse response = new AiActQueryPlanResponse();
        AiActProtocol.fillQueryPlan(
                "{\"query\":{\"entity\":\"employee\",\"filters\":[],\"traverse\":[]}}", response);
        assertTrue(!response.isDegraded());
        assertEquals("unspecified", response.getRequestedScope());
        assertEquals("employee", response.getQuery().getEntity());
        assertTrue(response.getQuery().getFilters().isEmpty());
    }

    @Test
    void query_plan_invalid_json_degrades() {
        AiActQueryPlanResponse response = new AiActQueryPlanResponse();
        AiActProtocol.fillQueryPlan("我不太确定怎么查", response);
        assertTrue(response.isDegraded());
        assertNull(response.getQuery());
        assertNotNull(response.getReason());
    }

    @Test
    void query_plan_non_employee_entity_degrades() {
        AiActQueryPlanResponse response = new AiActQueryPlanResponse();
        AiActProtocol.fillQueryPlan(
                "{\"requestedScope\":\"company\",\"query\":{\"entity\":\"department\",\"filters\":[]}}",
                response);
        assertTrue(response.isDegraded());
        assertNull(response.getQuery());
    }

    @Test
    void query_plan_rejects_field_outside_whitelist() {
        AiActQueryPlanResponse response = new AiActQueryPlanResponse();
        AiActProtocol.fillQueryPlan("""
                {"requestedScope":"self","query":{"entity":"employee","filters":[
                  {"field":"salary","op":"gt","value":1}
                ]}}
                """, response);
        assertTrue(response.isDegraded());
        assertNull(response.getQuery());
    }

    @Test
    void query_plan_rejects_unknown_scope_and_bad_in_filter() {
        AiActQueryPlanResponse badScope = new AiActQueryPlanResponse();
        AiActProtocol.fillQueryPlan(
                "{\"requestedScope\":\"world\",\"query\":{\"entity\":\"employee\",\"filters\":[]}}",
                badScope);
        assertTrue(badScope.isDegraded());

        AiActQueryPlanResponse badIn = new AiActQueryPlanResponse();
        AiActProtocol.fillQueryPlan("""
                {"requestedScope":"department","query":{"entity":"employee","filters":[
                  {"field":"status","op":"in","value":[]}
                ]}}
                """, badIn);
        assertTrue(badIn.isDegraded());
        assertNull(badIn.getQuery());
    }

    @Test
    void query_plan_attendance_allows_only_attendance_fields_and_drops_identity_filters() {
        AiActQueryPlanResponse response = new AiActQueryPlanResponse();
        AiActProtocol.fillQueryPlan("""
                {"requestedScope":"department","query":{"entity":"attendance_record","filters":[
                  {"field":"check_in_date","op":"gte","value":"2026-12-01"},
                  {"field":"check_in_time","op":"gte","value":"2026-12-01 00:00:00"},
                  {"field":"check_in_type","op":"eq","value":"normal"},
                  {"field":"time_label","op":"contains","value":"上午"},
                  {"field":"real_name","op":"contains","value":"黄"},
                  {"field":"employee_no","op":"eq","value":"EMP9012"},
                  {"field":"id","op":"eq","value":"att1"},
                  {"field":"department_id","op":"eq","value":"d4"},
                  {"field":"employee_id","op":"eq","value":"demo-e-9012"}
                ],"traverse":[{"relation":"employee_in_department","depth":1}]}}
                """, response);

        assertFalse(response.isDegraded());
        assertEquals("attendance_record", response.getQuery().getEntity());
        assertEquals(List.of("check_in_date", "check_in_time", "check_in_type", "time_label",
                "real_name", "employee_no"), fieldNames(response));
        assertTrue(response.getQuery().getTraverse().isEmpty());
    }

    @Test
    void query_plan_leave_request_allows_leave_fields_and_drops_identity_filters() {
        AiActQueryPlanResponse response = new AiActQueryPlanResponse();
        AiActProtocol.fillQueryPlan("""
                {"requestedScope":"self","query":{"entity":"leave_request","filters":[
                  {"field":"real_name","op":"contains","value":"黄"},
                  {"field":"employee_no","op":"eq","value":"EMP9012"},
                  {"field":"leave_type","op":"eq","value":"annual"},
                  {"field":"status","op":"eq","value":"approved"},
                  {"field":"start_date","op":"gte","value":"2026-12-01"},
                  {"field":"end_date","op":"lte","value":"2026-12-31"},
                  {"field":"duration_days","op":"gte","value":1},
                  {"field":"id","op":"eq","value":"leave1"},
                  {"field":"department_id","op":"eq","value":"d4"},
                  {"field":"employee_id","op":"eq","value":"demo-e-9012"}
                ],"traverse":[]}}
                """, response);

        assertFalse(response.isDegraded());
        assertEquals("leave_request", response.getQuery().getEntity());
        assertEquals(List.of("real_name", "employee_no", "leave_type", "status",
                "start_date", "end_date", "duration_days"), fieldNames(response));
    }

    @Test
    void query_plan_leave_balance_allows_only_balance_fields_and_drops_identity_filters() {
        AiActQueryPlanResponse response = new AiActQueryPlanResponse();
        AiActProtocol.fillQueryPlan("""
                {"requestedScope":"self","query":{"entity":"leave_balance","filters":[
                  {"field":"real_name","op":"contains","value":"孙"},
                  {"field":"employee_no","op":"eq","value":"EMP0005"},
                  {"field":"leave_type","op":"eq","value":"annual"},
                  {"field":"year","op":"eq","value":2026},
                  {"field":"total_days","op":"gte","value":1},
                  {"field":"used_days","op":"gte","value":0},
                  {"field":"remaining_days","op":"gt","value":0},
                  {"field":"id","op":"eq","value":"lb1"},
                  {"field":"department_id","op":"eq","value":"d4"},
                  {"field":"employee_id","op":"eq","value":"e5"}
                ],"traverse":[]}}
                """, response);

        assertFalse(response.isDegraded());
        assertEquals("leave_balance", response.getQuery().getEntity());
        assertEquals(List.of("real_name", "employee_no", "leave_type", "year",
                "total_days", "used_days", "remaining_days"), fieldNames(response));
    }

    @Test
    void query_plan_explicit_degraded_flag_degrades() {
        AiActQueryPlanResponse response = new AiActQueryPlanResponse();
        AiActProtocol.fillQueryPlan("""
                {"degraded":true,"reason":"需要统计能力","requestedScope":"company",
                 "query":{"entity":"leave_request","filters":[],"traverse":[]}}
                """, response);

        assertTrue(response.isDegraded());
        assertNull(response.getQuery());
        assertEquals("模型标记为不支持", response.getReason());
    }

    @Test
    void query_plan_rejects_field_from_another_entity_whitelist() {
        AiActQueryPlanResponse response = new AiActQueryPlanResponse();
        AiActProtocol.fillQueryPlan("""
                {"requestedScope":"company","query":{"entity":"attendance_record","filters":[
                  {"field":"position","op":"eq","value":"职员"}
                ],"traverse":[]}}
                """, response);

        assertTrue(response.isDegraded());
        assertNull(response.getQuery());
    }

    @Test
    void query_plan_missing_or_unknown_entity_degrades() {
        AiActQueryPlanResponse missing = new AiActQueryPlanResponse();
        AiActProtocol.fillQueryPlan(
                "{\"requestedScope\":\"self\",\"query\":{\"filters\":[],\"traverse\":[]}}", missing);
        assertTrue(missing.isDegraded());
        assertNull(missing.getQuery());

        AiActQueryPlanResponse unknown = new AiActQueryPlanResponse();
        AiActProtocol.fillQueryPlan("""
                {"requestedScope":"self","query":{"entity":"attendance_daily_stats","filters":[],"traverse":[]}}
                """, unknown);
        assertTrue(unknown.isDegraded());
        assertNull(unknown.getQuery());
    }

    @Test
    void query_plan_metric_attendance_rate_does_not_require_query() {
        AiActQueryPlanResponse response = new AiActQueryPlanResponse();
        AiActProtocol.fillQueryPlan("""
                {"requestedScope":"department","targetDepartmentName":"","metric":"attendance_rate",
                 "dateFrom":"2026-12-01","dateTo":"2026-12-31"}
                """, response);

        assertFalse(response.isDegraded());
        assertEquals("department", response.getRequestedScope());
        assertEquals("attendance_rate", response.getMetric());
        assertEquals("2026-12-01", response.getDateFrom());
        assertEquals("2026-12-31", response.getDateTo());
        assertNull(response.getQuery());
        assertNull(response.getTargetDepartmentName());
    }

    @Test
    void query_plan_metric_late_count_takes_priority_over_query() {
        AiActQueryPlanResponse response = new AiActQueryPlanResponse();
        AiActProtocol.fillQueryPlan("""
                {"requestedScope":"self","metric":"late_count","dateFrom":"2026-12-01","dateTo":"2026-12-31",
                 "query":{"entity":"attendance_record","filters":[],"traverse":[]}}
                """, response);

        assertFalse(response.isDegraded());
        assertEquals("late_count", response.getMetric());
        assertEquals("2026-12-01", response.getDateFrom());
        assertEquals("2026-12-31", response.getDateTo());
        assertNull(response.getQuery());
    }

    @Test
    void query_plan_metric_unknown_degrades() {
        AiActQueryPlanResponse response = new AiActQueryPlanResponse();
        AiActProtocol.fillQueryPlan("""
                {"requestedScope":"self","metric":"overtime_rank","dateFrom":"2026-12-01","dateTo":"2026-12-31"}
                """, response);

        assertTrue(response.isDegraded());
        assertNull(response.getMetric());
        assertNull(response.getQuery());
    }

    @Test
    void query_plan_metric_rejects_missing_bad_or_reversed_dates() {
        AiActQueryPlanResponse missing = new AiActQueryPlanResponse();
        AiActProtocol.fillQueryPlan(
                "{\"requestedScope\":\"self\",\"metric\":\"late_count\",\"dateFrom\":\"2026-12-01\"}", missing);
        assertTrue(missing.isDegraded());
        assertNull(missing.getMetric());

        AiActQueryPlanResponse bad = new AiActQueryPlanResponse();
        AiActProtocol.fillQueryPlan("""
                {"requestedScope":"self","metric":"late_count","dateFrom":"2026/12/01","dateTo":"2026-12-31"}
                """, bad);
        assertTrue(bad.isDegraded());
        assertNull(bad.getMetric());

        AiActQueryPlanResponse reversed = new AiActQueryPlanResponse();
        AiActProtocol.fillQueryPlan("""
                {"requestedScope":"self","metric":"attendance_rate","dateFrom":"2026-12-31","dateTo":"2026-12-01"}
                """, reversed);
        assertTrue(reversed.isDegraded());
        assertNull(reversed.getMetric());
    }

    @Test
    void query_plan_metric_checks_inclusive_max_range() {
        LocalDate from = LocalDate.of(2026, 1, 1);
        AiActQueryPlanResponse rate62 = metricPlan("attendance_rate", from, from.plusDays(61));
        assertFalse(rate62.isDegraded());
        AiActQueryPlanResponse rate63 = metricPlan("attendance_rate", from, from.plusDays(62));
        assertTrue(rate63.isDegraded());
        assertNull(rate63.getMetric());

        AiActQueryPlanResponse late366 = metricPlan("late_count", from, from.plusDays(365));
        assertFalse(late366.isDegraded());
        AiActQueryPlanResponse late367 = metricPlan("late_count", from, from.plusDays(366));
        assertTrue(late367.isDegraded());
        assertNull(late367.getMetric());
    }

    private static AiActQueryPlanResponse metricPlan(String metric, LocalDate from, LocalDate to) {
        AiActQueryPlanResponse response = new AiActQueryPlanResponse();
        AiActProtocol.fillQueryPlan("{\"requestedScope\":\"self\",\"metric\":\"" + metric
                + "\",\"dateFrom\":\"" + from + "\",\"dateTo\":\"" + to + "\"}", response);
        return response;
    }

    private static List<String> fieldNames(AiActQueryPlanResponse response) {
        return response.getQuery().getFilters().stream()
                .map(AiActQueryPlanResponse.Filter::getField).toList();
    }
}
