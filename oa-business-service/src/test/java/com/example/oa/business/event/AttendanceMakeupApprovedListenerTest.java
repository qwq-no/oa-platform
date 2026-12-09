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

/** B62 事件消费：成功标 done + 发通知；失败标 failed + retry++，且异常不外抛。 */
class AttendanceMakeupApprovedListenerTest {

    private DomainEventMapper domainEventMapper;
    private EmployeeFeignClient employeeFeignClient;
    private NotificationService notificationService;
    private AttendanceMakeupApprovedListener listener;

    private final AttendanceMakeupApprovedEvent event = new AttendanceMakeupApprovedEvent("evt-1", "M1", "E1",
            "2026-11-12", "check_in", "M9");

    @BeforeEach
    void setUp() {
        domainEventMapper = mock(DomainEventMapper.class);
        employeeFeignClient = mock(EmployeeFeignClient.class);
        notificationService = mock(NotificationService.class);
        listener = new AttendanceMakeupApprovedListener(domainEventMapper, employeeFeignClient, notificationService);
    }

    private DomainEvent storedEvent(int retry) {
        DomainEvent e = new DomainEvent();
        e.setId("evt-1");
        e.setEventType("attendance.makeup.approved");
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

        listener.onMakeupApproved(event);

        ArgumentCaptor<NotificationPublishDTO> captor = ArgumentCaptor.forClass(NotificationPublishDTO.class);
        verify(notificationService).publish(eq("M9"), captor.capture());
        NotificationPublishDTO dto = captor.getValue();
        assertEquals("specific", dto.getTargetType());
        assertEquals(1, dto.getTargetUserIds().size());
        assertEquals("u-1", dto.getTargetUserIds().get(0));
        assertTrue(dto.getContent().contains("11 月 12 日签到补卡已通过"), dto.getContent());

        ArgumentCaptor<DomainEvent> eventCaptor = ArgumentCaptor.forClass(DomainEvent.class);
        verify(domainEventMapper).updateById(eventCaptor.capture());
        assertEquals("done", eventCaptor.getValue().getStatus());
        assertNull(eventCaptor.getValue().getError());
    }

    @Test
    void failure_marks_failed_and_swallows_exception() {
        when(employeeFeignClient.getById("E1")).thenReturn(Result.success(employee(null)));
        when(domainEventMapper.selectById("evt-1")).thenReturn(storedEvent(1));

        listener.onMakeupApproved(event);

        ArgumentCaptor<DomainEvent> captor = ArgumentCaptor.forClass(DomainEvent.class);
        verify(domainEventMapper).updateById(captor.capture());
        assertEquals("failed", captor.getValue().getStatus());
        assertEquals(Integer.valueOf(2), captor.getValue().getRetry());
        assertTrue(captor.getValue().getError().contains("申请人账号不存在"));
        verify(notificationService, never()).publish(anyString(), any());
    }

    @Test
    void content_labels_check_out() {
        AttendanceMakeupApprovedEvent e = new AttendanceMakeupApprovedEvent("x", "M", "E",
                "2026-11-03", "check_out", "M9");
        assertTrue(AttendanceMakeupApprovedListener.contentOf(e).contains("11 月 3 日签退补卡已通过"));
    }
}
