package com.example.oa.business.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.oa.business.feign.DepartmentFeignClient;
import com.example.oa.business.feign.EmployeeFeignClient;
import com.example.oa.business.mapper.LeaveRequestMapper;
import com.example.oa.business.pojo.dto.EmployeeInternalDTO;
import com.example.oa.business.pojo.dto.LeaveApplyDTO;
import com.example.oa.business.pojo.dto.LeaveApproveDTO;
import com.example.oa.business.pojo.entity.LeaveApprovalStep;
import com.example.oa.business.pojo.entity.LeaveBalance;
import com.example.oa.business.pojo.entity.LeaveRequest;
import com.example.oa.business.service.LeaveApprovalService;
import com.example.oa.business.service.LeaveBalanceService;
import com.example.oa.business.service.LeaveLifecycleService;
import com.example.oa.business.service.NotificationService;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.exception.PermissionDeniedException;
import com.example.oa.common.result.Result;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** B61 请假闭环：提交校验（冲突/额度）、审批扣减、撤回回滚、状态机口径。 */
class LeaveServiceImplTest {

    private LeaveRequestMapper mapper;
    private EmployeeFeignClient employeeFeignClient;
    private DepartmentFeignClient departmentFeignClient;
    private LeaveBalanceService balanceService;
    private LeaveLifecycleService lifecycleService;
    private LeaveApprovalService approvalService;
    private NotificationService notificationService;
    private LeaveServiceImpl service;

    @BeforeEach
    void setUp() {
        mapper = mock(LeaveRequestMapper.class);
        employeeFeignClient = mock(EmployeeFeignClient.class);
        departmentFeignClient = mock(DepartmentFeignClient.class);
        balanceService = mock(LeaveBalanceService.class);
        lifecycleService = mock(LeaveLifecycleService.class);
        approvalService = mock(LeaveApprovalService.class);
        notificationService = mock(NotificationService.class);
        service = new LeaveServiceImpl(mapper, employeeFeignClient, departmentFeignClient,
                balanceService, lifecycleService, approvalService,
                new com.example.oa.business.support.DataScopeService(employeeFeignClient, departmentFeignClient),
                notificationService);

        EmployeeInternalDTO self = new EmployeeInternalDTO();
        self.setId("E1");
        self.setDepartmentId("d10");
        when(employeeFeignClient.getById("E1")).thenReturn(Result.success(self));
        when(employeeFeignClient.getDirectSubordinateIds("M1")).thenReturn(Result.success(List.of("E1")));

        // B60：提交必经算链；默认给 1 级链（具体级数在各自用例里覆盖）
        when(approvalService.plan(anyString(), anyString(), anyInt(), anyString())).thenReturn(plan(1));
    }

    private LeaveApprovalService.Plan plan(int levels) {
        List<LeaveApprovalService.PlannedStep> steps = new ArrayList<>();
        for (int i = 1; i <= levels; i++) {
            steps.add(new LeaveApprovalService.PlannedStep(i, "dept_manager", "部门负责人", "any",
                    List.of(new LeaveApprovalService.Candidate("M1", "EMP0002", "周建国", "总经理办公室", "u2"))));
        }
        return new LeaveApprovalService.Plan(steps, "{\"steps\":[]}", List.of());
    }

    private LeaveApprovalStep step(int level, String label, String decision) {
        LeaveApprovalStep step = new LeaveApprovalStep();
        step.setId("s" + level);
        step.setLeaveId("L1");
        step.setLevel(level);
        step.setLabel(label);
        step.setDecision(decision);
        step.setCandidatesJson("[{\"employeeId\":\"M1\",\"employeeNo\":\"EMP0002\",\"realName\":\"周建国\",\"deptName\":\"总经理办公室\"}]");
        return step;
    }

    private LeaveRequest chainLeave(String id, String status, int level, int total, String type, double days) {
        LeaveRequest lr = leave(id, type, "2026-12-01", "2026-12-05", status, days);
        lr.setChainJson("{\"steps\":[]}");
        lr.setCurrentLevel(level);
        lr.setTotalLevels(total);
        return lr;
    }

