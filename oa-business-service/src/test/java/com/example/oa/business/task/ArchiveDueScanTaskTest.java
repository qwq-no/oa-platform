package com.example.oa.business.task;

import com.example.oa.business.document.service.ArchiveService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** B65 定时任务：无发布人跳过、发布人取 admin 首个成员、异常自己吞掉不炸调度线程。 */
class ArchiveDueScanTaskTest {

    private ArchiveService archiveService;
    private AdminPublisher adminPublisher;
    private ArchiveDueScanTask task;

    @BeforeEach
    void setUp() {
        archiveService = mock(ArchiveService.class);
        adminPublisher = mock(AdminPublisher.class);
        task = new ArchiveDueScanTask(archiveService, adminPublisher);
    }

    @Test
    void 无管理员账号时跳过扫描() {
        when(adminPublisher.resolve()).thenReturn(null);

        task.scanDue();

        verify(archiveService, never()).scanDue(anyInt(), anyString());
    }

    @Test
    void 用管理员账号作为发布人扫九十天窗口() {
        when(adminPublisher.resolve()).thenReturn("u1");
        when(archiveService.scanDue(90, "u1")).thenReturn(body(1));

        task.scanDue();

        verify(archiveService).scanDue(90, "u1");
    }

    @Test
    void 扫描抛异常不冒到调度线程() {
        when(adminPublisher.resolve()).thenReturn("u1");
        when(archiveService.scanDue(eq(90), eq("u1"))).thenThrow(new RuntimeException("库挂了"));

        assertDoesNotThrow(() -> task.scanDue());
    }

    private static Map<String, Object> body(int notified) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("scanned", 1);
        m.put("notified", notified);
        m.put("fallback", 0);
        m.put("skipped", 0);
        m.put("unresolved", List.of());
        m.put("windowDays", 90);
        return m;
    }
}
