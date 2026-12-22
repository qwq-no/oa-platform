package com.example.oa.business.service;

import com.example.oa.business.context.UserContext;
import com.example.oa.business.feign.AiActClient;
import com.example.oa.business.feign.EmployeeFeignClient;
import com.example.oa.business.pojo.dto.EmployeeInternalDTO;
import com.example.oa.business.pojo.vo.AssistantDataQueryVO;
import com.example.oa.business.semantic.dto.SemanticQueryRequest;
import com.example.oa.business.semantic.service.SemanticQueryService;
import com.example.oa.business.semantic.support.SemanticRequestException;
import com.example.oa.business.semantic.vo.SemanticQueryResultVO;
import com.example.oa.business.support.DataScopeService;
import com.example.oa.common.dto.AiActQueryPlanRequest;
import com.example.oa.common.dto.AiActQueryPlanResponse;
import com.example.oa.common.result.Result;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * B121：助手受限员工查询——range 由后端重算、model 的 id/department_id 条件被丢弃、
 * 降级/超范围/跨部门不出数，答案只用查询行拼。
 */
class AssistantDataQueryServiceTest {

    private static final String EMPLOYEE = "E1";
    private static final String QUESTION = "我们部门有哪些在职员工";

    private AiActClient aiActClient;
    private SemanticQueryService semanticQueryService;
    private DataScopeService dataScopeService;
    private EmployeeFeignClient employeeFeignClient;
    private AssistantAttendanceStatsService attendanceStatsService;
    private AssistantDataQueryService service;

    @BeforeEach
    void setUp() {
        aiActClient = mock(AiActClient.class);
        semanticQueryService = mock(SemanticQueryService.class);
        dataScopeService = mock(DataScopeService.class);
        employeeFeignClient = mock(EmployeeFeignClient.class);
        attendanceStatsService = mock(AssistantAttendanceStatsService.class);
        service = new AssistantDataQueryService(aiActClient, semanticQueryService, dataScopeService,
                employeeFeignClient, attendanceStatsService);
        scope(1);
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void scope1_company_refused_with_exact_message_and_no_query() {
        stubPlan(plan("company", null));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "全公司有多少员工");

        assertTrue(vo.isRefused());
        assertEquals(0, vo.getRowCount());
        assertFalse(vo.isTruncated());
        assertEquals(1, vo.getScope());
        assertEquals("本人", vo.getScopeLabel());
        assertEquals("company", vo.getRequestedScope());
        assertNull(vo.getResultScope());
        assertNull(vo.getResultScopeLabel());
        assertEquals("你当前的数据范围是“本人”，无法查询全公司数据。", vo.getAnswer());
        verifyNoInteractions(semanticQueryService);
        verifyNoInteractions(dataScopeService);
    }

    @Test
    void scope1_department_refused_with_exact_message_and_no_query() {
        stubPlan(plan("department", null));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, QUESTION);

