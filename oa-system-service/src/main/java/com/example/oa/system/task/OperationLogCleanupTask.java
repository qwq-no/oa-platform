package com.example.oa.system.task;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.oa.system.pojo.entity.OaOperationLog;
import com.example.oa.system.mapper.OaOperationLogMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 操作日志清理任务：每天凌晨 3 点，删除创建时间超过 180 天的日志。
 * <p>
 * 利用 oa_operation_log 按月的 RANGE 分区——DELETE 被自动裁剪到少数旧分区，
 * 配合 created_at 索引，删除高效且不阻塞业务。保留 180 天（约 6 个月）。
 */
@Slf4j
@Component
public class OperationLogCleanupTask {

    private static final DateTimeFormatter DB_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final int RETENTION_DAYS = 180;

    private final OaOperationLogMapper operationLogMapper;

    public OperationLogCleanupTask(OaOperationLogMapper operationLogMapper) {
        this.operationLogMapper = operationLogMapper;
    }

    @Scheduled(cron = "0 0 3 * * ?")
    public void cleanupExpiredLogs() {
        String cutoff = LocalDateTime.now().minusDays(RETENTION_DAYS).format(DB_DT);
        int deleted = operationLogMapper.delete(
                new QueryWrapper<OaOperationLog>()
                        .lt("created_at", cutoff));
        if (deleted > 0) {
            log.info("操作日志清理完成: 删除 {} 条超过 {} 天的日志", deleted, RETENTION_DAYS);
        }
    }
}
