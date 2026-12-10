package com.example.oa.business.service.impl;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.oa.business.agent.ActionRegistry;
import com.example.oa.business.agent.ActExecutor;
import com.example.oa.business.feign.AiActClient;
import com.example.oa.business.mapper.AiActionMapper;
import com.example.oa.business.mapper.AiPlanMapper;
import com.example.oa.business.mapper.AiPlanRevisionMapper;
import com.example.oa.business.mapper.LeaveApprovalStepMapper;
import com.example.oa.business.mapper.LeaveRequestMapper;
import com.example.oa.business.mapper.NotificationMapper;
import com.example.oa.business.mapper.NotificationUserMapper;
import com.example.oa.business.pojo.dto.ActExecuteRequest;
import com.example.oa.business.pojo.dto.ActPlanRequest;
import com.example.oa.business.pojo.entity.AiAction;
import com.example.oa.business.pojo.entity.AiPlan;
import com.example.oa.business.pojo.entity.LeaveBalance;
import com.example.oa.business.pojo.entity.LeaveRequest;
import com.example.oa.business.service.LeaveApprovalService;
import com.example.oa.business.service.LeaveBalanceService;
import com.example.oa.business.service.LeaveService;
import com.example.oa.business.service.NotificationService;
import com.example.oa.business.semantic.service.PeopleDirectory;
import com.example.oa.business.semantic.support.Json;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.exception.PermissionDeniedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * B72：方案生成/授权/执行/补偿的主干逻辑。
 * <p>
 * 重点不在 CRUD，而在四条纪律：审批判定 0 次模型调用、转人工不执行、
 * 「通过」必须手输确认、执行失败停在该步。
 */
class AgentActServiceImplTest {

    private static final DateTimeFormatter DB_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private AiPlanMapper planMapper;
    private AiPlanRevisionMapper revisionMapper;
    private AiActionMapper actionMapper;
    private LeaveService leaveService;
    private LeaveBalanceService balanceService;
    private LeaveApprovalService approvalService;
    private LeaveApprovalStepMapper stepMapper;
    private LeaveRequestMapper leaveRequestMapper;
    private NotificationService notificationService;
    private NotificationMapper notificationMapper;
    private NotificationUserMapper notificationUserMapper;
    private PeopleDirectory directory;
    private AiActClient aiActClient;
    private ActExecutor executor;
    private AgentActServiceImpl service;

    @BeforeEach
    void setUp() {
        planMapper = mock(AiPlanMapper.class);
        revisionMapper = mock(AiPlanRevisionMapper.class);
        actionMapper = mock(AiActionMapper.class);
        leaveService = mock(LeaveService.class);
        balanceService = mock(LeaveBalanceService.class);
        approvalService = mock(LeaveApprovalService.class);
        stepMapper = mock(LeaveApprovalStepMapper.class);
        leaveRequestMapper = mock(LeaveRequestMapper.class);
        notificationService = mock(NotificationService.class);
        notificationMapper = mock(NotificationMapper.class);
        notificationUserMapper = mock(NotificationUserMapper.class);
        directory = mock(PeopleDirectory.class);
        aiActClient = mock(AiActClient.class);
        executor = mock(ActExecutor.class);
        service = new AgentActServiceImpl(planMapper, revisionMapper, actionMapper, leaveService,
                balanceService, approvalService, stepMapper, leaveRequestMapper, notificationService,
                notificationMapper, notificationUserMapper, directory, aiActClient, executor);
        when(directory.byId("e5")).thenReturn(new PeopleDirectory.Employee(
                "e5", "u5", "EMP0005", "孙丽华", "d4", "人事经理", 1));
        when(directory.department("d4")).thenReturn(
                new PeopleDirectory.Department("d4", "d3", "人事组", "e5", 1));
        when(actionMapper.selectByRevision(any(), anyInt())).thenReturn(List.of());
    }

    // ---------------------------------------------------------------- 工具

    private LeaveRequest pending(String id, String employeeId, String type, String start, String end,
                                 double days) {
        LeaveRequest leave = new LeaveRequest();
        leave.setId(id);
        leave.setEmployeeId(employeeId);
        leave.setEmployeeName("王子涵");
        leave.setDepartmentName("人事组");
        leave.setLeaveType(type);
        leave.setStartDate(start);
        leave.setEndDate(end);
        leave.setDurationDays(days);
        leave.setReason("家中有事处理");
        leave.setStatus("pending");
        return leave;
    }

