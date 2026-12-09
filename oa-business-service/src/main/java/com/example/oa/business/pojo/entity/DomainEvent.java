package com.example.oa.business.pojo.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 领域事件（domain_event，B61）。审批事务内落 pending，AFTER_COMMIT 消费者改成 done / failed。
 */
@TableName("domain_event")
@Data
public class DomainEvent {
    @TableId
    private String id;
    private String eventType;
    private String payload;
    private String status;
    private Integer retry;
    private String error;
    private String createdAt;
    private String processedAt;
}
