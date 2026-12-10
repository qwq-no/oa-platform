package com.example.oa.business.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * Agent 执行计划（B72，迁移 35）。
 * <p>
 * 一次目标一个计划：{@code steps_json} 是给人看的步骤数组，
 * 真正的动作账本在 {@code ai_action}（每步一行，含 before/after 快照）。
 */
@TableName("ai_plan")
@Data
public class AiPlan {

    public static final String PROPOSED = "proposed";
    public static final String AUTHORIZED = "authorized";
    public static final String RUNNING = "running";
    public static final String DONE = "done";
    public static final String CANCELLED = "cancelled";
    public static final String EXPIRED = "expired";

    @TableId(type = IdType.ASSIGN_UUID)
    private String id;
    private String userId;
    private String goal;
    private String stepsJson;
    private Integer currentStep;
    private Integer revision;
    private String status;
    private String authorizeToken;
    private String authorizedAt;
    private String executedAt;
    private String expiresAt;
    private String createdAt;
    private String updatedAt;
}
