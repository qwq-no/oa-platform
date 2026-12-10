package com.example.oa.business.task;

import com.example.oa.business.pojo.dto.AttendanceMakeupScanDTO;
import com.example.oa.business.service.AttendanceMakeupService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.YearMonth;
import java.util.Map;

/**
 * 补卡月扫（B65）：每月 1 日 09:00 扫<b>上月</b>缺卡并发提醒。
 * <p>
 * cron 可用 {@code oa.task.makeup-scan-cron} 覆盖（改配置需重启服务）。
 * 幂等由 {@code scan} 自身保证（同月同用户只发一条提醒），重复触发 {@code reminders=0}。
 */
@Slf4j
@Component
public class AttendanceMakeupScanTask {

    private final AttendanceMakeupService makeupService;
    private final AdminPublisher adminPublisher;

    public AttendanceMakeupScanTask(AttendanceMakeupService makeupService, AdminPublisher adminPublisher) {
        this.makeupService = makeupService;
        this.adminPublisher = adminPublisher;
    }

    @Scheduled(cron = "${oa.task.makeup-scan-cron:0 0 9 1 * ?}")
    public void scanLastMonth() {
        try {
            String publisherId = adminPublisher.resolve();
            if (publisherId == null) {
                log.warn("补卡月扫跳过：找不到 admin 账号作为发布人");
                return;
            }
            AttendanceMakeupScanDTO dto = new AttendanceMakeupScanDTO();
            dto.setMonth(YearMonth.now().minusMonths(1).toString());
            Map<String, Object> r = makeupService.scan(dto, publisherId);
            log.info("补卡月扫完成: month={}, publisher={}, scanned={}, withGap={}, reminders={}, totalGapDays={}",
                    r.get("month"), publisherId, r.get("scanned"), r.get("withGap"),
                    r.get("reminders"), r.get("totalGapDays"));
        } catch (Exception e) {
            log.error("补卡月扫失败: {}", e.getMessage(), e);
        }
    }
}
