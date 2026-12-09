package com.example.oa.business.document.service;

import com.example.oa.business.document.event.DocumentGeneratedEvent;
import com.example.oa.business.mapper.DomainEventMapper;
import com.example.oa.business.pojo.entity.DomainEvent;
import com.example.oa.common.utils.TokenUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 生成事件落库（B63）：与 {@code domain_event} 同事务写 pending，提交后由监听器消费。
 * <p>
 * 与生成五步解耦：事件写失败只记 WARN，不影响已经生成好的文件（任务书 §七：不改生成链路）。
 */
@Slf4j
@Service
public class ArchiveLifecycleService {

    public static final String EVENT_GENERATED = "document.generated";

    private static final DateTimeFormatter DB_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final DomainEventMapper domainEventMapper;
    private final ApplicationEventPublisher eventPublisher;
    private final ObjectMapper objectMapper;

    public ArchiveLifecycleService(DomainEventMapper domainEventMapper,
                                   ApplicationEventPublisher eventPublisher,
                                   ObjectMapper objectMapper) {
        this.domainEventMapper = domainEventMapper;
        this.eventPublisher = eventPublisher;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public void emitGenerated(Long fileId, Long templateId, String generatedBy,
                              Boolean verifyValid, String signerId, String certFingerprint) {
        String eventId = TokenUtil.newUuid();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("fileId", fileId);
        payload.put("templateId", templateId);
        payload.put("generatedBy", generatedBy);
        payload.put("verifyValid", verifyValid);
        payload.put("signerId", signerId);
        payload.put("certFingerprint", certFingerprint);

        DomainEvent event = new DomainEvent();
        event.setId(eventId);
        event.setEventType(EVENT_GENERATED);
        event.setPayload(toJson(payload));
        event.setStatus("pending");
        event.setRetry(0);
        event.setCreatedAt(LocalDateTime.now().format(DB_DT));
        domainEventMapper.insert(event);

        // AFTER_COMMIT 消费：事务回滚则事件行一起消失，不会出现"没生成却归档"
        eventPublisher.publishEvent(new DocumentGeneratedEvent(eventId, fileId, templateId,
                generatedBy, verifyValid, signerId, certFingerprint));
    }

    private String toJson(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            log.warn("生成事件载荷序列化失败，降级为最小载荷: {}", e.getMessage());
            return "{\"fileId\":" + payload.get("fileId") + "}";
        }
    }
}
