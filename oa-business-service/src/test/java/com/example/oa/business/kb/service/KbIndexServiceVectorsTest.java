package com.example.oa.business.kb.service;

import com.example.oa.business.kb.entity.KbChunkVector;
import com.example.oa.business.kb.support.FloatBlob;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 向量加载的三条过滤（B49）：版本不符、块已软删、blob 非法/全 0。
 * 这些脏数据都必须**跳过而不是抛**，否则一条脏向量能让整个知识库检索起不来。
 */
class KbIndexServiceVectorsTest {

    private static KbChunkVector row(long id, String version, float[] vector) {
        KbChunkVector row = new KbChunkVector();
        row.setId(id);
        row.setEmbedVersion(version);
        row.setEmbedding(FloatBlob.encode(vector));
        return row;
    }

    @Test
    void 只收版本一致的向量() {
        int[] stats = new int[2];
        Map<Long, float[]> vectors = KbIndexService.decodeVectors(
                List.of(row(1, "v1", new float[]{1f, 0f}), row(2, "v0", new float[]{0f, 1f})),
                Set.of(1L, 2L), "v1", stats);
        assertEquals(Set.of(1L), vectors.keySet());
        assertEquals(1, stats[0]);
        assertEquals(1, stats[1]);
    }

    @Test
    void 已软删的块即使有向量也不加载() {
        int[] stats = new int[2];
        Map<Long, float[]> vectors = KbIndexService.decodeVectors(
                List.of(row(7, "v1", new float[]{1f, 0f})),
                Set.of(1L, 2L), "v1", stats);
        assertTrue(vectors.isEmpty());
        assertEquals(1, stats[1]);
    }

    @Test
    void 非法blob长度被跳过() {
        KbChunkVector bad = new KbChunkVector();
        bad.setId(3L);
        bad.setEmbedVersion("v1");
        bad.setEmbedding(new byte[]{1, 2, 3});
        int[] stats = new int[2];
        Map<Long, float[]> vectors = KbIndexService.decodeVectors(
                List.of(bad, row(4, "v1", new float[]{0f, 1f})), Set.of(3L, 4L), "v1", stats);
        assertFalse(vectors.containsKey(3L));
        assertTrue(vectors.containsKey(4L));
        assertEquals(1, stats[1]);
    }

    @Test
    void 全零向量不参与打分() {
        int[] stats = new int[2];
        Map<Long, float[]> vectors = KbIndexService.decodeVectors(
                List.of(row(5, "v1", new float[512])), Set.of(5L), "v1", stats);
        assertTrue(vectors.isEmpty());
        assertEquals(1, stats[1]);
    }

    @Test
    void 向量内容原样解码() {
        int[] stats = new int[2];
        Map<Long, float[]> vectors = KbIndexService.decodeVectors(
                List.of(row(6, "v1", new float[]{0.5f, -0.5f, 0f})), Set.of(6L), "v1", stats);
        assertEquals(3, vectors.get(6L).length);
        assertEquals(0.5f, vectors.get(6L)[0], 1e-6f);
        assertEquals(-0.5f, vectors.get(6L)[1], 1e-6f);
    }
}
