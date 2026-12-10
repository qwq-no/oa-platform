package com.example.oa.common.dto;

import lombok.Data;

import java.util.Map;

/** B72：一步动作的修订（对话式与页面直改共用同构 patch）。 */
@Data
public class AiActPatch {
    private Integer stepNo;
    /** 动作类型；为空表示只改参数/原因，不改类型。 */
    private String action;
    private Map<String, Object> params;
    /** 新的原因文本（用户原话或模型给出的替换文本）。 */
    private String rationale;
}
