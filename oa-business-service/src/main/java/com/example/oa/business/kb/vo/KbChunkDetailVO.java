package com.example.oa.business.kb.vo;

import lombok.Data;

/** 单块原文（B49 的来源卡片展开）：前端点引用编号 → 看这一段的完整正文与出处。 */
@Data
public class KbChunkDetailVO {

    private Long chunkId;
    private Long docId;
    private String docTitle;
    private String headingPath;
    private String content;
}
