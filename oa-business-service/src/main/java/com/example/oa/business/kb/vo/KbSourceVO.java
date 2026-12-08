package com.example.oa.business.kb.vo;

import lombok.Data;

/** 引用出处（B48）：{@code chunkId} 与答案里的 citations 一一对应，前端按它展开原文。 */
@Data
public class KbSourceVO {

    private Long chunkId;
    private Long docId;
    private String docTitle;
    private String headingPath;
    /** BM25 原始分（未归一化，只用于排序与展示） */
    private double score;
}
