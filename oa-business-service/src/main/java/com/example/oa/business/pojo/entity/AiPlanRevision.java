package com.example.oa.business.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** Agent 方案历史版本（B72）：每改一次方案存一版，旧步保留便于追溯。 */
@TableName("ai_plan_revision")
@Data
public class AiPlanRevision {

    public static final String EDITED_BY_AI = "ai";
    public static final String EDITED_BY_USER = "user";

    @TableId(type = IdType.ASSIGN_UUID)
    private String id;
    private String planId;
    private Integer revision;
    private String stepsJson;
    private String editedBy;
    private String createdAt;
}
