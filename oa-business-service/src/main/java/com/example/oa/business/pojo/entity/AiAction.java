package com.example.oa.business.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * Agent 动作账本（B72）：一步动作一行。
 * <p>
 * {@code status} 取值见下方常量；{@code needs_human} 是独立状态——
 * 事实不足转人工，AI 不执行、也不给结论，单子原样留在审批页。
 */
@TableName("ai_action")
@Data
public class AiAction {

    public static final String PROPOSED = "proposed";
    public static final String RUNNING = "running";
    public static final String EXECUTED = "executed";
    public static final String FAILED = "failed";
    public static final String COMPENSATED = "compensated";
    public static final String EXPIRED = "expired";
    public static final String NEEDS_HUMAN = "needs_human";

    @TableId(type = IdType.ASSIGN_UUID)
    private String id;
    private String planId;
    private Integer planRevision;
    private Integer stepNo;
    private String userId;
    private String actionType;
    private String paramsJson;
    private String previewJson;
    private String sourceJson;
    private String rationale;
    private String beforeJson;
    private String afterJson;
    private String compensationJson;
    private String status;
    private String idempotencyKey;
    private String error;
    private String createdAt;
    private String executedAt;
}
