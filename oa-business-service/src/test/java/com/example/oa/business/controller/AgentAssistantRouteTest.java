package com.example.oa.business.controller;

import com.example.oa.business.feign.AiActClient;
import com.example.oa.business.pojo.dto.ActPlanRequest;
import com.example.oa.business.pojo.dto.AssistantRouteRequest;
import com.example.oa.business.pojo.vo.ActPlanVO;
import com.example.oa.business.pojo.vo.AssistantDataQueryVO;
import com.example.oa.business.service.AgentActService;
import com.example.oa.business.service.AssistantDataQueryService;
import com.example.oa.common.dto.AiActRouteResponse;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.result.Result;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * B105：AI 对话入口路由——ask / plan / clarify 三态、入参校验与降级。
 * <p>
 * 只 mock 路由模型客户端与方案服务，不测 Phase 执行链（那是既有 AgentActServiceImplTest 的范围）。
 */
class AgentAssistantRouteTest {

    private AiActClient aiActClient;
    private AgentActService agentActService;
    private AssistantDataQueryService dataQueryService;
    private AssistantController controller;

    @BeforeEach
    void setUp() {
        aiActClient = mock(AiActClient.class);
        agentActService = mock(AgentActService.class);
        dataQueryService = mock(AssistantDataQueryService.class);
        controller = new AssistantController(aiActClient, agentActService, dataQueryService);
    }

    @Test
    void ask_returnsAskWithoutCreatingPlan() {
        when(aiActClient.route(any())).thenReturn(Result.success(route("ask", false)));
        Result<Map<String, Object>> result = call("公司食堂几点开饭");
        assertEquals(1, result.getCode());
        assertEquals("ask", result.getData().get("kind"));
        verify(agentActService, never()).createPlan(any(), any());
    }

    @Test
    void act_withPlan_returnsPlanIdAndPlan() {
        when(aiActClient.route(any())).thenReturn(Result.success(route("act", false)));
        ActPlanVO plan = new ActPlanVO();
        plan.setPlanId("PLAN-1");
        when(agentActService.createPlan(eq("E1"), any(ActPlanRequest.class))).thenReturn(plan);
        Result<Map<String, Object>> result = call("帮我请 3 天年假，2027-08-02 到 2027-08-04");
        assertEquals(1, result.getCode());
        assertEquals("plan", result.getData().get("kind"));
        assertEquals("PLAN-1", result.getData().get("planId"));
        assertSame(plan, result.getData().get("plan"));
        ArgumentCaptor<ActPlanRequest> captor = ArgumentCaptor.forClass(ActPlanRequest.class);
        verify(agentActService).createPlan(eq("E1"), captor.capture());
        assertEquals("帮我请 3 天年假，2027-08-02 到 2027-08-04", captor.getValue().getGoal());
        assertNull(captor.getValue().getActionType());
    }

    @Test
    void act_withBusinessRejection_returnsClarify() {
        when(aiActClient.route(any())).thenReturn(Result.success(route("act", false)));
        when(agentActService.createPlan(eq("E1"), any(ActPlanRequest.class)))
                .thenThrow(new BusinessException("没听懂要做什么：请说明请假类型和起止日期"));
        Result<Map<String, Object>> result = call("帮我请假");
        assertEquals(1, result.getCode());
        assertEquals("clarify", result.getData().get("kind"));
        assertEquals("没听懂要做什么：请说明请假类型和起止日期", result.getData().get("text"));
    }

    @Test
    void act_withUnexpectedFailure_isNotDisguisedAsClarify() {
        when(aiActClient.route(any())).thenReturn(Result.success(route("act", false)));
        when(agentActService.createPlan(eq("E1"), any(ActPlanRequest.class)))
                .thenThrow(new IllegalStateException("db down"));
        assertThrows(IllegalStateException.class, () -> call("帮我请假"));
    }

    @Test
    void blankText_returnsCodeZero() {
        Result<Map<String, Object>> result = call("   ");
        assertEquals(0, result.getCode());
        assertEquals("请输入内容", result.getMsg());
        verifyNoInteractions(aiActClient);
        verifyNoInteractions(agentActService);
    }

