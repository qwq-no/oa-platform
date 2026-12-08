package com.example.oa.business.kb.vo;

import lombok.Data;

/** 一条检索命中。{@code chunkId} 就是将来答案里的引用编号。 */
@Data
public class KbSearchItemVO {

    private Long chunkId;
    private Long docId;
    private String docTitle;
    private String headingPath;
    private double score;
    private String snippet;
}
