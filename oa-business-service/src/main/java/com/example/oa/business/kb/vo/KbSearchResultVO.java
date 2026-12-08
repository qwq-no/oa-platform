package com.example.oa.business.kb.vo;

import lombok.Data;

import java.util.List;

/**
 * 检索出参（B49 起带模式与降级标记）。
 * <p>
 * {@code vectorUsed=false} 时这个结果就是纯 BM25 的：ai-service 没起、模型没下、
 * 向量还没补，都会走到这里。**不报错**是刻意的——检索降级是正常状态，不是故障。
 */
@Data
public class KbSearchResultVO {

    private List<KbSearchItemVO> items;
    /** 实际生效的模式：bm25 / vector / hybrid（请求 hybrid 但向量不可用时会回落成 bm25）。 */
    private String mode;
    /** 本次是否真的用上了向量那一路。 */
    private boolean vectorUsed;
    /** 为什么没用上向量（给排查与消融复跑看，正常时 null）。 */
    private String warning;
}
