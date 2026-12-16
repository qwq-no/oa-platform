package com.example.oa.business.pojo.dto;

import lombok.Data;

import java.util.List;

@Data
public class NotificationPublishDTO {
    private String title;
    private String content;
    private String type;           // "notice" | "announcement"
    private String bizType;        // 业务关联类型："leave_approval" | "leave_result" | null
    private String bizId;          // 业务单 id（请假单 id）

    // 定向推送字段（仅 notice 使用）
    private String targetType;     // "all" | "specific"
    private String targetMode;     // "subordinates" | "departments"
    private List<String> targetUserIds;       // 选中的下属 userId 列表
    private List<String> targetDepartmentIds; // 选中的部门 ID 列表
    private String targetInfo;     // 前端拼接的目标描述
}