    @Test
    void tooLongText_returnsCodeZero() {
        Result<Map<String, Object>> result = call("字".repeat(501));
        assertEquals(0, result.getCode());
        assertEquals("一句话不能超过 500 字", result.getMsg());
        verifyNoInteractions(aiActClient);
    }

    @Test
    void routeCallFailure_fallsBackToAsk() {
        when(aiActClient.route(any())).thenThrow(new RuntimeException("ai-service timeout"));
        Result<Map<String, Object>> result = call("帮我请假");
        assertEquals(1, result.getCode());
        assertEquals("ask", result.getData().get("kind"));
        verify(agentActService, never()).createPlan(any(), any());
    }

    @Test
    void routeDegraded_isTreatedAsAskEvenIfKindSaysAct() {
        AiActRouteResponse degraded = route("act", true);
        degraded.setReason("未配置 DeepSeek API Key");
        when(aiActClient.route(any())).thenReturn(Result.success(degraded));
        Result<Map<String, Object>> result = call("帮我请假");
        assertEquals("ask", result.getData().get("kind"));
        verify(agentActService, never()).createPlan(any(), any());
    }

    @Test
    void routeNullData_fallsBackToAsk() {
        when(aiActClient.route(any())).thenReturn(Result.success());
        Result<Map<String, Object>> result = call("帮我请假");
        assertEquals("ask", result.getData().get("kind"));
        verify(agentActService, never()).createPlan(any(), any());
    }

    @Test
    void queryKind_returnsQueryWithoutCreatingPlanOrQueryingData() {
        when(aiActClient.route(any())).thenReturn(Result.success(route("query", false)));
        Result<Map<String, Object>> result = call("我们部门有哪些在职员工");
        assertEquals(1, result.getCode());
        assertEquals("query", result.getData().get("kind"));
        verify(agentActService, never()).createPlan(any(), any());
        verifyNoInteractions(dataQueryService);
    }

    @Test
    void unknownKind_stillFallsBackToAsk() {
        when(aiActClient.route(any())).thenReturn(Result.success(route("sql", false)));
        Result<Map<String, Object>> result = call("帮我查薪资");
        assertEquals("ask", result.getData().get("kind"));
        verifyNoInteractions(dataQueryService);
    }

    @Test
    void dataQuery_delegatesTextAndEmployeeIdToService() {
        AssistantDataQueryVO vo = new AssistantDataQueryVO();
        vo.setAnswer("ok");
        when(dataQueryService.query("E1", "我自己的员工信息")).thenReturn(vo);
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getHeader("X-Employee-Id")).thenReturn("E1");
        AssistantRouteRequest body = new AssistantRouteRequest();
        body.setText("  我自己的员工信息  ");
        Result<AssistantDataQueryVO> result = controller.dataQuery(request, body);
        assertEquals(1, result.getCode());
        assertSame(vo, result.getData());
        verify(dataQueryService).query("E1", "我自己的员工信息");
    }

    @Test
    void dataQuery_blankOrTooLong_isRejectedBeforeCallingService() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        AssistantRouteRequest blank = new AssistantRouteRequest();
        blank.setText("   ");
        assertEquals(0, controller.dataQuery(request, blank).getCode());
        AssistantRouteRequest tooLong = new AssistantRouteRequest();
        tooLong.setText("字".repeat(501));
        assertEquals(0, controller.dataQuery(request, tooLong).getCode());
        verifyNoInteractions(dataQueryService);
    }

    private Result<Map<String, Object>> call(String text) {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getHeader("X-Employee-Id")).thenReturn("E1");
        AssistantRouteRequest body = new AssistantRouteRequest();
        body.setText(text);
        return controller.route(request, body);
    }

    private static AiActRouteResponse route(String kind, boolean degraded) {
        AiActRouteResponse response = new AiActRouteResponse();
        response.setKind(kind);
        response.setDegraded(degraded);
        return response;
    }
}
