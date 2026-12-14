package com.example.oa.business.kb.vo;

import lombok.AllArgsConstructor;
import lombok.Data;

/** 索引重建结果（B88）：让运维能一眼看出索引和库里是不是一个数。 */
@Data
@AllArgsConstructor
public class KbRebuildVO {

    /** 索引里现在的块数（= kb_chunk 里 deleted=0 的行数）。 */
    private int indexedChunks;
    /** 其中带同版本向量的块数；ai 服务没起过就是 0。 */
    private int vectorCount;
}
