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
    /**
     * B59：数据出处（如 {@code semantic/approval-chain?employeeNo=EMP9006&days=5}）。
     * 实例型答案没有 chunk，用它在 {@code sources} 里标明"这段来自语义层查询"。
     */
    private String dataPath;
}
