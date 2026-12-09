package com.example.oa.business.document.event;

import com.example.oa.business.document.service.ArchiveService;
import com.example.oa.business.mapper.DomainEventMapper;
import com.example.oa.business.pojo.entity.DomainEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** B63 生成事件消费：成功标 done；失败标 failed 且不影响生成结果；无事件行不炸。 */
class DocumentGeneratedListenerTest {

    private DomainEventMapper domainEventMapper;
    private ArchiveService archiveService;
    private DocumentGeneratedListener listener;

    @BeforeEach
    void setUp() {
        domainEventMapper = mock(DomainEventMapper.class);
        archiveService = mock(ArchiveService.class);
        listener = new DocumentGeneratedListener(domainEventMapper, archiveService);
    }

    @Test
    void 消费成功标记done() {
        DomainEvent stored = new DomainEvent();
        stored.setId("e1");
        stored.setStatus("pending");
        stored.setRetry(0);
        when(domainEventMapper.selectById("e1")).thenReturn(stored);

        listener.onGenerated(event("e1"));

        assertEquals("done", stored.getStatus());
        verify(domainEventMapper).updateById(stored);
    }

    @Test
    void 归档失败标记failed且不抛出() {
        DomainEvent stored = new DomainEvent();
        stored.setId("e2");
        stored.setStatus("pending");
        stored.setRetry(0);
        when(domainEventMapper.selectById("e2")).thenReturn(stored);
        when(archiveService.archiveGenerated(any()))
                .thenThrow(new com.example.oa.common.exception.BusinessException("归档坏了"));

        assertDoesNotThrow(() -> listener.onGenerated(event("e2")));

        assertEquals("failed", stored.getStatus());
        assertEquals(1, stored.getRetry());
        assertEquals("归档坏了", stored.getError());
    }

    @Test
    void 事件行不存在时不空指针() {
        when(archiveService.archiveGenerated(any()))
                .thenThrow(new com.example.oa.common.exception.BusinessException("坏了"));

        assertDoesNotThrow(() -> listener.onGenerated(event("missing")));

        verify(domainEventMapper, never()).updateById(any(DomainEvent.class));
    }

    private static DocumentGeneratedEvent event(String id) {
        return new DocumentGeneratedEvent(id, 100L, 18L, "EMP0001", true, "u1", "fp");
    }
}
