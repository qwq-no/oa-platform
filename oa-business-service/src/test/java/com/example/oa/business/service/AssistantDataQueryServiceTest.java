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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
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
    private AssistantDataQueryService service;

    @BeforeEach
    void setUp() {
        aiActClient = mock(AiActClient.class);
        semanticQueryService = mock(SemanticQueryService.class);
        dataScopeService = mock(DataScopeService.class);
        employeeFeignClient = mock(EmployeeFeignClient.class);
        service = new AssistantDataQueryService(aiActClient, semanticQueryService, dataScopeService,
                employeeFeignClient);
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

    // ---------------------------------------------------------------- helpers

    private void scope(int scope) {
        UserContext.set("u1", EMPLOYEE, List.of("kb:ask"), scope);
    }

    private void stubPlan(AiActQueryPlanResponse plan) {
        when(aiActClient.queryPlan(any())).thenReturn(Result.success(plan));
    }

    private static AiActQueryPlanResponse plan(String requestedScope, String targetDepartmentName,
                                              AiActQueryPlanResponse.Filter... filters) {
        AiActQueryPlanResponse.Query query = new AiActQueryPlanResponse.Query();
        query.setEntity("employee");
        query.setFilters(new ArrayList<>(Arrays.asList(filters)));
        query.setTraverse(List.of());
        AiActQueryPlanResponse plan = new AiActQueryPlanResponse();
        plan.setRequestedScope(requestedScope);
        plan.setTargetDepartmentName(targetDepartmentName);
        plan.setQuery(query);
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

    private SemanticQueryRequest capturedSemantic() {
        ArgumentCaptor<SemanticQueryRequest> captor = ArgumentCaptor.forClass(SemanticQueryRequest.class);
        verify(semanticQueryService).query(captor.capture());
        assertNotNull(captor.getValue());
        return captor.getValue();
    }

    private static List<String> fields(SemanticQueryRequest request) {
        return request.getFilters().stream().map(SemanticQueryRequest.Filter::getField).toList();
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
