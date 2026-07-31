package com.example.oa.system.task;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.oa.system.mapper.DepartmentMapper;
import com.example.oa.system.pojo.entity.SysDepartment;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 部门清理任务：每天凌晨 3 点，物理删除 status=-1 且 deleted_at 超过 30 天的记录。
 */
@Slf4j
@Component
public class DepartmentCleanupTask {

    private static final DateTimeFormatter DB_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final DepartmentMapper departmentMapper;

    public DepartmentCleanupTask(DepartmentMapper departmentMapper) {
        this.departmentMapper = departmentMapper;
    }

    @Scheduled(cron = "0 0 3 * * ?")
    public void cleanupDeletedDepartments() {
        String thirtyDaysAgo = LocalDateTime.now().minusDays(30).format(DB_DT);

        List<SysDepartment> expired = departmentMapper.selectList(
                new QueryWrapper<SysDepartment>()
                        .eq("status", -1)
                        .lt("deleted_at", thirtyDaysAgo));

        if (expired.isEmpty()) return;

        for (SysDepartment dept : expired) {
            departmentMapper.deleteById(dept.getId());
        }

        log.info("部门清理任务完成: 物理删除 {} 条过期记录", expired.size());
    }
}
