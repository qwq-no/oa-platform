package com.example.oa.business.pojo.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 请假状态迁移日志（leave_status_log，B61）。每次状态变化一行，禁止绕过写了状态却不记账。
 */
@TableName("leave_status_log")
@Data
public class LeaveStatusLog {
    @TableId
    private String id;
    private String leaveId;
    private String fromStatus;
    private String toStatus;
    private String operatorId;
    private String operatorRole;
    private String reason;
    private String createdAt;
}
