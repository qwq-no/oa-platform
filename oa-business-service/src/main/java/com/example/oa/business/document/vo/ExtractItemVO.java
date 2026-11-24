package com.example.oa.business.document.vo;

import lombok.Data;

/** 校对台的一行：字段、当前值、原文出处。 */
@Data
public class ExtractItemVO {

    private String fieldKey;
    private String label;
    private String quote;
    private String status;

    private Integer page;
    private Integer t;
    private Integer r;
    private Integer c;
    private Integer span;
    private Integer rowSpan;

    private Double confidence;
    private String matchType;
    /** RULE_BASED / LLM_ASSISTED，逐字段标识来源 */
    private String extractionMode;
    private String rejectReason;
    /** 人工改过值 */
    private Boolean edited;
}
