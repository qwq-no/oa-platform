package com.example.oa.business.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.oa.business.feign.DepartmentFeignClient;
import com.example.oa.business.feign.EmployeeFeignClient;
import com.example.oa.business.mapper.LeaveRequestMapper;
import com.example.oa.business.pojo.dto.EmployeeInternalDTO;
import com.example.oa.business.pojo.dto.LeaveApplyDTO;
import com.example.oa.business.pojo.dto.LeaveApproveDTO;
import com.example.oa.business.pojo.entity.LeaveBalance;
import com.example.oa.business.pojo.entity.LeaveRequest;
import com.example.oa.business.service.LeaveBalanceService;
import com.example.oa.business.service.LeaveLifecycleService;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.exception.PermissionDeniedException;
import com.example.oa.common.result.Result;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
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
    private LeaveServiceImpl service;

    @BeforeEach
    void setUp() {
        mapper = mock(LeaveRequestMapper.class);
        employeeFeignClient = mock(EmployeeFeignClient.class);
        departmentFeignClient = mock(DepartmentFeignClient.class);
        balanceService = mock(LeaveBalanceService.class);
        lifecycleService = mock(LeaveLifecycleService.class);
        service = new LeaveServiceImpl(mapper, employeeFeignClient, departmentFeignClient,
                balanceService, lifecycleService);

        EmployeeInternalDTO self = new EmployeeInternalDTO();
        self.setId("E1");
        self.setDepartmentId("d10");
        when(employeeFeignClient.getById("E1")).thenReturn(Result.success(self));
        when(employeeFeignClient.getDirectSubordinateIds("M1")).thenReturn(Result.success(List.of("E1")));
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
    }

    @Test
    void approve_reject_does_not_touch_balance_or_event() {
        when(mapper.selectById("L1")).thenReturn(leave("L1", "annual", "2026-12-01", "2026-12-05", "pending", 5));
        when(mapper.transitionApproval("L1", "pending", "rejected", "M1", "ok")).thenReturn(1);

        service.approve("L1", "M1", "manager", approveDto(false));

        verify(balanceService, never()).deduct(anyString(), anyString(), anyInt(), any());
        verify(lifecycleService, never()).emitApproved(any(), anyString());
        verify(lifecycleService).log("L1", "pending", "rejected", "M1", "manager", "ok");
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
}
