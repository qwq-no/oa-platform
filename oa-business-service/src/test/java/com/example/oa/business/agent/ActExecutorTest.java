package com.example.oa.business.agent;

import com.example.oa.business.mapper.LeaveRequestMapper;
import com.example.oa.business.pojo.dto.LeaveApproveDTO;
import com.example.oa.business.pojo.dto.NotificationPublishDTO;
import com.example.oa.business.pojo.entity.AiAction;
import com.example.oa.business.pojo.entity.LeaveRequest;
import com.example.oa.business.service.LeaveService;
import com.example.oa.business.service.NotificationService;
import com.example.oa.business.semantic.support.Json;
import com.example.oa.common.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** B72：执行一步动作——只调现有 Service 方法，账本 before/after 正确。 */
class ActExecutorTest {

    private LeaveService leaveService;
    private NotificationService notificationService;
    private LeaveRequestMapper leaveRequestMapper;
    private ActExecutor executor;

    @BeforeEach
    void setUp() {
        leaveService = mock(LeaveService.class);
        notificationService = mock(NotificationService.class);
        leaveRequestMapper = mock(LeaveRequestMapper.class);
        executor = new ActExecutor(leaveService, notificationService, leaveRequestMapper);
    }

    private AiAction action(String type, Map<String, Object> params) {
        AiAction action = new AiAction();
        action.setId("A1");
        action.setActionType(type);
        action.setParamsJson(Json.write(params));
        return action;
    }

    private LeaveRequest leave(String id, String employeeId, String status) {
        LeaveRequest leave = new LeaveRequest();
        leave.setId(id);
        leave.setEmployeeId(employeeId);
        leave.setLeaveType("annual");
        leave.setStartDate("2026-09-20");
        leave.setEndDate("2026-09-21");
        leave.setDurationDays(2.0);
        leave.setStatus(status);
        return leave;
    }

    @Test
    void leave_apply_calls_service_and_returns_compensation() {
        when(leaveService.apply(eq("e5"), any())).thenReturn("L9");
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("leaveType", "annual");
        params.put("startDate", "2027-12-01");
        params.put("endDate", "2027-12-02");
        params.put("reason", "家中有事");

        ActExecutor.Outcome outcome = executor.execute(action(ActionRegistry.LEAVE_APPLY, params), "e5", "employee");

        assertEquals("L9", outcome.after().get("leaveId"));
        assertEquals("pending", outcome.after().get("status"));
        assertEquals(ActionRegistry.LEAVE_CANCEL, outcome.compensation().get("action"));
        assertEquals("L9", outcome.compensation().get("leaveId"));
        assertNull(outcome.before());
    }

    @Test
    void leave_cancel_keeps_before_snapshot() {
        when(leaveRequestMapper.selectById("L1")).thenReturn(leave("L1", "e5", "pending"));
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("leaveId", "L1");
        params.put("reason", "不请了");

        ActExecutor.Outcome outcome = executor.execute(action(ActionRegistry.LEAVE_CANCEL, params), "e5", "employee");

        verify(leaveService).cancel("L1", "e5", "employee", "不请了");
        assertEquals("pending", outcome.before().get("status"));
        assertEquals("cancelled", outcome.after().get("status"));
        assertNull(outcome.compensation());
    }

    @Test
    void approval_batch_keeps_success_when_one_item_fails() {
        when(leaveRequestMapper.selectById("L1")).thenReturn(leave("L1", "e1", "pending"));
        when(leaveRequestMapper.selectById("L2")).thenReturn(leave("L2", "e2", "pending"));
        doThrow(new BusinessException("该申请已处理"))
                .when(leaveService).approve(eq("L2"), anyString(), anyString(), any(LeaveApproveDTO.class));
        List<Map<String, Object>> items = List.of(
                Map.of("leaveId", "L1", "decision", "approve", "comment", "余额够"),
                Map.of("leaveId", "L2", "decision", "reject", "comment", "余额不足"));

        ActExecutor.Outcome outcome = executor.execute(
                action(ActionRegistry.APPROVAL_BATCH, Map.of("items", items)), "e5", "manager");

        assertEquals(1, outcome.after().get("succeeded"));
        assertEquals(1, outcome.after().get("failed"));
        assertEquals(2, ((List<?>) outcome.after().get("items")).size());
    }

    @Test
    void approval_batch_all_failed_throws() {
        when(leaveRequestMapper.selectById("L1")).thenReturn(leave("L1", "e1", "pending"));
        doThrow(new BusinessException("该申请已处理"))
                .when(leaveService).approve(eq("L1"), anyString(), anyString(), any(LeaveApproveDTO.class));
        List<Map<String, Object>> items = List.of(Map.of("leaveId", "L1", "decision", "reject"));

        BusinessException e = assertThrows(BusinessException.class, () -> executor.execute(
                action(ActionRegistry.APPROVAL_BATCH, Map.of("items", items)), "e5", "manager"));
        assertTrue(e.getMsg().contains("全部失败"));
    }

    @Test
    void notice_publish_reports_notification_id_and_delete_compensation() {
        when(notificationService.publish(eq("e5"), any(NotificationPublishDTO.class))).thenReturn("n1");
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("title", "放假通知");
        params.put("content", "周五下午放假");
        params.put("targetType", "specific");
        params.put("userIds", List.of("u5", "u6"));

        ActExecutor.Outcome outcome = executor.execute(action(ActionRegistry.NOTICE_PUBLISH, params), "e5", "manager");

        assertEquals("n1", outcome.after().get("notificationId"));
        assertEquals(2, outcome.after().get("recipients"));
        assertEquals("deleteNotification", outcome.compensation().get("action"));
        ArgumentCaptor<NotificationPublishDTO> captor = ArgumentCaptor.forClass(NotificationPublishDTO.class);
        verify(notificationService).publish(eq("e5"), captor.capture());
        assertEquals("notice", captor.getValue().getType());
        assertEquals(List.of("u5", "u6"), captor.getValue().getTargetUserIds());
    }

    @Test
    void unknown_action_is_rejected_at_execution() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> executor.execute(action("sql.exec", Map.of()), "e5", "manager"));
        assertTrue(e.getMsg().contains("不支持的动作"));
    }
}