    private LeaveApplyDTO applyDto(String type, String start, String end) {
        LeaveApplyDTO dto = new LeaveApplyDTO();
        dto.setLeaveType(type);
        dto.setStartDate(start);
        dto.setEndDate(end);
        dto.setReason("测试");
        return dto;
    }

    private LeaveApproveDTO approveDto(boolean approved) {
        LeaveApproveDTO dto = new LeaveApproveDTO();
        dto.setApproved(approved);
        dto.setComment("ok");
        return dto;
    }

    private LeaveRequest leave(String id, String type, String start, String end, String status, double days) {
        LeaveRequest lr = new LeaveRequest();
        lr.setId(id);
        lr.setEmployeeId("E1");
        lr.setDepartmentId("d10");
        lr.setLeaveType(type);
        lr.setStartDate(start);
        lr.setEndDate(end);
        lr.setDurationDays(days);
        lr.setStatus(status);
        return lr;
    }

    private LeaveBalance balance(String total, String used) {
        LeaveBalance b = new LeaveBalance();
        b.setId("lb1");
        b.setEmployeeId("E1");
        b.setLeaveType("annual");
        b.setYear(2026);
        b.setTotalDays(new BigDecimal(total));
        b.setUsedDays(new BigDecimal(used));
        b.setVersion(0);
        return b;
    }

    // ---------- 提交 ----------

    @Test
    void apply_non_annual_inserts_pending_and_logs() {
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(null);

        service.apply("E1", applyDto("sick", "2026-12-01", "2026-12-03"));

        ArgumentCaptor<LeaveRequest> captor = ArgumentCaptor.forClass(LeaveRequest.class);
        verify(mapper).insert(captor.capture());
        LeaveRequest saved = captor.getValue();
        assertEquals("pending", saved.getStatus());
        assertEquals(Double.valueOf(3.0), saved.getDurationDays());
        assertEquals("d10", saved.getDepartmentId());
        verify(lifecycleService).log(saved.getId(), null, "pending", "E1", "employee", "提交请假申请");
        verify(balanceService, never()).ensureAccount(anyString(), anyString(), anyInt());
    }

    @Test
    void apply_returns_new_leave_id() {
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(null);

        String id = service.apply("E1", applyDto("sick", "2026-12-01", "2026-12-03"));

        ArgumentCaptor<LeaveRequest> captor = ArgumentCaptor.forClass(LeaveRequest.class);
        verify(mapper).insert(captor.capture());
        assertNotNull(id, "B65 起提交请假要回新单 id");
        assertEquals(captor.getValue().getId(), id, "返回的 id 必须就是插入行的 id");
        assertTrue(id.length() <= 36);
    }

    @Test
    void apply_overlap_rejected_with_conflict_id() {
        when(mapper.selectOne(any(QueryWrapper.class)))
                .thenReturn(leave("L-OLD", "annual", "2026-12-02", "2026-12-04", "approved", 3));

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.apply("E1", applyDto("sick", "2026-12-01", "2026-12-03")));

