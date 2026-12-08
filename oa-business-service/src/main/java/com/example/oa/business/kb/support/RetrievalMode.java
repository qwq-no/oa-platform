package com.example.oa.business.kb.support;

import java.util.Locale;

/**
 * 检索模式（B49 消融四组的 A/B/C 三组用得上）。
 * <p>
 * 也考虑过只建一个 {@code hybrid} 模式、消融靠启动参数切换，但那要重启服务重导向量；
 * 入参带模式既省事又让消融脚本一条命令跑完四组。
 */
public enum RetrievalMode {

    /** 纯词法 BM25（B47 基线） */
    BM25,
    /** 纯语义（ONNX embedding 余弦） */
    VECTOR,
    /** RRF 融合两路（默认） */
    HYBRID;

    /** 认不出来按默认值走，不因为一个拼错的入参把检索打成 400。 */
    public static RetrievalMode parse(String raw, RetrievalMode fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        for (RetrievalMode mode : values()) {
            if (mode.name().equalsIgnoreCase(raw.trim())) {
                return mode;
            }
        }
        // 兼容 "bm25+vector" 这类口语写法：两路都提到 = 融合，不是取其中一路
        String normalized = raw.toLowerCase(Locale.ROOT);
        boolean mentionsLexical = normalized.contains("bm25") || normalized.contains("lexical");
        boolean mentionsVector = normalized.contains("vector") || normalized.contains("embed");
        if (normalized.contains("hybrid") || normalized.contains("rrf")
                || (mentionsLexical && mentionsVector)) {
            return HYBRID;
        }
        if (mentionsVector) {
            return VECTOR;
        }
        if (mentionsLexical) {
            return BM25;
        }
        return fallback;
    }
}
