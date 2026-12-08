package com.example.oa.business.kb.support;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 模式解析（B49）：大小写/口语写法都认，认不出按默认值走而不是 400。 */
class RetrievalModeTest {

    @Test
    void 标准写法与大小写都认() {
        assertEquals(RetrievalMode.BM25, RetrievalMode.parse("bm25", RetrievalMode.HYBRID));
        assertEquals(RetrievalMode.VECTOR, RetrievalMode.parse("VECTOR", RetrievalMode.BM25));
        assertEquals(RetrievalMode.HYBRID, RetrievalMode.parse("Hybrid", RetrievalMode.BM25));
    }

    @Test
    void 口语写法按关键词归类() {
        assertEquals(RetrievalMode.HYBRID, RetrievalMode.parse("bm25+vector", RetrievalMode.BM25));
        assertEquals(RetrievalMode.VECTOR, RetrievalMode.parse("embed", RetrievalMode.BM25));
        assertEquals(RetrievalMode.BM25, RetrievalMode.parse("lexical", RetrievalMode.HYBRID));
        assertEquals(RetrievalMode.HYBRID, RetrievalMode.parse("rrf", RetrievalMode.VECTOR));
    }

    @Test
    void 空值与乱写回落到默认值() {
        assertEquals(RetrievalMode.VECTOR, RetrievalMode.parse(null, RetrievalMode.VECTOR));
        assertEquals(RetrievalMode.VECTOR, RetrievalMode.parse("  ", RetrievalMode.VECTOR));
        assertEquals(RetrievalMode.VECTOR, RetrievalMode.parse("whatever", RetrievalMode.VECTOR));
    }
}