    private LeaveBalance balance(String remaining) {
        LeaveBalance balance = new LeaveBalance();
        balance.setTotalDays(new BigDecimal(remaining));
        balance.setUsedDays(BigDecimal.ZERO);
        return balance;
    }

    private AiPlan plan(String status, String authorizedAt, String expiresAt) {
        AiPlan plan = new AiPlan();
        plan.setId("P1");
        plan.setUserId("e5");
        plan.setStatus(status);
        plan.setRevision(1);
        plan.setCurrentStep(1);
        plan.setAuthorizeToken("T1");
        plan.setAuthorizedAt(authorizedAt);
        plan.setExpiresAt(expiresAt == null
                ? DB_DT.format(LocalDateTime.now().plusMinutes(30)) : expiresAt);
        plan.setCreatedAt(DB_DT.format(LocalDateTime.now()));
        return plan;
    }

    private AiAction action(int stepNo, String status, String type, Map<String, Object> params) {
        AiAction action = new AiAction();
        action.setId("A" + stepNo);
        action.setPlanId("P1");
        action.setPlanRevision(1);
        action.setStepNo(stepNo);
        action.setUserId("e5");
        action.setActionType(type);
        action.setStatus(status);
        action.setParamsJson(Json.write(params));
        action.setPreviewJson(Json.write(Map.of("summary", "步骤" + stepNo)));
        action.setSourceJson(Json.write(Map.of("reason", "原文")));
        action.setRationale("原因");
        return action;
    }

    private ActPlanRequest request(String actionType, Map<String, Object> params) {
        ActPlanRequest request = new ActPlanRequest();
        request.setActionType(actionType);
        request.setParams(params);
        return request;
    }

    // ---------------------------------------------------------------- 生成

    @Test
    void create_leave_apply_plan_persists_proposed_without_business_write() {
        when(balanceService.getAccount("e5", "annual", 2027)).thenReturn(balance("5"));
        LeaveApprovalService.Plan chain = new LeaveApprovalService.Plan(List.of(
                new LeaveApprovalService.PlannedStep(1, "dept_manager", "部门负责人", "single", List.of()),
                new LeaveApprovalService.PlannedStep(2, "parent_dept_manager", "上级部门负责人", "single", List.of())),
                "{}", List.of());
        when(approvalService.plan(eq("e5"), eq("annual"), anyInt(), anyString())).thenReturn(chain);

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("leaveType", "annual");
        params.put("startDate", "2027-12-01");
        params.put("endDate", "2027-12-02");
        params.put("reason", "家中有事");
        service.createPlan("e5", request(ActionRegistry.LEAVE_APPLY, params));

        ArgumentCaptor<AiPlan> planCaptor = ArgumentCaptor.forClass(AiPlan.class);
        verify(planMapper).insert(planCaptor.capture());
        assertEquals(AiPlan.PROPOSED, planCaptor.getValue().getStatus());
        assertEquals("e5", planCaptor.getValue().getUserId());
        assertNotNull(planCaptor.getValue().getAuthorizeToken());

        ArgumentCaptor<AiAction> actionCaptor = ArgumentCaptor.forClass(AiAction.class);
        verify(actionMapper).insert(actionCaptor.capture());
        assertEquals(AiAction.PROPOSED, actionCaptor.getValue().getStatus());
        assertTrue(actionCaptor.getValue().getIdempotencyKey().endsWith(":1"));
        // 不执行业务写操作：只调了只读的额度/冲突/审批链
        verify(leaveService, never()).apply(anyString(), any());
        verify(leaveService, never()).approve(anyString(), anyString(), anyString(), any());
    }

