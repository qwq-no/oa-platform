package com.example.oa.business.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 业务操作日志 — 记录关键业务写操作（谁/何时/做了什么）。
 * <p>
 * 仅记录"摘要动作"，不记录字段级前后值，避免日志量过大。
 * 表按月 RANGE 分区，保留 180 天，由定时任务清理。
 */
@Data
@TableName("oa_operation_log")
public class OaOperationLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String userId;

    private String userName;

    private String module;

    private String action;

    private String businessId;

    private String detail;

    private String ip;

    private String createdAt;
}
