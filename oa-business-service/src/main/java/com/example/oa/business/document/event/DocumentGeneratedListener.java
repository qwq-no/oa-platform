package com.example.oa.business.document.event;

import com.example.oa.business.document.service.ArchiveService;
import com.example.oa.business.mapper.DomainEventMapper;
import com.example.oa.business.pojo.entity.DomainEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 生成事件消费者（B63）：AFTER_COMMIT 登记档案。
 * <p>
 * 归档是**副产品**：失败只把事件标 failed（可 rebuild 补登记），绝不把已经生成好的结果打回去。
 */
@Slf4j
@Component
public class DocumentGeneratedListener {

    private static final DateTimeFormatter DB_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final int MAX_ERROR = 500;

    private final DomainEventMapper domainEventMapper;
    private final ArchiveService archiveService;

    public DocumentGeneratedListener(DomainEventMapper domainEventMapper, ArchiveService archiveService) {
        this.domainEventMapper = domainEventMapper;
        this.archiveService = archiveService;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onGenerated(DocumentGeneratedEvent event) {
        try {
            archiveService.archiveGenerated(event);
            markDone(event.eventId());
            log.info("document.generated 已消费: eventId={}, fileId={}", event.eventId(), event.fileId());
        } catch (Exception e) {
            markFailed(event.eventId(), e);
            log.warn("document.generated 消费失败（不影响生成）: eventId={}, fileId={}, msg={}",
                    event.eventId(), event.fileId(), e.getMessage());
        }
    }

    private void markDone(String eventId) {
        DomainEvent stored = eventId == null ? null : domainEventMapper.selectById(eventId);
        if (stored == null) {
            log.warn("事件行不存在，跳过标记 done: eventId={}", eventId);
            return;
        }
        stored.setStatus("done");
        stored.setError(null);
        stored.setProcessedAt(LocalDateTime.now().format(DB_DT));
        domainEventMapper.updateById(stored);
    }

    private void markFailed(String eventId, Exception cause) {
        try {
            DomainEvent stored = eventId == null ? null : domainEventMapper.selectById(eventId);
            if (stored == null) {
                return;
            }
            String msg = cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
            stored.setStatus("failed");
            stored.setError(msg.length() <= MAX_ERROR ? msg : msg.substring(0, MAX_ERROR));
            stored.setRetry(stored.getRetry() == null ? 1 : stored.getRetry() + 1);
            stored.setProcessedAt(LocalDateTime.now().format(DB_DT));
            domainEventMapper.updateById(stored);
        } catch (Exception e) {
            log.warn("标记事件 failed 也失败: eventId={}, msg={}", eventId, e.getMessage());
        }
    }
}
