package com.example.oa.business.kb.vo;

import lombok.AllArgsConstructor;
import lombok.Data;

/** 单篇上传导入的结果（B88）：前端拿它提示「导入 N 块」，也顺手回填列表。 */
@Data
@AllArgsConstructor
public class KbUploadResultVO {

    private Long docId;
    /** 落库用的稳定键（相对 data/kb 去掉 .md）。 */
    private String docKey;
    /** 本篇切分块数。 */
    private int chunks;
    /** 本次补上向量的块数；ai 服务不可用时为 0，检索自动退回 BM25。 */
    private int embedded;
}