    @Test
    void create_approval_batch_uses_rules_only_and_marks_three_states() {
        Page<LeaveRequest> page = new Page<>(1, 50);
        page.setRecords(List.of(
                pending("L1", "e1", "annual", "2026-09-20", "2026-09-26", 7),
                pending("L2", "e2", "annual", "2026-09-20", "2026-09-21", 2),
                pending("L3", "e3", "sick", "2026-09-13", "2026-09-22", 10)));
        when(leaveService.pendingList("e5", 1, 50)).thenReturn(page);
        when(balanceService.getAccount(anyString(), eq("annual"), anyInt())).thenReturn(balance("5"));
        when(leaveRequestMapper.selectOverlapping(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(null);

        service.createPlan("e5", request(ActionRegistry.APPROVAL_BATCH, Map.of()));

        verify(aiActClient, never()).parse(any());
        verify(aiActClient, never()).revise(any());
        ArgumentCaptor<AiAction> captor = ArgumentCaptor.forClass(AiAction.class);
        verify(actionMapper, org.mockito.Mockito.times(3)).insert(captor.capture());
        List<AiAction> actions = captor.getAllValues();
        assertEquals(AiAction.PROPOSED, actions.get(0).getStatus());
        assertTrue(actions.get(0).getParamsJson().contains("\"reject\""));
        assertEquals(AiAction.PROPOSED, actions.get(1).getStatus());
        assertTrue(actions.get(1).getParamsJson().contains("\"approve\""));
        assertEquals(AiAction.NEEDS_HUMAN, actions.get(2).getStatus());
        assertTrue(actions.get(2).getError().contains("病假条"));
        // 原文快照：理由全文原样进 source_json
        assertTrue(actions.get(0).getSourceJson().contains("家中有事处理"));
        assertFalse(actions.get(2).getError().isBlank());
    }

    @Test
    void create_with_invalid_params_writes_nothing() {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("leaveType", "annual");
        params.put("startDate", "2027-01-01");
        params.put("endDate", "2028-06-01");
        assertThrows(BusinessException.class,
                () -> service.createPlan("e5", request(ActionRegistry.LEAVE_APPLY, params)));
        verify(planMapper, never()).insert(any(AiPlan.class));
        verify(actionMapper, never()).insert(any(AiAction.class));
    }

    // ---------------------------------------------------------------- 授权 / 执行

    @Test
    void authorize_requires_confirm_word_when_plan_contains_approve() {
        when(planMapper.selectById("P1")).thenReturn(plan(AiPlan.PROPOSED, null, null));
        AiAction approve = action(1, AiAction.PROPOSED, ActionRegistry.APPROVAL_BATCH,
                Map.of("items", List.of(Map.of("leaveId", "L1", "decision", "approve"))));
        when(actionMapper.selectByRevision("P1", 1)).thenReturn(List.of(approve));

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.authorize("P1", "e5", "好的"));
        assertTrue(e.getMsg().contains("确认"));
        verify(planMapper, never()).authorize(any(), any(), any(), any());
    }

    @Test
    void authorize_again_returns_same_token_for_authorized_plan() {
        when(planMapper.selectById("P1")).thenReturn(plan(AiPlan.AUTHORIZED,
                DB_DT.format(LocalDateTime.now()), null));
        AiAction notice = action(1, AiAction.PROPOSED, ActionRegistry.NOTICE_PUBLISH,
                Map.of("targetType", "specific", "userIds", List.of("u5")));
        when(actionMapper.selectByRevision("P1", 1)).thenReturn(List.of(notice));

        var vo = service.authorize("P1", "e5", "");

        assertEquals("T1", vo.getAuthorizeToken());
        assertEquals(AiPlan.AUTHORIZED, vo.getStatus());
        verify(planMapper, never()).reauthorize(any(), any());
    }

    @Test
    void authorize_again_reissues_expired_token() {
        AiPlan expired = plan(AiPlan.AUTHORIZED,
                DB_DT.format(LocalDateTime.now().minusMinutes(10)), null);
        AiPlan refreshed = plan(AiPlan.AUTHORIZED, DB_DT.format(LocalDateTime.now()), null);
        refreshed.setAuthorizeToken("T2");
        when(planMapper.selectById("P1")).thenReturn(expired, refreshed);
        AiAction notice = action(1, AiAction.PROPOSED, ActionRegistry.NOTICE_PUBLISH,
                Map.of("targetType", "specific", "userIds", List.of("u5")));
        when(actionMapper.selectByRevision("P1", 1)).thenReturn(List.of(notice));
        when(planMapper.reauthorize(eq("P1"), anyString())).thenReturn(1);

        var vo = service.authorize("P1", "e5", "");

        assertEquals("T2", vo.getAuthorizeToken());
        verify(planMapper).reauthorize(eq("P1"), anyString());
    }

    @Test
    void authorize_rejects_other_peoples_plan() {
        when(planMapper.selectById("P1")).thenReturn(plan(AiPlan.PROPOSED, null, null));
        assertThrows(PermissionDeniedException.class, () -> service.authorize("P1", "e9", "确认"));
    }

    @Test
    void execute_rejects_wrong_token() {
        when(planMapper.selectById("P1")).thenReturn(plan(AiPlan.AUTHORIZED,
                DB_DT.format(LocalDateTime.now()), null));
        ActExecuteRequest request = new ActExecuteRequest();
        request.setAuthorizeToken("BAD");
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.execute("P1", "e5", "manager", request));
        assertTrue(e.getMsg().contains("令牌不匹配"));
    }

