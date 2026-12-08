package com.example.oa.business.kb.vo;

import lombok.Data;

/** 召回轨迹（B48 的 trace 事件 / 落库 candidates 用同一份数据）。 */
@Data
public class KbTraceItemVO {

    private Long chunkId;
    private double bm25Score;
    /** 1 起，按 BM25 分数降序 */
    private int rank;
    /** 判定后是否保留（进了生成材料） */
    private boolean kept;
    /** 保留/丢弃理由：判定给的理由，或阈值以下的分数说明 */
    private String reason;
}
