package com.example.oa.business.pojo.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 补卡状态迁移日志（attendance_makeup_log，B62）。每次状态变化一行，禁止绕过写了状态却不记账。
 */
@TableName("attendance_makeup_log")
@Data
public class AttendanceMakeupLog {
    @TableId
    private String id;
    private String makeupId;
    private String fromStatus;
    private String toStatus;
    private String operatorId;
    private String operatorRole;
    private String reason;
    private String createdAt;
}
