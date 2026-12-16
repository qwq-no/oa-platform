package com.example.oa.business.event;

import com.example.oa.business.feign.EmployeeFeignClient;
import com.example.oa.business.mapper.DomainEventMapper;
import com.example.oa.business.pojo.dto.EmployeeInternalDTO;
import com.example.oa.business.pojo.dto.NotificationPublishDTO;
import com.example.oa.business.pojo.entity.DomainEvent;
import com.example.oa.business.service.NotificationService;
import com.example.oa.common.result.Result;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** B61 事件消费：成功标 done + 发通知；失败标 failed + retry++，且异常不外抛。 */
class LeaveApprovedListenerTest {

    private DomainEventMapper domainEventMapper;
    private EmployeeFeignClient employeeFeignClient;
    private NotificationService notificationService;
    private LeaveApprovedListener listener;

    private final LeaveApprovedEvent event = new LeaveApprovedEvent("evt-1", "L1", "E1", "annual",
            "2026-12-01", "2026-12-05", 5.0, "M1");

    @BeforeEach
    void setUp() {
        domainEventMapper = mock(DomainEventMapper.class);
        employeeFeignClient = mock(EmployeeFeignClient.class);
        notificationService = mock(NotificationService.class);
        listener = new LeaveApprovedListener(domainEventMapper, employeeFeignClient, notificationService);
    }

    private DomainEvent storedEvent(int retry) {
        DomainEvent e = new DomainEvent();
        e.setId("evt-1");
        e.setEventType("leave.approved");
        e.setStatus("pending");
        e.setRetry(retry);
        return e;
    }

    private EmployeeInternalDTO employee(String userId) {
        EmployeeInternalDTO dto = new EmployeeInternalDTO();
        dto.setId("E1");
        dto.setUserId(userId);
        return dto;
    }

    @Test
    void success_marks_done_and_publishes_notification() {
        when(employeeFeignClient.getById("E1")).thenReturn(Result.success(employee("u-1")));
        when(domainEventMapper.selectById("evt-1")).thenReturn(storedEvent(0));

        listener.onLeaveApproved(event);

        ArgumentCaptor<NotificationPublishDTO> captor = ArgumentCaptor.forClass(NotificationPublishDTO.class);
        verify(notificationService).publish(eq("M1"), captor.capture());
        NotificationPublishDTO dto = captor.getValue();
        assertEquals("specific", dto.getTargetType());
        assertEquals("leave_result", dto.getBizType());
        assertEquals("L1", dto.getBizId());
        assertEquals(1, dto.getTargetUserIds().size());
        assertEquals("u-1", dto.getTargetUserIds().get(0));
        assertTrue(dto.getContent().contains("年假"), dto.getContent());
        assertTrue(dto.getContent().contains("共 5 天"), dto.getContent());

        ArgumentCaptor<DomainEvent> eventCaptor = ArgumentCaptor.forClass(DomainEvent.class);
        verify(domainEventMapper).updateById(eventCaptor.capture());
        assertEquals("done", eventCaptor.getValue().getStatus());
        assertNull(eventCaptor.getValue().getError());
        assertTrue(eventCaptor.getValue().getProcessedAt() != null);
    }

    @Test
    void failure_marks_failed_and_swallows_exception() {
        // 申请人账号不存在 → 消费抛异常
        when(employeeFeignClient.getById("E1")).thenReturn(Result.success(employee(null)));
        when(domainEventMapper.selectById("evt-1")).thenReturn(storedEvent(0));

        listener.onLeaveApproved(event); // 不应抛出

        ArgumentCaptor<DomainEvent> captor = ArgumentCaptor.forClass(DomainEvent.class);
        verify(domainEventMapper).updateById(captor.capture());
        assertEquals("failed", captor.getValue().getStatus());
        assertEquals(Integer.valueOf(1), captor.getValue().getRetry());
        assertTrue(captor.getValue().getError().contains("申请人账号不存在"));
        verify(notificationService, never()).publish(anyString(), any());
    }

    @Test
    void failure_from_notification_publish_increments_retry() {
        when(employeeFeignClient.getById("E1")).thenReturn(Result.success(employee("u-1")));
        when(domainEventMapper.selectById("evt-1")).thenReturn(storedEvent(2));
        org.mockito.Mockito.doThrow(new RuntimeException("通知服务不可用"))
                .when(notificationService).publish(anyString(), any());

        listener.onLeaveApproved(event);

        ArgumentCaptor<DomainEvent> captor = ArgumentCaptor.forClass(DomainEvent.class);
        verify(domainEventMapper).updateById(captor.capture());
        assertEquals("failed", captor.getValue().getStatus());
        assertEquals(Integer.valueOf(3), captor.getValue().getRetry());
    }

    @Test
    void content_renders_type_and_days() {
        Map<String, String> expected = Map.of("annual", "年假", "sick", "病假", "personal", "事假", "marriage", "婚假");
        for (Map.Entry<String, String> entry : expected.entrySet()) {
            LeaveApprovedEvent e = new LeaveApprovedEvent("x", "L", "E", entry.getKey(),
                    "2026-12-01", "2026-12-02", 2.0, "M");
            String content = LeaveApprovedListener.contentOf(e);
            assertTrue(content.contains(entry.getValue()), content);
            assertTrue(content.contains("共 2 天"), content);
        }
    }
}
