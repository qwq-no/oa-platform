package com.example.oa.business.pojo.vo;

import lombok.Data;

import java.util.Map;

/** B72：方案里的一步（动作账本 + 原文 + 事实）。 */
@Data
public class ActStepVO {
    private String actionId;
    private Integer no;
    private String actionType;
    private String status;
    /** 一句话摘要（预览用）。 */
    private String summary;
    /** 为什么这么建议：只引用客观事实，禁止对人做判断。 */
    private String rationale;
    private Map<String, Object> params;
    private Map<String, Object> preview;
    /** 原文快照：reason 全文 + facts + 申请人/部门/天数。 */
    private Map<String, Object> source;
    private Object before;
    private Object after;
    private Object compensation;
    private String error;
}
