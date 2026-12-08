package com.example.oa.business.kb.support;

/**
 * 拒答原因（B48）。落库到 {@code kb_ask_log.refuse_reason}，也是 SSE {@code done} 事件的字段。
 * <p>
 * 只有这四种：其它"没答案"的情况都必须归到其中之一，否则日志就失去统计意义。
 */
public enum RefusalReason {

    /** 召回 0 条，或判定后没有一条被保留——本批最常见的拒答 */
    NO_MATERIAL,

    /** 生成有正文，但引用一条都不合法（模型编了 id / 没标编号） */
    ALL_INVALID_CITATION,

    /** 模型自己说材料不足（非流式有 refused 字段，这是最可信的一种） */
    MODEL_REFUSED,

    /** 链路降级：判定/生成连续失败，宁可拒答也不返回无依据的内容 */
    DEGRADED
}
