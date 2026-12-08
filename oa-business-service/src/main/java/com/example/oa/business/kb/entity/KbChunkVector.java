package com.example.oa.business.kb.entity;

import lombok.Data;

/** 向量列（B49）：检索只需要 id + 向量 + 版本，别把整行块读出来。 */
@Data
public class KbChunkVector {

    private Long id;
    /** float32 小端，512×4 字节 */
    private byte[] embedding;
    private String embedVersion;
}
