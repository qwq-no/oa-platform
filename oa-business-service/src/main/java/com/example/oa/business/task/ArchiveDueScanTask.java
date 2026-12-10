package com.example.oa.business.task;

import com.example.oa.business.document.service.ArchiveService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 档案到期自动提醒（B65）：每天 08:30 扫一次「90 天内到期」的已归档档案。
 * <p>
 * cron 可用 {@code oa.task.archive-due-cron} 覆盖（改配置需重启服务）。
 * 幂等靠 {@code doc_archive.notified_at}：发过的不再发，重复触发返回 {@code notified=0}。
 * 异常必须自己吞掉（只记 error），否则 Spring 会把这个任务从调度表里摘掉。
 */
@Slf4j
@Component
public class ArchiveDueScanTask {

    static final int DUE_DAYS = 90;

    private final ArchiveService archiveService;
    private final AdminPublisher adminPublisher;

    public ArchiveDueScanTask(ArchiveService archiveService, AdminPublisher adminPublisher) {
        this.archiveService = archiveService;
        this.adminPublisher = adminPublisher;
    }

    @Scheduled(cron = "${oa.task.archive-due-cron:0 30 8 * * ?}")
    public void scanDue() {
        try {
            String publisherId = adminPublisher.resolve();
            if (publisherId == null) {
                log.warn("档案到期扫描跳过：找不到 admin 账号作为发布人");
                return;
            }
            Map<String, Object> r = archiveService.scanDue(DUE_DAYS, publisherId);
            log.info("档案到期扫描完成: publisher={}, windowDays={}, scanned={}, notified={}, fallback={}, skipped={}",
                    publisherId, r.get("windowDays"), r.get("scanned"), r.get("notified"),
                    r.get("fallback"), r.get("skipped"));
        } catch (Exception e) {
            log.error("档案到期扫描失败: {}", e.getMessage(), e);
        }
    }
}
