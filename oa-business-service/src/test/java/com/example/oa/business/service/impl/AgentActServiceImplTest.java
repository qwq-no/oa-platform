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
import com.example.oa.business.pojo.entity.AiPlanRevision;
import com.example.oa.business.pojo.entity.LeaveBalance;
import com.example.oa.business.pojo.entity.LeaveRequest;
import com.example.oa.business.pojo.vo.ActPlanVO;
import com.example.oa.business.service.LeaveApprovalService;
import com.example.oa.business.service.LeaveBalanceService;
import com.example.oa.business.service.LeaveService;
import com.example.oa.business.service.NotificationService;
import com.example.oa.business.semantic.service.PeopleDirectory;
import com.example.oa.business.semantic.support.Json;
import com.example.oa.common.dto.AiActPatch;
import com.example.oa.common.dto.AiActReviseResponse;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.exception.PermissionDeniedException;
import com.example.oa.common.result.Result;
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
import static org.mockito.Mockito.times;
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

    // ---------------------------------------------------------------- 修订合并（B74）

    /** 只传一步也不能把方案裁成一步；所有 ai_action 都要升到新 revision。 */
    @Test
    void patch_single_step_keeps_other_steps_and_moves_all_to_new_revision() {
        when(planMapper.selectById("P1")).thenReturn(plan(AiPlan.PROPOSED, null, null), planOfRevision(2));
        AiAction step1 = approvalAction(1, "L1", "approve", "通过 王子涵 年假 09-20~09-21（2 天）");
        AiAction step2 = approvalAction(2, "L2", "reject", "驳回 王子涵 年假 09-22~09-23（2 天）");
        List<AiAction> actions = new ArrayList<>(List.of(step1, step2));
        when(actionMapper.selectByRevision("P1", 1)).thenReturn(actions);
        when(actionMapper.selectByRevision("P1", 2)).thenReturn(actions);
        when(planMapper.bumpRevision(eq("P1"), eq(1), anyString(), anyInt())).thenReturn(1);

        ActPlanVO vo = service.reviseBySteps("P1", "e5", List.of(patch(1, null, "只改这一步的原因")));

        assertEquals(2, vo.getSteps().size());
        assertEquals("只改这一步的原因", vo.getSteps().get(0).getRationale());
        // 第 2 步逐字段不变
        assertEquals(step2.getRationale(), vo.getSteps().get(1).getRationale());
        assertEquals(step2.getStatus(), vo.getSteps().get(1).getStatus());
        assertEquals(Json.read(step2.getParamsJson(), Map.class), vo.getSteps().get(1).getParams());
        // 所有动作都在新版本上，不会再出现「json 是全的、动作只剩一步」
        assertEquals(2, step1.getPlanRevision());
        assertEquals(2, step2.getPlanRevision());
        verify(actionMapper, times(2)).updateById(any(AiAction.class));
        ArgumentCaptor<AiPlanRevision> captor = ArgumentCaptor.forClass(AiPlanRevision.class);
        verify(revisionMapper).insert(captor.capture());
        assertEquals(2, Json.read(captor.getValue().getStepsJson(), List.class).size());
    }

    /** 对话式修订只回被改步的 patch，同样按整份方案合并。 */
    @Test
    void revise_text_patch_keeps_full_plan() {
        when(planMapper.selectById("P1")).thenReturn(plan(AiPlan.PROPOSED, null, null), planOfRevision(2));
        AiAction step1 = approvalAction(1, "L1", "approve", "通过 王子涵 年假 09-20~09-21（2 天）");
        AiAction step2 = approvalAction(2, "L2", "approve", "通过 王子涵 年假 09-22~09-23（2 天）");
        List<AiAction> actions = new ArrayList<>(List.of(step1, step2));
        when(actionMapper.selectByRevision("P1", 1)).thenReturn(actions);
        when(actionMapper.selectByRevision("P1", 2)).thenReturn(actions);
        when(planMapper.bumpRevision(eq("P1"), eq(1), anyString(), anyInt())).thenReturn(1);
        when(leaveRequestMapper.selectById("L2"))
                .thenReturn(pending("L2", "e2", "annual", "2026-09-22", "2026-09-23", 2));
        AiActReviseResponse response = new AiActReviseResponse();
        response.setPatch(List.of(patch(2, approvalItems("L2", "reject", "材料不足"),
                "用户改为驳回：材料不足")));
        when(aiActClient.revise(any())).thenReturn(Result.success(response));

        ActPlanVO vo = service.reviseByText("P1", "e5", "把第 2 步改成驳回，原因：材料不足");

        assertEquals(2, vo.getSteps().size());
        assertEquals("用户改为驳回：材料不足", vo.getSteps().get(1).getRationale());
        // 未被模型改到的第 1 步还是原样
        assertEquals("通过 王子涵 年假 09-20~09-21（2 天）", vo.getSteps().get(0).getSummary());
        assertEquals(2, step1.getPlanRevision());
    }

    /** 改判后 summary 要跟着变，不能还写着「通过」。 */
    @Test
    void patch_decision_refreshes_summary_and_rationale() {
        when(planMapper.selectById("P1")).thenReturn(plan(AiPlan.PROPOSED, null, null), planOfRevision(2));
        AiAction step = approvalAction(1, "L1", "approve", "通过 王子涵 年假 09-20~09-21（2 天）");
        List<AiAction> actions = new ArrayList<>(List.of(step));
        when(actionMapper.selectByRevision("P1", 1)).thenReturn(actions);
        when(actionMapper.selectByRevision("P1", 2)).thenReturn(actions);
        when(planMapper.bumpRevision(eq("P1"), eq(1), anyString(), anyInt())).thenReturn(1);
        when(leaveRequestMapper.selectById("L1"))
                .thenReturn(pending("L1", "e1", "annual", "2026-09-20", "2026-09-21", 2));

        ActPlanVO vo = service.reviseBySteps("P1", "e5",
                List.of(patch(1, approvalItems("L1", "reject", "材料不足"), null)));

        assertEquals("驳回 王子涵 年假 09-20~09-21（2 天）", vo.getSteps().get(0).getSummary());
        assertEquals("用户改为驳回：材料不足", vo.getSteps().get(0).getRationale());
        assertEquals("reject", vo.getSteps().get(0).getPreview().get("decision"));
        assertFalse(Boolean.TRUE.equals(vo.getSteps().get(0).getPreview().get("needsHuman")));
    }

    /** 空 steps / 不存在的 stepNo 都要在写库前拒掉。 */
    @Test
    void patch_rejects_empty_and_unknown_steps() {
        when(planMapper.selectById("P1")).thenReturn(plan(AiPlan.PROPOSED, null, null));
        AiAction step = approvalAction(1, "L1", "approve", "通过 王子涵 年假 09-20~09-21（2 天）");
        when(actionMapper.selectByRevision("P1", 1)).thenReturn(new ArrayList<>(List.of(step)));

        BusinessException empty = assertThrows(BusinessException.class,
                () -> service.reviseBySteps("P1", "e5", List.of()));
        assertTrue(empty.getMsg().contains("没有要修改的步骤"));

        BusinessException unknown = assertThrows(BusinessException.class,
                () -> service.reviseBySteps("P1", "e5", List.of(patch(9, null, "改第 9 步"))));
        assertTrue(unknown.getMsg().contains("方案里没有第 9 步"));

        verify(planMapper, never()).bumpRevision(any(), anyInt(), any(), anyInt());
        verify(actionMapper, never()).updateById(any(AiAction.class));
    }

    /** 改判只能改本步那张单，不能借 PATCH 换成别的 leaveId。 */
    @Test
    void patch_cannot_switch_to_another_leave() {
        when(planMapper.selectById("P1")).thenReturn(plan(AiPlan.PROPOSED, null, null));
        AiAction step = approvalAction(1, "L1", "approve", "通过 王子涵 年假 09-20~09-21（2 天）");
        when(actionMapper.selectByRevision("P1", 1)).thenReturn(new ArrayList<>(List.of(step)));
        when(leaveRequestMapper.selectById("L2"))
                .thenReturn(pending("L2", "e2", "annual", "2026-09-22", "2026-09-23", 2));

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.reviseBySteps("P1", "e5",
                        List.of(patch(1, approvalItems("L2", "reject", "材料不足"), null))));
        assertTrue(e.getMsg().contains("只能改本步的单据"));
        verify(planMapper, never()).bumpRevision(any(), anyInt(), any(), anyInt());
    }

    private AiPlan planOfRevision(int revision) {        AiPlan plan = plan(AiPlan.PROPOSED, null, null);
        plan.setRevision(revision);
        return plan;
    }

    private AiAction approvalAction(int stepNo, String leaveId, String decision, String summary) {
        AiAction action = action(stepNo, AiAction.PROPOSED, ActionRegistry.APPROVAL_BATCH,
                approvalItems(leaveId, decision, "意见"));
        Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("summary", summary);
        preview.put("leaveId", leaveId);
        preview.put("employeeName", "王子涵");
        preview.put("leaveTypeName", "年假");
        preview.put("startDate", "2026-09-20");
        preview.put("endDate", "2026-09-21");
        preview.put("days", 2.0);
        preview.put("decision", decision);
        preview.put("needsHuman", false);
        action.setPreviewJson(Json.write(preview));
        return action;
    }

    private static Map<String, Object> approvalItems(String leaveId, String decision, String comment) {
        return Map.of("items", List.of(Map.of("leaveId", leaveId, "decision", decision, "comment", comment)));
    }

    private AiActPatch patch(Integer stepNo, Map<String, Object> params, String rationale) {
        AiActPatch patch = new AiActPatch();
        patch.setStepNo(stepNo);
        patch.setParams(params);
        patch.setRationale(rationale);
        return patch;
    }
}