        assertTrue(vo.isRefused());
        assertEquals(0, vo.getRowCount());
        assertNull(vo.getResultScope());
        assertNull(vo.getResultScopeLabel());
        assertEquals("你当前的数据范围是“本人”，无法查询本部门及子部门数据。", vo.getAnswer());
        verifyNoInteractions(semanticQueryService);
    }

    @Test
    void scope1_self_uses_only_own_id_and_answers_from_query_rows() {
        stubPlan(plan("self", null));
        when(employeeFeignClient.getById(EMPLOYEE)).thenReturn(Result.success(employee("研发部")));
        stubRows(result(false, row("张三", "EMP9001")));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "我自己的员工信息");

        assertFalse(vo.isRefused());
        assertEquals("self", vo.getRequestedScope());
        assertEquals("self", vo.getResultScope());
        assertEquals("本人", vo.getResultScopeLabel());
        assertEquals(1, vo.getRowCount());
        assertTrue(vo.getAnswer().startsWith("本次查询范围：本人；你的数据权限：本人；共查到 1 名员工"));
        assertTrue(vo.getAnswer().contains("共查到 1 名员工"));
        assertTrue(vo.getAnswer().contains("张三（EMP9001）"));
        SemanticQueryRequest request = capturedSemantic();
        assertEquals("employee", request.getEntity());
        assertEquals(List.of(), request.getTraverse());
        assertEquals(1, request.getFilters().size());
        assertEquals("id", request.getFilters().get(0).getField());
        assertEquals("in", request.getFilters().get(0).getOp());
        assertEquals(List.of(EMPLOYEE), request.getFilters().get(0).getValue());
        verifyNoInteractions(dataScopeService);

        ArgumentCaptor<AiActQueryPlanRequest> planCaptor = ArgumentCaptor.forClass(AiActQueryPlanRequest.class);
        verify(aiActClient).queryPlan(planCaptor.capture());
        assertEquals("我自己的员工信息", planCaptor.getValue().getText());
        assertEquals("本人", planCaptor.getValue().getScopeLabel());
        assertEquals("研发部", planCaptor.getValue().getDeptName());
        assertEquals(LocalDate.now().toString(), planCaptor.getValue().getToday());
    }

    @Test
    void scope2_department_uses_visible_department_tree_ids() {
        scope(2);
        stubPlan(plan("department", null));
        when(dataScopeService.visibleEmployeeIds(EMPLOYEE, 2)).thenReturn(Set.of("E1", "E2"));
        stubRows(result(false, row("张三", "EMP9001"), row("李四", "EMP9002")));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, QUESTION);

        assertEquals(2, vo.getScope());
        assertEquals("本部门及子部门", vo.getScopeLabel());
        assertEquals("department", vo.getRequestedScope());
        assertEquals("department", vo.getResultScope());
        assertEquals("本部门及子部门", vo.getResultScopeLabel());
        assertEquals(2, vo.getRowCount());
        assertTrue(vo.getAnswer().startsWith(
                "本次查询范围：本部门及子部门；你的数据权限：本部门及子部门；共查到 2 名员工"));
        assertTrue(vo.getAnswer().contains("共查到 2 名员工"));
        verify(dataScopeService).visibleEmployeeIds(EMPLOYEE, 2);
        assertIdFilterContains(capturedSemantic(), "E1", "E2");
    }

    @Test
    void scope2_company_refused_without_query() {
        scope(2);
        stubPlan(plan("company", null));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "全公司有多少员工");

        assertTrue(vo.isRefused());
        assertEquals(0, vo.getRowCount());
        assertNull(vo.getResultScope());
        assertNull(vo.getResultScopeLabel());
        assertEquals("你当前的数据范围是“本部门及子部门”，无法查询全公司数据。", vo.getAnswer());
        verifyNoInteractions(semanticQueryService);
        verifyNoInteractions(dataScopeService);
    }

    @Test
    void scope3_department_still_uses_only_my_department_tree() {
        scope(3);
        stubPlan(plan("department", null));
        when(dataScopeService.visibleEmployeeIds(EMPLOYEE, 2)).thenReturn(Set.of("E5", "E6"));
        stubRows(result(false, row("王五", "EMP9005")));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, QUESTION);

        assertFalse(vo.isRefused());
        assertEquals(3, vo.getScope());
        assertEquals("全公司", vo.getScopeLabel());
        assertEquals("department", vo.getRequestedScope());
        assertEquals("department", vo.getResultScope());
        assertEquals("本部门及子部门", vo.getResultScopeLabel());
        assertTrue(vo.getAnswer().startsWith(
                "本次查询范围：本部门及子部门；你的数据权限：全公司；共查到 1 名员工"));
        assertFalse(vo.getAnswer().contains("全公司，共查到"));
        assertFalse(vo.getAnswer().contains("你当前的数据范围"));
        verify(dataScopeService).visibleEmployeeIds(EMPLOYEE, 2);
        SemanticQueryRequest request = capturedSemantic();
        List<Object> ids = idFilterValue(request);
        assertEquals(Set.of("E5", "E6"), Set.copyOf(ids));
        assertEquals(2, ids.size());
    }

    @Test
    void scope3_company_has_no_id_filter_and_keeps_model_business_filters() {
        scope(3);
        stubPlan(plan("company", null, filter("status", "eq", 1)));
        stubRows(result(false));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "全公司在职员工");

        assertFalse(vo.isRefused());
        assertEquals(3, vo.getScope());
        assertEquals("company", vo.getRequestedScope());
        assertEquals("company", vo.getResultScope());
        assertEquals("全公司", vo.getResultScopeLabel());
        assertTrue(vo.getAnswer().startsWith("本次查询范围：全公司；你的数据权限：全公司；共查到 0 名员工"));
        verify(dataScopeService, never()).visibleEmployeeIds(anyString(), anyInt());
        SemanticQueryRequest request = capturedSemantic();
        assertEquals(1, request.getFilters().size());
        assertEquals("status", request.getFilters().get(0).getField());
        assertEquals(1, request.getFilters().get(0).getValue());
    }

    @Test
    void scope1_unspecified_defaults_to_self() {
        stubPlan(plan("unspecified", null));
        stubRows(result(false));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "查一下员工");

        assertEquals("unspecified", vo.getRequestedScope());
        assertFalse(vo.isRefused());
        assertEquals("self", vo.getResultScope());
        assertEquals("本人", vo.getResultScopeLabel());
        assertIdFilterContains(capturedSemantic(), EMPLOYEE);
        verifyNoInteractions(dataScopeService);
    }

    @Test
    void scope2_unspecified_defaults_to_department() {
        scope(2);
        stubPlan(plan("unspecified", null));
        when(dataScopeService.visibleEmployeeIds(EMPLOYEE, 2)).thenReturn(Set.of("E1", "E2"));
        stubRows(result(false));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "查一下员工");

        assertEquals("unspecified", vo.getRequestedScope());
        assertFalse(vo.isRefused());
        assertEquals("department", vo.getResultScope());
        assertEquals("本部门及子部门", vo.getResultScopeLabel());
        verify(dataScopeService).visibleEmployeeIds(EMPLOYEE, 2);
        assertIdFilterContains(capturedSemantic(), "E1", "E2");
    }

    @Test
    void scope3_unspecified_defaults_to_company() {
        scope(3);
        stubPlan(plan("unspecified", null));
        stubRows(result(false));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "查一下员工");

        assertEquals("unspecified", vo.getRequestedScope());
        assertFalse(vo.isRefused());
        assertEquals("company", vo.getResultScope());
        assertEquals("全公司", vo.getResultScopeLabel());
        assertEquals(0, capturedSemantic().getFilters().size());
        verifyNoInteractions(dataScopeService);
    }

    @Test
    void model_supplied_id_and_department_id_filters_are_dropped() {
        stubPlan(plan("self", null,
                filter("id", "in", List.of("E999")),
                filter("department_id", "eq", "d9"),
                filter("real_name", "contains", "张"),
                filter("status", "eq", 1)));
        stubRows(result(false));

        service.query(EMPLOYEE, "我的信息");

        SemanticQueryRequest request = capturedSemantic();
        assertEquals(List.of("id", "real_name", "status"), fields(request));
        for (SemanticQueryRequest.Filter filter : request.getFilters()) {
            if ("id".equals(filter.getField())) {
                assertEquals(List.of(EMPLOYEE), filter.getValue());
            }
        }
        assertFalse(request.getFilters().stream().anyMatch(f -> "department_id".equals(f.getField())));
        assertTrue(request.getFilters().stream().anyMatch(f -> "real_name".equals(f.getField())));
    }

    @Test
    void cross_department_name_refused_without_query() {
        scope(3);
        when(employeeFeignClient.getById(EMPLOYEE)).thenReturn(Result.success(employee("行政部")));
        stubPlan(plan("department", "研发部"));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "研发部有哪些员工");

        assertTrue(vo.isRefused());
        assertEquals(0, vo.getRowCount());
        assertNull(vo.getResultScope());
        assertNull(vo.getResultScopeLabel());
        assertTrue(vo.getAnswer().contains("暂不支持"));
        assertTrue(vo.getAnswer().contains("你当前的数据范围是“全公司”"));
        verifyNoInteractions(semanticQueryService);
        verifyNoInteractions(dataScopeService);
    }

    @Test
    void matching_department_name_is_allowed() {
        scope(3);
        when(employeeFeignClient.getById(EMPLOYEE)).thenReturn(Result.success(employee("研发部")));
        stubPlan(plan("department", "研发部"));
        when(dataScopeService.visibleEmployeeIds(EMPLOYEE, 2)).thenReturn(Set.of("E1", "E2"));
        stubRows(result(false));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "研发部有哪些员工");

        assertFalse(vo.isRefused());
        verify(dataScopeService).visibleEmployeeIds(EMPLOYEE, 2);
        assertIdFilterContains(capturedSemantic(), "E1", "E2");
    }

    @Test
    void degraded_plan_does_not_query() {
        AiActQueryPlanResponse plan = plan("company", null);
        plan.setDegraded(true);
        plan.setReason("模型超时");
        plan.setQuery(null);
        stubPlan(plan);

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "全公司有多少员工");

        assertFalse(vo.isRefused());
        assertEquals(0, vo.getRowCount());
        assertEquals("unspecified", vo.getRequestedScope());
        assertNull(vo.getResultScope());
        assertNull(vo.getResultScopeLabel());
        assertTrue(vo.getAnswer().contains("你当前的数据范围是“本人”"));
        assertTrue(vo.getAnswer().contains("暂时无法理解要查的员工范围/条件，请说明本人、本部门还是全公司"));
        verifyNoInteractions(semanticQueryService);
    }

    @Test
    void query_plan_client_exception_does_not_query() {
        when(aiActClient.queryPlan(any())).thenThrow(new RuntimeException("ai-service timeout"));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "全公司有多少员工");

        assertFalse(vo.isRefused());
        assertEquals(0, vo.getRowCount());
        assertTrue(vo.getAnswer().contains("暂时无法理解"));
        verifyNoInteractions(semanticQueryService);
    }

    @Test
    void non_employee_entity_does_not_query() {
        AiActQueryPlanResponse plan = plan("company", null);
        plan.getQuery().setEntity("department");
        stubPlan(plan);

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "全公司有多少员工");

        assertEquals(0, vo.getRowCount());
        assertTrue(vo.getAnswer().contains("暂时无法理解"));
        verifyNoInteractions(semanticQueryService);
    }

    @Test
    void invalid_requested_scope_does_not_query() {
        stubPlan(plan("world", null));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "随便查查");

        assertEquals(0, vo.getRowCount());
        assertTrue(vo.getAnswer().contains("暂时无法理解"));
        verifyNoInteractions(semanticQueryService);
    }

    @Test
    void empty_department_ids_returns_zero_without_query() {
        scope(2);
        stubPlan(plan("department", null));
        when(dataScopeService.visibleEmployeeIds(EMPLOYEE, 2)).thenReturn(Set.of());

        AssistantDataQueryVO vo = service.query(EMPLOYEE, QUESTION);

        assertFalse(vo.isRefused());
        assertEquals(0, vo.getRowCount());
        assertEquals("department", vo.getResultScope());
        assertEquals("本部门及子部门", vo.getResultScopeLabel());
        assertTrue(vo.getAnswer().contains("共查到 0 名员工"));
        assertTrue(vo.getAnswer().startsWith(
                "本次查询范围：本部门及子部门；你的数据权限：本部门及子部门；共查到 0 名员工"));
        assertTrue(vo.getAnswer().contains("在当前范围内没有查到员工"));
        verifyNoInteractions(semanticQueryService);
    }

    @Test
    void zero_rows_says_no_result_in_scope() {
        stubPlan(plan("self", null));
        stubRows(result(false));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "我自己的员工信息");

        assertFalse(vo.isRefused());
        assertEquals(0, vo.getRowCount());
        assertEquals("self", vo.getResultScope());
        assertEquals("本人", vo.getResultScopeLabel());
        assertTrue(vo.getAnswer().contains("共查到 0 名员工"));
        assertTrue(vo.getAnswer().startsWith("本次查询范围：本人；你的数据权限：本人；共查到 0 名员工"));
        assertTrue(vo.getAnswer().contains("在当前范围内没有查到员工"));
    }

    @Test
    void truncated_result_lists_only_top_ten_and_mentions_200_limit() {
        stubPlan(plan("self", null));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int i = 1; i <= 12; i++) {
            rows.add(row("员工" + i, String.format("EMP90%02d", i)));
        }
        stubRows(result(true, rows.toArray(new Map[0])));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "我自己的员工信息");

        assertEquals(12, vo.getRowCount());
        assertTrue(vo.isTruncated());
        assertTrue(vo.getAnswer().contains("共查到 12 名员工"));
        assertTrue(vo.getAnswer().contains("员工1（EMP9001）"));
        assertTrue(vo.getAnswer().contains("员工10（EMP9010）"));
        assertFalse(vo.getAnswer().contains("员工11（EMP9011）"));
        assertTrue(vo.getAnswer().contains("仅列出前 10 名"));
        assertTrue(vo.getAnswer().contains("超过 200 条，已截断"));
    }

    @Test
    void semantic_rejection_returns_safe_answer_without_rows() {
        stubPlan(plan("self", null, filter("status", "in", List.of())));
        when(semanticQueryService.query(any())).thenThrow(new SemanticRequestException("in 的 value 必须是非空数组"));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "我自己的员工信息");

        assertFalse(vo.isRefused());
        assertEquals(0, vo.getRowCount());
        assertNull(vo.getResultScope());
        assertNull(vo.getResultScopeLabel());
        assertTrue(vo.getAnswer().startsWith("你当前的数据范围是“本人”，"));
        assertTrue(vo.getAnswer().contains("暂时无法执行这个员工查询条件"));
    }

    @Test
    void leave_request_self_uses_employee_id_and_formats_rows_and_sum() {
        stubPlan(planFor("leave_request", "self", null,
                filter("start_date", "gte", "2026-12-01"),
                filter("start_date", "lte", "2026-12-31")));
        stubRows(result(false,
                leaveRow("张三", "2026-12-10", "2026-12-11", "年假", "2.0", "已通过"),
                leaveRow("张三", "2026-12-20", "2026-12-20", "病假", "1.5", "审批中")));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "我这个月有哪些请假记录");

        assertFalse(vo.isRefused());
        assertEquals("leave_request", vo.getEntity());
        assertEquals("请假记录", vo.getEntityLabel());
        assertEquals("self", vo.getResultScope());
        assertEquals("本人", vo.getResultScopeLabel());
        assertEquals(2, vo.getRowCount());
        assertEquals("本次查询范围：本人；你的数据权限：本人；共查到 2 条请假记录，合计 3.5 天："
                + "张三 2026-12-10~2026-12-11 年假 2 天（已通过）；"
                + "张三 2026-12-20~2026-12-20 病假 1.5 天（审批中）。", vo.getAnswer());
        SemanticQueryRequest request = capturedSemantic();
        assertEquals("leave_request", request.getEntity());
        assertEquals(List.of(), request.getTraverse());
        assertEquals(List.of("employee_id", "start_date", "start_date"), fields(request));
        assertEquals("employee_id", request.getFilters().get(0).getField());
        assertEquals(List.of(EMPLOYEE), request.getFilters().get(0).getValue());
        assertEquals("gte", request.getFilters().get(1).getOp());
        assertEquals("2026-12-01", request.getFilters().get(1).getValue());
        assertEquals("lte", request.getFilters().get(2).getOp());
        assertEquals("2026-12-31", request.getFilters().get(2).getValue());
        verifyNoInteractions(dataScopeService);
    }

    @Test
    void attendance_department_scope3_uses_employee_id_filter_and_formats_answer() {
        scope(3);
        stubPlan(planFor("attendance_record", "department", null));
        when(dataScopeService.visibleEmployeeIds(EMPLOYEE, 2)).thenReturn(Set.of("E5", "E6"));
        stubRows(result(false, attendanceRow("王五", "2026-12-01", "上午签到", "正常打卡")));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "我们部门本月有哪些考勤记录");

        assertFalse(vo.isRefused());
        assertEquals("attendance_record", vo.getEntity());
        assertEquals("考勤记录", vo.getEntityLabel());
        assertEquals("department", vo.getRequestedScope());
        assertEquals("department", vo.getResultScope());
        assertEquals("本部门及子部门", vo.getResultScopeLabel());
        assertEquals(3, vo.getScope());
        assertEquals("全公司", vo.getScopeLabel());
        assertEquals(1, vo.getRowCount());
        assertEquals("本次查询范围：本部门及子部门；你的数据权限：全公司；"
                + "共查到 1 条考勤记录：2026-12-01 上午签到 正常打卡（王五）。", vo.getAnswer());
        SemanticQueryRequest request = capturedSemantic();
        assertEquals("attendance_record", request.getEntity());
        assertEquals(List.of("employee_id"), fields(request));
        assertEquals(Set.of("E5", "E6"), Set.copyOf(filterValues(request, "employee_id")));
        verify(dataScopeService).visibleEmployeeIds(EMPLOYEE, 2);
    }

    @Test
    void leave_balance_company_scope3_formats_answer_without_scope_filter() {
        scope(3);
        stubPlan(planFor("leave_balance", "company", null,
                filter("year", "eq", 2026), filter("remaining_days", "gt", 0)));
        stubRows(result(false, balanceRow("孙丽华", 2026, "年假", "10.0", "3.0", "7.0")));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "全公司假期额度");

        assertFalse(vo.isRefused());
        assertEquals("leave_balance", vo.getEntity());
        assertEquals("假期额度", vo.getEntityLabel());
        assertEquals("company", vo.getResultScope());
        assertEquals("全公司", vo.getResultScopeLabel());
        assertEquals(1, vo.getRowCount());
        assertEquals("本次查询范围：全公司；你的数据权限：全公司；共查到 1 条假期额度："
                + "孙丽华 2026 年 年假：总额 10 天、已用 3 天、剩余 7 天。", vo.getAnswer());
        SemanticQueryRequest request = capturedSemantic();
        assertEquals("leave_balance", request.getEntity());
        assertEquals(List.of("year", "remaining_days"), fields(request));
        assertEquals(2026, request.getFilters().get(0).getValue());
        assertEquals(0, request.getFilters().get(1).getValue());
        verifyNoInteractions(dataScopeService);
    }

    @Test
    void attendance_filter_whitelist_accepts_only_attendance_fields_and_drops_identities() {
        scope(3);
        stubPlan(planFor("attendance_record", "company", null,
                filter("real_name", "contains", "王"),
                filter("employee_no", "eq", "EMP9006"),
                filter("check_in_date", "gte", "2026-12-01"),
                filter("check_in_time", "gte", "2026-12-01 00:00:00"),
                filter("check_in_type", "eq", "normal"),
                filter("time_label", "contains", "上午"),
                filter("id", "eq", "att1"),
                filter("department_id", "eq", "d4"),
                filter("employee_id", "eq", "demo-e-9006"),
                filter("status", "eq", 1)));
        stubRows(result(false));

        service.query(EMPLOYEE, "考勤");

        SemanticQueryRequest request = capturedSemantic();
        assertEquals(List.of("real_name", "employee_no", "check_in_date", "check_in_time",
                "check_in_type", "time_label"), fields(request));
    }

    @Test
    void leave_request_filter_whitelist_accepts_only_leave_fields_and_drops_identities() {
        scope(3);
        stubPlan(planFor("leave_request", "company", null,
                filter("real_name", "contains", "黄"),
                filter("employee_no", "eq", "EMP9012"),
                filter("leave_type", "eq", "annual"),
                filter("status", "eq", "approved"),
                filter("start_date", "gte", "2026-12-01"),
                filter("end_date", "lte", "2026-12-31"),
                filter("duration_days", "gte", 1),
                filter("id", "eq", "leave1"),
                filter("department_id", "eq", "d4"),
                filter("employee_id", "eq", "demo-e-9012"),
                filter("position", "eq", "职员")));
        stubRows(result(false));

        service.query(EMPLOYEE, "请假记录");

        SemanticQueryRequest request = capturedSemantic();
        assertEquals(List.of("real_name", "employee_no", "leave_type", "status", "start_date",
                "end_date", "duration_days"), fields(request));
    }

    @Test
    void leave_balance_filter_whitelist_accepts_only_balance_fields_and_drops_identities() {
        scope(3);
        stubPlan(planFor("leave_balance", "company", null,
                filter("real_name", "contains", "孙"),
                filter("employee_no", "eq", "EMP0005"),
                filter("leave_type", "eq", "annual"),
                filter("year", "eq", 2026),
                filter("total_days", "gte", 1),
                filter("used_days", "gte", 0),
                filter("remaining_days", "gt", 0),
                filter("id", "eq", "lb1"),
                filter("department_id", "eq", "d4"),
                filter("employee_id", "eq", "e5"),
                filter("status", "eq", "approved")));
        stubRows(result(false));

        service.query(EMPLOYEE, "假期额度");

        SemanticQueryRequest request = capturedSemantic();
        assertEquals(List.of("real_name", "employee_no", "leave_type", "year",
                "total_days", "used_days", "remaining_days"), fields(request));
    }

    @Test
    void new_entities_zero_rows_use_entity_specific_copy() {
        stubPlan(planFor("attendance_record", "self", null));
        stubRows(result(false));
        AssistantDataQueryVO attendance = service.query(EMPLOYEE, "我的考勤记录");
        assertEquals("self", attendance.getResultScope());
        assertEquals("本次查询范围：本人；你的数据权限：本人；共查到 0 条考勤记录，在当前范围内没有查到考勤记录。",
                attendance.getAnswer());

        stubPlan(planFor("leave_request", "self", null));
        AssistantDataQueryVO leave = service.query(EMPLOYEE, "我的请假记录");
        assertEquals("本人", leave.getResultScopeLabel());
        assertEquals("本次查询范围：本人；你的数据权限：本人；共查到 0 条请假记录，合计 0 天，"
                + "在当前范围内没有查到请假记录。", leave.getAnswer());

        stubPlan(planFor("leave_balance", "self", null));
        AssistantDataQueryVO balance = service.query(EMPLOYEE, "我的假期额度");
        assertEquals("self", balance.getResultScope());
        assertEquals("本次查询范围：本人；你的数据权限：本人；共查到 0 条假期额度，在当前范围内没有查到假期额度。",
                balance.getAnswer());
    }

    @Test
    void leave_request_lists_only_first_ten_but_sums_all_returned_rows_and_truncates() {
        stubPlan(planFor("leave_request", "self", null));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int i = 1; i <= 12; i++) {
            rows.add(leaveRow("员工" + i, "2026-12-01", "2026-12-01", "年假",
                    String.valueOf(i), "已通过"));
        }
        stubRows(result(true, rows.toArray(new Map[0])));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "我的请假记录");

        assertEquals(12, vo.getRowCount());
        assertTrue(vo.isTruncated());
        assertTrue(vo.getAnswer().contains("共查到 12 条请假记录，合计 78 天"));
        assertTrue(vo.getAnswer().contains("员工10"));
        assertFalse(vo.getAnswer().contains("员工11"));
        assertTrue(vo.getAnswer().contains("仅列出前 10 条"));
        assertTrue(vo.getAnswer().endsWith("结果超过 200 条，已截断。"));
    }

    @Test
    void attendance_lists_only_first_ten_entries() {
        stubPlan(planFor("attendance_record", "self", null));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int i = 1; i <= 11; i++) {
            rows.add(attendanceRow("员工" + i, "2026-12-01", "上午签到", "正常打卡"));
        }
        stubRows(result(true, rows.toArray(new Map[0])));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "我的考勤记录");

        assertEquals(11, vo.getRowCount());
        assertTrue(vo.isTruncated());
        assertTrue(vo.getAnswer().contains("员工10"));
        assertFalse(vo.getAnswer().contains("员工11"));
        assertTrue(vo.getAnswer().contains("仅列出前 10 条"));
        assertTrue(vo.getAnswer().endsWith("结果超过 200 条，已截断。"));
    }

    @Test
    void leave_balance_lists_only_first_ten_entries() {
        stubPlan(planFor("leave_balance", "self", null));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int i = 1; i <= 11; i++) {
            rows.add(balanceRow("员工" + i, 2026, "年假", "10.0", "3.0", "7.0"));
        }
        stubRows(result(true, rows.toArray(new Map[0])));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "我的假期额度");

        assertEquals(11, vo.getRowCount());
        assertTrue(vo.isTruncated());
        assertTrue(vo.getAnswer().contains("员工10"));
        assertFalse(vo.getAnswer().contains("员工11"));
        assertTrue(vo.getAnswer().contains("仅列出前 10 条"));
        assertTrue(vo.getAnswer().endsWith("结果超过 200 条，已截断。"));
    }

    @Test
    void unknown_entity_or_stat_request_does_not_query() {
        stubPlan(planFor("attendance_daily_stats", "company", null));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "本月出勤率是多少");

        assertFalse(vo.isRefused());
        assertEquals(0, vo.getRowCount());
        assertNull(vo.getEntity());
        assertNull(vo.getEntityLabel());
        assertNull(vo.getResultScope());
        assertTrue(vo.getAnswer().contains("暂时无法理解要查的员工范围/条件"));
        verifyNoInteractions(semanticQueryService, dataScopeService);
    }

    @Test
    void new_entity_semantic_rejection_keeps_entity_but_no_result_scope() {
        stubPlan(planFor("leave_request", "self", null));
        when(semanticQueryService.query(any())).thenThrow(new SemanticRequestException("bad leave filter"));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "我的请假记录");

        assertFalse(vo.isRefused());
        assertEquals("leave_request", vo.getEntity());
        assertEquals("请假记录", vo.getEntityLabel());
        assertEquals(0, vo.getRowCount());
        assertNull(vo.getResultScope());
        assertTrue(vo.getAnswer().startsWith("你当前的数据范围是“本人”，"));
        assertTrue(vo.getAnswer().contains("暂时无法执行这个员工查询条件"));
    }

    @Test
    void scope1_leave_request_department_is_refused_without_query() {
        stubPlan(planFor("leave_request", "department", null));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "我们部门本月有哪些请假记录");

        assertTrue(vo.isRefused());
        assertEquals("leave_request", vo.getEntity());
        assertEquals("请假记录", vo.getEntityLabel());
        assertEquals(0, vo.getRowCount());
        assertNull(vo.getResultScope());
        assertNull(vo.getResultScopeLabel());
        assertEquals("你当前的数据范围是“本人”，无法查询本部门及子部门数据。", vo.getAnswer());
        verifyNoInteractions(semanticQueryService, dataScopeService);
    }

    @Test
    void attendance_rate_department_uses_visible_ids_and_returns_stats_fields() {
        scope(3);
        stubPlan(metricPlan("attendance_rate", "department", null, "2026-12-01", "2026-12-22"));
        when(dataScopeService.visibleEmployeeIds(EMPLOYEE, 2)).thenReturn(Set.of("E5", "E6"));
        AssistantAttendanceStatsService.StatsResult stats =
                new AssistantAttendanceStatsService.StatsResult("attendance_rate", "2026-12-01", "2026-12-22",
                        16, 32, 24, 8, 75, 0);
        when(attendanceStatsService.calculate(eq("attendance_rate"), eq("2026-12-01"),
                eq("2026-12-22"), eq(Set.of("E5", "E6")))).thenReturn(Optional.of(stats));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "我们部门本月出勤率");

        assertFalse(vo.isRefused());
        assertEquals("attendance_stats", vo.getEntity());
        assertEquals("考勤统计", vo.getEntityLabel());
        assertEquals("attendance_rate", vo.getMetric());
        assertEquals("2026-12-01", vo.getDateFrom());
        assertEquals("2026-12-22", vo.getDateTo());
        assertEquals(0, vo.getRowCount());
        assertFalse(vo.isTruncated());
        assertEquals("department", vo.getResultScope());
        assertEquals("本部门及子部门", vo.getResultScopeLabel());
        assertEquals(3, vo.getScope());
        assertEquals("全公司", vo.getScopeLabel());
        assertEquals("本次查询范围：本部门及子部门；你的数据权限：全公司；"
                + "2026-12-01 至 2026-12-22（16 个工作日）出勤率为 75%："
                + "应出勤 32 人次，达标 24 人次，请假 8 人次。", vo.getAnswer());
        verify(attendanceStatsService).calculate(eq("attendance_rate"), eq("2026-12-01"),
                eq("2026-12-22"), eq(Set.of("E5", "E6")));
        verify(dataScopeService).visibleEmployeeIds(EMPLOYEE, 2);
        verifyNoInteractions(semanticQueryService);
    }

    @Test
    void attendance_rate_company_uses_all_active_visible_employee_list() {
        scope(3);
        stubPlan(metricPlan("attendance_rate", "company", null, "2026-12-01", "2026-12-22"));
        when(dataScopeService.visibleEmployeeList(EMPLOYEE, 3)).thenReturn(List.of("C1", "C2"));
        AssistantAttendanceStatsService.StatsResult stats =
                new AssistantAttendanceStatsService.StatsResult("attendance_rate", "2026-12-01", "2026-12-22",
                        1, 2, 2, 0, 100, 0);
        when(attendanceStatsService.calculate(eq("attendance_rate"), eq("2026-12-01"),
                eq("2026-12-22"), eq(Set.of("C1", "C2")))).thenReturn(Optional.of(stats));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "全公司本月出勤率");

        assertFalse(vo.isRefused());
        assertEquals("attendance_stats", vo.getEntity());
        assertEquals("company", vo.getResultScope());
        assertEquals("全公司", vo.getResultScopeLabel());
        assertEquals("2026-12-01", vo.getDateFrom());
        assertEquals("2026-12-22", vo.getDateTo());
        assertEquals("本次查询范围：全公司；你的数据权限：全公司；"
                + "2026-12-01 至 2026-12-22（1 个工作日）出勤率为 100%："
                + "应出勤 2 人次，达标 2 人次，请假 0 人次。", vo.getAnswer());
        verify(dataScopeService).visibleEmployeeList(EMPLOYEE, 3);
        verify(dataScopeService, never()).visibleEmployeeIds(anyString(), anyInt());
        verifyNoInteractions(semanticQueryService);
    }

    @Test
    void late_count_company_passes_null_scope_filter_and_formats_count() {
        scope(3);
        stubPlan(metricPlan("late_count", "company", null, "2026-12-01", "2026-12-31"));
        AssistantAttendanceStatsService.StatsResult stats =
                new AssistantAttendanceStatsService.StatsResult("late_count", "2026-12-01", "2026-12-31",
                        0, 0, 0, 0, 0, 3);
        when(attendanceStatsService.calculate(eq("late_count"), eq("2026-12-01"),
                eq("2026-12-31"), isNull())).thenReturn(Optional.of(stats));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "全公司本月迟到次数");

        assertFalse(vo.isRefused());
        assertEquals("attendance_stats", vo.getEntity());
        assertEquals("考勤统计", vo.getEntityLabel());
        assertEquals("late_count", vo.getMetric());
        assertEquals("2026-12-01", vo.getDateFrom());
        assertEquals("2026-12-31", vo.getDateTo());
        assertEquals(0, vo.getRowCount());
        assertFalse(vo.isTruncated());
        assertEquals("company", vo.getResultScope());
        assertEquals("全公司", vo.getResultScopeLabel());
        assertEquals("本次查询范围：全公司；你的数据权限：全公司；"
                + "2026-12-01 至 2026-12-31 共迟到 3 次。", vo.getAnswer());
        verifyNoInteractions(dataScopeService, semanticQueryService);
    }

    @Test
    void late_count_self_uses_current_employee_and_scope1_company_is_refused() {
        scope(1);
        stubPlan(metricPlan("late_count", "self", null, "2026-12-01", "2026-12-31"));
        AssistantAttendanceStatsService.StatsResult stats =
                new AssistantAttendanceStatsService.StatsResult("late_count", "2026-12-01", "2026-12-31",
                        0, 0, 0, 0, 0, 2);
        when(attendanceStatsService.calculate(eq("late_count"), eq("2026-12-01"),
                eq("2026-12-31"), eq(Set.of(EMPLOYEE)))).thenReturn(Optional.of(stats));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "我这个月迟到几次");

        assertFalse(vo.isRefused());
        assertEquals("late_count", vo.getMetric());
        assertEquals("self", vo.getResultScope());
        assertEquals("本人", vo.getResultScopeLabel());
        assertEquals("本次查询范围：本人；你的数据权限：本人；"
                + "2026-12-01 至 2026-12-31 共迟到 2 次。", vo.getAnswer());
        verifyNoInteractions(dataScopeService, semanticQueryService);

        stubPlan(metricPlan("late_count", "company", null, "2026-12-01", "2026-12-31"));
        AssistantDataQueryVO refused = service.query(EMPLOYEE, "全公司本月迟到次数");
        assertTrue(refused.isRefused());
        assertEquals("attendance_stats", refused.getEntity());
        assertEquals("late_count", refused.getMetric());
        assertEquals(0, refused.getRowCount());
        assertNull(refused.getResultScope());
        assertEquals("你当前的数据范围是“本人”，无法查询全公司数据。", refused.getAnswer());
        verify(attendanceStatsService).calculate(eq("late_count"), eq("2026-12-01"),
                eq("2026-12-31"), eq(Set.of(EMPLOYEE)));
    }

    @Test
    void scope2_department_late_count_uses_department_tree_ids() {
        scope(2);
        stubPlan(metricPlan("late_count", "department", null, "2026-12-01", "2026-12-31"));
        when(dataScopeService.visibleEmployeeIds(EMPLOYEE, 2)).thenReturn(Set.of("E1", "E2"));
        AssistantAttendanceStatsService.StatsResult stats =
                new AssistantAttendanceStatsService.StatsResult("late_count", "2026-12-01", "2026-12-31",
                        0, 0, 0, 0, 0, 1);
        when(attendanceStatsService.calculate(eq("late_count"), eq("2026-12-01"),
                eq("2026-12-31"), eq(Set.of("E1", "E2")))).thenReturn(Optional.of(stats));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "我们部门本月迟到次数");

        assertFalse(vo.isRefused());
        assertEquals("department", vo.getResultScope());
        assertEquals("本部门及子部门", vo.getResultScopeLabel());
        assertEquals("本部门及子部门", vo.getScopeLabel());
        assertEquals("本次查询范围：本部门及子部门；你的数据权限：本部门及子部门；"
                + "2026-12-01 至 2026-12-31 共迟到 1 次。", vo.getAnswer());
        verify(dataScopeService).visibleEmployeeIds(EMPLOYEE, 2);
        verifyNoInteractions(semanticQueryService);
    }

    @Test
    void target_department_outside_current_department_refuses_stats_without_calculation() {
        scope(3);
        when(employeeFeignClient.getById(EMPLOYEE)).thenReturn(Result.success(employee("行政部")));
        stubPlan(metricPlan("attendance_rate", "department", "研发部", "2026-12-01", "2026-12-22"));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "研发部本月出勤率");

        assertTrue(vo.isRefused());
        assertEquals("attendance_stats", vo.getEntity());
        assertEquals("attendance_rate", vo.getMetric());
        assertEquals(0, vo.getRowCount());
        assertNull(vo.getResultScope());
        assertEquals("你当前的数据范围是“全公司”，暂不支持按部门名称查询其他部门的数据。", vo.getAnswer());
        verifyNoInteractions(attendanceStatsService, semanticQueryService, dataScopeService);
    }

    @Test
    void unknown_metric_returns_guidance_without_stats_call() {
        scope(1);
        stubPlan(metricPlan("overtime_rank", "self", null, "2026-12-01", "2026-12-31"));

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "我这个月加班排名");

        assertFalse(vo.isRefused());
        assertEquals(0, vo.getRowCount());
        assertNull(vo.getMetric());
        assertNull(vo.getEntity());
        assertNull(vo.getDateFrom());
        assertNull(vo.getDateTo());
        assertNull(vo.getResultScope());
        assertTrue(vo.getAnswer().contains("暂时无法理解要查的员工范围/条件"));
        verifyNoInteractions(attendanceStatsService, semanticQueryService, dataScopeService);
    }

    @Test
    void empty_stats_outcome_clears_stats_metadata_and_uses_guidance() {
        scope(1);
        stubPlan(metricPlan("attendance_rate", "self", null, "2026-12-02", "2026-12-01"));
        when(attendanceStatsService.calculate(eq("attendance_rate"), eq("2026-12-02"),
                eq("2026-12-01"), eq(Set.of(EMPLOYEE)))).thenReturn(Optional.empty());

        AssistantDataQueryVO vo = service.query(EMPLOYEE, "我这个月出勤率");

        assertFalse(vo.isRefused());
        assertEquals(0, vo.getRowCount());
        assertNull(vo.getMetric());
        assertNull(vo.getEntity());
        assertNull(vo.getEntityLabel());
        assertNull(vo.getDateFrom());
        assertNull(vo.getDateTo());
        assertNull(vo.getResultScope());
        assertTrue(vo.getAnswer().contains("暂时无法理解要查的员工范围/条件"));
        verify(attendanceStatsService).calculate(eq("attendance_rate"), eq("2026-12-02"),
                eq("2026-12-01"), eq(Set.of(EMPLOYEE)));
        verifyNoInteractions(semanticQueryService, dataScopeService);
    }

    // ---------------------------------------------------------------- helpers

    private void scope(int scope) {
        UserContext.set("u1", EMPLOYEE, List.of("kb:ask"), scope);
    }

    private void stubPlan(AiActQueryPlanResponse plan) {
        when(aiActClient.queryPlan(any())).thenReturn(Result.success(plan));
    }

    private static AiActQueryPlanResponse plan(String requestedScope, String targetDepartmentName,
                                              AiActQueryPlanResponse.Filter... filters) {
        return planFor("employee", requestedScope, targetDepartmentName, filters);
    }

    private static AiActQueryPlanResponse planFor(String entity, String requestedScope,
                                                  String targetDepartmentName,
                                                  AiActQueryPlanResponse.Filter... filters) {
        AiActQueryPlanResponse.Query query = new AiActQueryPlanResponse.Query();
        query.setEntity(entity);
        query.setFilters(new ArrayList<>(Arrays.asList(filters)));
        query.setTraverse(List.of());
        AiActQueryPlanResponse plan = new AiActQueryPlanResponse();
        plan.setRequestedScope(requestedScope);
        plan.setTargetDepartmentName(targetDepartmentName);
        plan.setQuery(query);
        return plan;
    }

    private static AiActQueryPlanResponse metricPlan(String metric, String requestedScope,
                                                     String targetDepartmentName,
                                                     String dateFrom, String dateTo) {
        AiActQueryPlanResponse plan = new AiActQueryPlanResponse();
        plan.setRequestedScope(requestedScope);
        plan.setTargetDepartmentName(targetDepartmentName);
        plan.setMetric(metric);
        plan.setDateFrom(dateFrom);
        plan.setDateTo(dateTo);
        return plan;
    }

    private static AiActQueryPlanResponse.Filter filter(String field, String op, Object value) {
        AiActQueryPlanResponse.Filter filter = new AiActQueryPlanResponse.Filter();
        filter.setField(field);
        filter.setOp(op);
        filter.setValue(value);
        return filter;
    }

    private static EmployeeInternalDTO employee(String departmentName) {
        EmployeeInternalDTO employee = new EmployeeInternalDTO();
        employee.setId(EMPLOYEE);
        employee.setDepartmentName(departmentName);
        return employee;
    }

    @SafeVarargs
    private static SemanticQueryResultVO result(boolean truncated, Map<String, Object>... rows) {
        SemanticQueryResultVO result = new SemanticQueryResultVO();
        result.setData(List.of(rows));
        result.setTruncated(truncated);
        return result;
    }

    private void stubRows(SemanticQueryResultVO result) {
        when(semanticQueryService.query(any())).thenReturn(result);
    }

    private static Map<String, Object> row(String name, String employeeNo) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("employee.real_name", name);
        row.put("employee.employee_no", employeeNo);
        return row;
    }

    private static Map<String, Object> attendanceRow(String name, String date, String timeLabel,
                                                     String typeLabel) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("attendance_record.real_name", name);
        row.put("attendance_record.check_in_date", date);
        row.put("attendance_record.time_label", timeLabel);
        row.put("attendance_record.check_in_type_label", typeLabel);
        return row;
    }

    private static Map<String, Object> leaveRow(String name, String startDate, String endDate,
                                                String typeLabel, String days, String statusLabel) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("leave_request.real_name", name);
        row.put("leave_request.start_date", startDate);
        row.put("leave_request.end_date", endDate);
        row.put("leave_request.leave_type_label", typeLabel);
        row.put("leave_request.duration_days", new BigDecimal(days));
        row.put("leave_request.status_label", statusLabel);
        return row;
    }

    private static Map<String, Object> balanceRow(String name, int year, String typeLabel,
                                                  String total, String used, String remaining) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("leave_balance.real_name", name);
        row.put("leave_balance.year", year);
        row.put("leave_balance.leave_type_label", typeLabel);
        row.put("leave_balance.total_days", new BigDecimal(total));
        row.put("leave_balance.used_days", new BigDecimal(used));
        row.put("leave_balance.remaining_days", new BigDecimal(remaining));
        return row;
    }

    private SemanticQueryRequest capturedSemantic() {
        ArgumentCaptor<SemanticQueryRequest> captor = ArgumentCaptor.forClass(SemanticQueryRequest.class);
        verify(semanticQueryService).query(captor.capture());
        assertNotNull(captor.getValue());
        return captor.getValue();
    }

    private static List<String> fields(SemanticQueryRequest request) {
        return request.getFilters().stream().map(SemanticQueryRequest.Filter::getField).toList();
    }

    private static List<Object> filterValues(SemanticQueryRequest request, String field) {
        SemanticQueryRequest.Filter filter = request.getFilters().stream()
                .filter(f -> field.equals(f.getField()))
                .findFirst().orElseThrow();
        assertTrue(filter.getValue() instanceof List<?>);
        return new ArrayList<>((List<?>) filter.getValue());
    }

    private static void assertIdFilterContains(SemanticQueryRequest request, String... expectedIds) {
        List<Object> ids = idFilterValue(request);
        assertEquals(Set.of(expectedIds), Set.copyOf(ids));
    }

    private static List<Object> idFilterValue(SemanticQueryRequest request) {
        SemanticQueryRequest.Filter idFilter = request.getFilters().stream()
                .filter(f -> "id".equals(f.getField()))
                .findFirst().orElseThrow();
        assertEquals("in", idFilter.getOp());
        assertTrue(idFilter.getValue() instanceof List<?>);
        List<Object> ids = new ArrayList<>();
        for (Object id : (List<?>) idFilter.getValue()) {
            ids.add(id);
        }
        return ids;
    }
}