        assertTrue(e.getMsg().contains("与已有请假（12-02 ~ 12-04）时间重叠"), e.getMsg());
        assertTrue(e.getMsg().contains("L-OLD"), e.getMsg());
        verify(mapper, never()).insert(any(LeaveRequest.class));
    }

    @Test
    void apply_annual_insufficient_balance_rejected() {
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(null);
        when(balanceService.ensureAccount("E1", "annual", 2026)).thenReturn(balance("5", "0"));

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.apply("E1", applyDto("annual", "2026-12-01", "2026-12-06")));

        assertEquals("年假余额不足（剩余 5 天）", e.getMsg());
        verify(mapper, never()).insert(any(LeaveRequest.class));
    }

    @Test
    void apply_annual_exactly_remaining_passes() {
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(null);
        when(balanceService.ensureAccount("E1", "annual", 2026)).thenReturn(balance("5", "0"));

        service.apply("E1", applyDto("annual", "2026-12-01", "2026-12-05"));

        verify(mapper).insert(any(LeaveRequest.class));
    }

    @Test
    void apply_end_before_start_rejected() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.apply("E1", applyDto("sick", "2026-12-05", "2026-12-01")));
        assertEquals("结束日期不能早于开始日期", e.getMsg());
    }

    @Test
    void apply_bad_date_format_rejected() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.apply("E1", applyDto("sick", "2026/12/01", "2026-12-03")));
        assertEquals("开始日期格式应为 yyyy-MM-dd", e.getMsg());
    }

    // ---------- 审批 ----------

    @Test
    void approve_missing_leave_rejected() {
        when(mapper.selectById("L1")).thenReturn(null);
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.approve("L1", "M1", "manager", approveDto(true)));
        assertEquals("请假申请不存在", e.getMsg());
    }

    @Test
    void approve_already_processed_rejected() {
        when(mapper.selectById("L1")).thenReturn(leave("L1", "sick", "2026-12-01", "2026-12-02", "approved", 2));
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.approve("L1", "M1", "manager", approveDto(true)));
        assertEquals("该申请已处理", e.getMsg());
    }

    @Test
    void approve_by_non_superior_forbidden() {
        when(mapper.selectById("L1")).thenReturn(leave("L1", "sick", "2026-12-01", "2026-12-02", "pending", 2));
        when(employeeFeignClient.getDirectSubordinateIds("X9")).thenReturn(Result.success(List.of("E2")));

        assertThrows(PermissionDeniedException.class,
                () -> service.approve("L1", "X9", "manager", approveDto(true)));
    }

    @Test
    void approve_annual_deducts_and_emits_event() {
        LeaveRequest pending = leave("L1", "annual", "2026-12-01", "2026-12-05", "pending", 5);
        when(mapper.selectById("L1")).thenReturn(pending);
        when(mapper.transitionApproval("L1", "pending", "approved", "M1", "ok")).thenReturn(1);

        service.approve("L1", "M1", "manager", approveDto(true));

        verify(balanceService).deduct(eq("E1"), eq("annual"), eq(2026),
                argThat(d -> d.compareTo(new BigDecimal("5")) == 0));
        verify(lifecycleService).log("L1", "pending", "approved", "M1", "manager", "ok");
        verify(lifecycleService).emitApproved(pending, "M1");
        verify(notificationService).markReadByBiz("leave_approval", "L1");
    }

    @Test
    void approve_reject_does_not_touch_balance_or_event() {
        when(mapper.selectById("L1")).thenReturn(leave("L1", "annual", "2026-12-01", "2026-12-05", "pending", 5));
        when(mapper.transitionApproval("L1", "pending", "rejected", "M1", "ok")).thenReturn(1);

        service.approve("L1", "M1", "manager", approveDto(false));

        verify(balanceService, never()).deduct(anyString(), anyString(), anyInt(), any());
        verify(lifecycleService, never()).emitApproved(any(), anyString());
        verify(lifecycleService).log("L1", "pending", "rejected", "M1", "manager", "ok");
        verify(notificationService).markReadByBiz("leave_approval", "L1");
    }

    @Test
    void approve_mark_notices_failure_does_not_block_approval() {
        LeaveRequest pending = leave("L1", "annual", "2026-12-01", "2026-12-05", "pending", 5);
        when(mapper.selectById("L1")).thenReturn(pending);
        when(mapper.transitionApproval("L1", "pending", "approved", "M1", "ok")).thenReturn(1);
        doThrow(new RuntimeException("通知已读失败"))
                .when(notificationService).markReadByBiz(anyString(), anyString());

        service.approve("L1", "M1", "manager", approveDto(true));

        verify(balanceService).deduct(eq("E1"), eq("annual"), eq(2026),
                argThat(d -> d.compareTo(new BigDecimal("5")) == 0));
        verify(lifecycleService).emitApproved(pending, "M1");
    }

    @Test
    void approve_concurrent_state_change_rejected() {
        // 读到时还是 pending，条件更新时已被别人批掉（rows=0）
        when(mapper.selectById("L1")).thenReturn(leave("L1", "sick", "2026-12-01", "2026-12-02", "pending", 2));
        when(mapper.transitionApproval("L1", "pending", "approved", "M1", "ok")).thenReturn(0);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.approve("L1", "M1", "manager", approveDto(true)));
        assertEquals("该申请已处理", e.getMsg());
    }

    // ---------- 撤回 ----------

    @Test
    void cancel_pending_does_not_refund() {
        when(mapper.selectById("L1")).thenReturn(leave("L1", "annual", "2026-12-01", "2026-12-05", "pending", 5));
        when(mapper.transitionCancel("L1", "pending")).thenReturn(1);

        service.cancel("L1", "E1", "employee", "不请了");

        verify(balanceService, never()).refund(anyString(), anyString(), anyInt(), any());
        verify(lifecycleService).log("L1", "pending", "cancelled", "E1", "employee", "不请了");
        verify(notificationService).markReadByBiz("leave_approval", "L1");
    }

    @Test
    void cancel_mark_notices_failure_does_not_block_cancel() {
        when(mapper.selectById("L1")).thenReturn(leave("L1", "annual", "2026-12-01", "2026-12-05", "pending", 5));
        when(mapper.transitionCancel("L1", "pending")).thenReturn(1);
        doThrow(new RuntimeException("通知已读失败"))
                .when(notificationService).markReadByBiz(anyString(), anyString());

        service.cancel("L1", "E1", "employee", "不请了");

        verify(lifecycleService).log("L1", "pending", "cancelled", "E1", "employee", "不请了");
    }

    @Test
    void cancel_approved_refunds_days() {
        when(mapper.selectById("L1")).thenReturn(leave("L1", "annual", "2026-12-01", "2026-12-05", "approved", 5));
        when(mapper.transitionCancel("L1", "approved")).thenReturn(1);

        service.cancel("L1", "E1", "employee", null);

        verify(balanceService).refund(eq("E1"), eq("annual"), eq(2026),
                argThat(d -> d.compareTo(new BigDecimal("5")) == 0));
    }

    @Test
    void cancel_other_persons_leave_forbidden() {
        when(mapper.selectById("L1")).thenReturn(leave("L1", "annual", "2026-12-01", "2026-12-05", "pending", 5));
        assertThrows(PermissionDeniedException.class, () -> service.cancel("L1", "E2", "employee", null));
    }

    @Test
    void cancel_terminal_leave_rejected_by_state_machine() {
        when(mapper.selectById("L1")).thenReturn(leave("L1", "sick", "2026-12-01", "2026-12-02", "rejected", 2));
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.cancel("L1", "E1", "employee", null));
        assertEquals("非法状态迁移：rejected → cancelled", e.getMsg());
    }

    @Test
    void cancel_lost_race_rejected() {
        when(mapper.selectById("L1")).thenReturn(leave("L1", "sick", "2026-12-01", "2026-12-02", "pending", 2));
        when(mapper.transitionCancel("L1", "pending")).thenReturn(0);
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.cancel("L1", "E1", "employee", null));
        assertEquals("该申请状态已变更，请刷新重试", e.getMsg());
        verify(lifecycleService, never()).log(anyString(), anyString(), anyString(), anyString(), anyString(), any());
    }

    // ---------- 多级链（B60） ----------

    @Test
    void apply_snapshots_chain_levels_and_steps() {
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(null);
        when(approvalService.plan("E1", "sick", 3, "2026-12-01")).thenReturn(plan(2));

        service.apply("E1", applyDto("sick", "2026-12-01", "2026-12-03"));

        ArgumentCaptor<LeaveRequest> captor = ArgumentCaptor.forClass(LeaveRequest.class);
        verify(mapper).insert(captor.capture());
        LeaveRequest saved = captor.getValue();
        assertEquals(2, saved.getTotalLevels());
        assertEquals(1, saved.getCurrentLevel());
        assertNotNull(saved.getChainJson(), "提交时必须快照审批链");
        verify(approvalService).insertSteps(saved.getId(), plan(2));
        verify(approvalService).notifyLevel(org.mockito.ArgumentMatchers.eq(saved),
                org.mockito.ArgumentMatchers.argThat(step -> step.level() == 1));
    }

    @Test
    void apply_incomplete_chain_rejected_before_insert() {
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(null);
        when(approvalService.plan(anyString(), anyString(), anyInt(), anyString()))
                .thenThrow(new BusinessException("未配置审批人：第 3 级「人事总监」无可用审批人，该级跳过"));

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.apply("E1", applyDto("sick", "2026-12-01", "2026-12-03")));

        assertTrue(e.getMsg().startsWith("未配置审批人："), e.getMsg());
        verify(mapper, never()).insert(any(LeaveRequest.class));
    }

    @Test
    void approve_chain_first_level_advances_without_deduct_or_event() {
        LeaveRequest pending = chainLeave("L1", "pending", 1, 2, "annual", 5);
        when(mapper.selectById("L1")).thenReturn(pending);
        LeaveApprovalStep first = step(1, "部门负责人", "pending");
        LeaveApprovalStep second = step(2, "上级部门负责人", "pending");
        when(approvalService.currentStep("L1", 1)).thenReturn(first);
        when(approvalService.isCandidate(first, "M1")).thenReturn(true);
        when(approvalService.decide("L1", 1, true, "M1", "ok")).thenReturn(true);
        when(mapper.advanceLevel("L1", 1)).thenReturn(1);
        when(approvalService.activate("L1", 2)).thenReturn(true);
        when(approvalService.currentStep("L1", 2)).thenReturn(second);

        service.approve("L1", "M1", "manager", approveDto(true));

        verify(mapper, never()).transitionApproval(anyString(), anyString(), anyString(), anyString(), anyString());
        verify(mapper, never()).transitionFinalApproval(anyString(), anyInt(), anyString(), anyString());
        verify(balanceService, never()).deduct(anyString(), anyString(), anyInt(), any());
        verify(lifecycleService, never()).emitApproved(any(), anyString());
        // B109：先作废旧通知、再发下一级通知，否则下一级会被一起标成已读
        InOrder order = inOrder(notificationService, approvalService);
        order.verify(notificationService).markReadByBiz("leave_approval", "L1");
        order.verify(approvalService).notifyStep(pending, second);
        verify(lifecycleService, never()).log(anyString(), anyString(), anyString(), anyString(), anyString(), any());
    }

    @Test
    void approve_chain_final_level_deducts_once_and_emits() {
        LeaveRequest pending = chainLeave("L1", "pending", 2, 2, "annual", 5);
        when(mapper.selectById("L1")).thenReturn(pending);
        LeaveApprovalStep second = step(2, "上级部门负责人", "pending");
        when(approvalService.currentStep("L1", 2)).thenReturn(second);
        when(approvalService.isCandidate(second, "M1")).thenReturn(true);
        when(approvalService.decide("L1", 2, true, "M1", "ok")).thenReturn(true);
        when(mapper.transitionFinalApproval("L1", 2, "M1", "ok")).thenReturn(1);

        service.approve("L1", "M1", "manager", approveDto(true));

        verify(balanceService).deduct(eq("E1"), eq("annual"), eq(2026),
                argThat(d -> d.compareTo(new BigDecimal("5")) == 0));
        verify(lifecycleService).log("L1", "pending", "approved", "M1", "manager", "ok");
        verify(lifecycleService).emitApproved(pending, "M1");
        verify(notificationService).markReadByBiz("leave_approval", "L1");
        verify(mapper, never()).advanceLevel(anyString(), anyInt());
    }

    @Test
    void approve_chain_not_current_approver_rejected() {
        LeaveRequest pending = chainLeave("L1", "pending", 1, 2, "annual", 5);
        when(mapper.selectById("L1")).thenReturn(pending);
        LeaveApprovalStep first = step(1, "部门负责人", "pending");
        when(approvalService.currentStep("L1", 1)).thenReturn(first);
        when(approvalService.isCandidate(first, "E9")).thenReturn(false);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.approve("L1", "E9", "manager", approveDto(true)));

        assertEquals("当前是第 1 级「部门负责人」，你不在该级审批人里", e.getMsg());
        verify(approvalService, never()).decide(anyString(), anyInt(), anyBoolean(), anyString(), any());
        verify(mapper, never()).advanceLevel(anyString(), anyInt());
    }

    @Test
    void approve_chain_level_already_handled_rejected() {
        LeaveRequest pending = chainLeave("L1", "pending", 1, 2, "annual", 5);
        when(mapper.selectById("L1")).thenReturn(pending);
        when(approvalService.currentStep("L1", 1)).thenReturn(step(1, "部门负责人", "approved"));

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.approve("L1", "M1", "manager", approveDto(true)));
        assertEquals("该级已处理", e.getMsg());
    }

    @Test
    void approve_chain_lost_race_on_advance_rejected() {
        LeaveRequest pending = chainLeave("L1", "pending", 1, 2, "annual", 5);
        when(mapper.selectById("L1")).thenReturn(pending);
        LeaveApprovalStep first = step(1, "部门负责人", "pending");
        when(approvalService.currentStep("L1", 1)).thenReturn(first);
        when(approvalService.isCandidate(first, "M1")).thenReturn(true);
        when(approvalService.decide("L1", 1, true, "M1", "ok")).thenReturn(true);
        when(mapper.advanceLevel("L1", 1)).thenReturn(0);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.approve("L1", "M1", "manager", approveDto(true)));
        assertEquals("该申请已处理", e.getMsg());
        verify(balanceService, never()).deduct(anyString(), anyString(), anyInt(), any());
    }

    @Test
    void approve_chain_reject_cancels_remaining_levels() {
        LeaveRequest pending = chainLeave("L1", "pending", 1, 3, "annual", 5);
        when(mapper.selectById("L1")).thenReturn(pending);
        LeaveApprovalStep first = step(1, "部门负责人", "pending");
        when(approvalService.currentStep("L1", 1)).thenReturn(first);
        when(approvalService.isCandidate(first, "M1")).thenReturn(true);
        when(approvalService.decide("L1", 1, false, "M1", "ok")).thenReturn(true);
        when(mapper.transitionApproval("L1", "pending", "rejected", "M1", "ok")).thenReturn(1);

        service.approve("L1", "M1", "manager", approveDto(false));

        verify(approvalService).cancelFrom("L1", 2);
        verify(balanceService, never()).deduct(anyString(), anyString(), anyInt(), any());
        verify(lifecycleService, never()).emitApproved(any(), anyString());
        verify(lifecycleService).log("L1", "pending", "rejected", "M1", "manager", "ok");
        verify(notificationService).markReadByBiz("leave_approval", "L1");
    }

    @Test
    void cancel_chain_cancels_unfinished_levels() {
        LeaveRequest pending = chainLeave("L1", "pending", 2, 3, "annual", 5);
        when(mapper.selectById("L1")).thenReturn(pending);
        when(mapper.transitionCancel("L1", "pending")).thenReturn(1);

        service.cancel("L1", "E1", "employee", "不请了");

        verify(approvalService).cancelFrom("L1", 2);
        verify(balanceService, never()).refund(anyString(), anyString(), anyInt(), any());
        verify(notificationService).markReadByBiz("leave_approval", "L1");
    }

    @Test
    void detail_forbidden_for_unrelated_employee() {
        when(mapper.selectById("L1")).thenReturn(chainLeave("L1", "pending", 1, 2, "annual", 5));
        when(approvalService.isInChain("L1", "E9")).thenReturn(false);

        assertThrows(PermissionDeniedException.class, () -> service.detail("L1", "E9"));
    }

    @Test
    void detail_visible_to_chain_member() {
        LeaveRequest pending = chainLeave("L1", "pending", 1, 2, "annual", 5);
        when(mapper.selectById("L1")).thenReturn(pending);
        when(approvalService.isInChain("L1", "M1")).thenReturn(true);

        LeaveRequest detail = service.detail("L1", "M1");

        assertEquals("L1", detail.getId());
        verify(approvalService).fillDisplay(pending);
    }
}
