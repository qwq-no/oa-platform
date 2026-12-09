package com.example.oa.business.service.impl;

import com.example.oa.business.event.LeaveApprovedEvent;
import com.example.oa.business.mapper.DomainEventMapper;
import com.example.oa.business.mapper.LeaveStatusLogMapper;
import com.example.oa.business.pojo.entity.DomainEvent;
import com.example.oa.business.pojo.entity.LeaveRequest;
import com.example.oa.business.pojo.entity.LeaveStatusLog;
import com.example.oa.business.service.LeaveLifecycleService;
import com.example.oa.common.utils.TokenUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@Service
public class LeaveLifecycleServiceImpl implements LeaveLifecycleService {

    public static final String EVENT_APPROVED = "leave.approved";

    private static final DateTimeFormatter DB_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final LeaveStatusLogMapper leaveStatusLogMapper;
    private final DomainEventMapper domainEventMapper;
    private final ApplicationEventPublisher eventPublisher;
    private final ObjectMapper objectMapper;

    public LeaveLifecycleServiceImpl(LeaveStatusLogMapper leaveStatusLogMapper,
                                     DomainEventMapper domainEventMapper,
                                     ApplicationEventPublisher eventPublisher,
                                     ObjectMapper objectMapper) {
        this.leaveStatusLogMapper = leaveStatusLogMapper;
        this.domainEventMapper = domainEventMapper;
        this.eventPublisher = eventPublisher;
        this.objectMapper = objectMapper;
    }

    @Override
    public void log(String leaveId, String fromStatus, String toStatus,
                    String operatorId, String operatorRole, String reason) {
        LeaveStatusLog statusLog = new LeaveStatusLog();
        statusLog.setId(TokenUtil.newUuid());
        statusLog.setLeaveId(leaveId);
        statusLog.setFromStatus(fromStatus);
        statusLog.setToStatus(toStatus);
        statusLog.setOperatorId(operatorId);
        statusLog.setOperatorRole(operatorRole);
        statusLog.setReason(truncate(reason, 500));
        statusLog.setCreatedAt(LocalDateTime.now().format(DB_DT));
        leaveStatusLogMapper.insert(statusLog);
    }

    @Override
    public void emitApproved(LeaveRequest leave, String approverId) {
        String eventId = TokenUtil.newUuid();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("leaveId", leave.getId());
        payload.put("employeeId", leave.getEmployeeId());
        payload.put("leaveType", leave.getLeaveType());
        payload.put("days", leave.getDurationDays());
        payload.put("startDate", leave.getStartDate());
        payload.put("endDate", leave.getEndDate());
        payload.put("approverId", approverId);

        DomainEvent event = new DomainEvent();
        event.setId(eventId);
        event.setEventType(EVENT_APPROVED);
        event.setPayload(toJson(payload));
        event.setStatus("pending");
        event.setRetry(0);
        event.setCreatedAt(LocalDateTime.now().format(DB_DT));
        domainEventMapper.insert(event);

        // AFTER_COMMIT 消费：审批事务失败则事件行一起回滚，不会出现"没批成功却发了通知"
        eventPublisher.publishEvent(new LeaveApprovedEvent(eventId, leave.getId(), leave.getEmployeeId(),
                leave.getLeaveType(), leave.getStartDate(), leave.getEndDate(), leave.getDurationDays(),
                approverId));
    }

    private String toJson(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            log.warn("事件载荷序列化失败，降级为最小载荷: {}", e.getMessage());
            return "{\"leaveId\":\"" + payload.get("leaveId") + "\"}";
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