    @Test
    void execute_stops_at_failed_step_and_keeps_earlier_success() {
        AiPlan plan = plan(AiPlan.AUTHORIZED, DB_DT.format(LocalDateTime.now()), null);
        when(planMapper.selectById("P1")).thenReturn(plan);
        AiAction first = action(1, AiAction.PROPOSED, ActionRegistry.APPROVAL_BATCH,
                Map.of("items", List.of(Map.of("leaveId", "L1", "decision", "reject"))));
        AiAction second = action(2, AiAction.PROPOSED, ActionRegistry.APPROVAL_BATCH,
                Map.of("items", List.of(Map.of("leaveId", "L2", "decision", "approve"))));
        List<AiAction> actions = new ArrayList<>(List.of(first, second));
        when(actionMapper.selectByRevision("P1", 1)).thenReturn(actions);
        when(actionMapper.claim(anyString())).thenReturn(1);
        Map<String, Object> after = Map.of("items", List.of(Map.of("leaveId", "L1", "status", "ok")));
        when(executor.execute(eq(first), eq("e5"), eq("manager")))
                .thenReturn(new ActExecutor.Outcome(null, after, null, "ok"));
        when(executor.execute(eq(second), eq("e5"), eq("manager")))
                .thenThrow(new BusinessException("该申请已处理"));

        ActExecuteRequest request = new ActExecuteRequest();
        request.setAuthorizeToken("T1");
        var result = service.execute("P1", "e5", "manager", request);

        assertEquals(Integer.valueOf(2), result.getStoppedAt());
        assertEquals("executed", result.getExecuted().get(0).getStatus());
        assertEquals("failed", result.getExecuted().get(1).getStatus());
        assertTrue(result.getExecuted().get(1).getError().contains("该申请已处理"));
        verify(actionMapper).markFailed(eq("A2"), anyString());
        verify(planMapper, never()).finish(any());
    }

    @Test
    void execute_skips_needs_human_and_finishes_when_all_processed() {
        AiPlan plan = plan(AiPlan.AUTHORIZED, DB_DT.format(LocalDateTime.now()), null);
        when(planMapper.selectById("P1")).thenReturn(plan);
        AiAction human = action(1, AiAction.NEEDS_HUMAN, ActionRegistry.APPROVAL_BATCH,
                Map.of("items", List.of()));
        when(actionMapper.selectByRevision("P1", 1)).thenReturn(List.of(human));
        when(actionMapper.selectById("A1")).thenReturn(human);
        when(actionMapper.claim(anyString())).thenReturn(1);

        ActExecuteRequest request = new ActExecuteRequest();
        request.setAuthorizeToken("T1");
        var result = service.execute("P1", "e5", "manager", request);

        assertEquals("needs_human", result.getExecuted().get(0).getStatus());
        assertEquals(List.of(1), result.getNeedsHuman());
        verify(executor, never()).execute(any(), anyString(), anyString());
        verify(planMapper).finish("P1");
    }

    // ---------------------------------------------------------------- 补偿 / 过期

    @Test
    void compensate_rejects_approval_action() {
        AiAction action = action(1, AiAction.EXECUTED, ActionRegistry.APPROVAL_BATCH,
                Map.of("items", List.of()));
        when(actionMapper.selectById("A1")).thenReturn(action);
        when(planMapper.selectById("P1")).thenReturn(plan(AiPlan.DONE,
                DB_DT.format(LocalDateTime.now()), null));

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.compensate("A1", "e5", "manager"));
        assertTrue(e.getMsg().contains("不可撤回"));
    }

    @Test
    void expired_plan_is_rejected_and_marked_expired() {
        AiPlan plan = plan(AiPlan.PROPOSED, null, "2020-01-01 00:00:00");
        when(planMapper.selectById("P1")).thenReturn(plan);

        BusinessException e = assertThrows(BusinessException.class, () -> service.getPlan("P1", "e5"));
        assertTrue(e.getMsg().contains("已过期"));
        verify(planMapper).expire("P1");
    }
}
