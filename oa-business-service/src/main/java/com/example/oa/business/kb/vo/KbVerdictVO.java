package com.example.oa.business.kb.vo;

import lombok.Data;

/** 判定结果（B48 的 verdict 事件）。 */
@Data
public class KbVerdictVO {

    private Long chunkId;
    private boolean relevant;
    private double score;
    private String reason;
}
