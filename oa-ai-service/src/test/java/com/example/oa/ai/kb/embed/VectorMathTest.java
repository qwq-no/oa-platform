package com.example.oa.ai.kb.embed;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 向量口径（B49）：归一化后模长 1、余弦=点积、零向量不产生 NaN。 */
class VectorMathTest {

    private static final double EPS = 1e-6;

    @Test
    void 归一化后模长为1() {
        float[] v = {3f, 4f};
        VectorMath.normalizeInPlace(v);
        assertEquals(1.0, VectorMath.norm(v), EPS);
        assertEquals(0.6, v[0], EPS);
        assertEquals(0.8, v[1], EPS);
    }

    @Test
    void 归一化后余弦等于点积() {
        float[] a = {1f, 2f, 3f};
        float[] b = {-1f, 0.5f, 2f};
        VectorMath.normalizeInPlace(a);
        VectorMath.normalizeInPlace(b);
        assertEquals(VectorMath.dot(a, b), VectorMath.cosine(a, b), EPS);
    }

    @Test
    void 相同向量余弦为1反向为负1() {
        float[] a = {1f, 2f, 3f};
        float[] b = {-1f, -2f, -3f};
        assertEquals(1.0, VectorMath.cosine(a, a), EPS);
        assertEquals(-1.0, VectorMath.cosine(a, b), EPS);
    }

    @Test
    void 零向量归一化不产生NaN且余弦为0() {
        float[] zero = new float[4];
        VectorMath.normalizeInPlace(zero);
        assertTrue(VectorMath.isZero(zero));
        assertFalse(Float.isNaN(zero[0]));
        assertEquals(0.0, VectorMath.cosine(zero, new float[]{1f, 1f, 1f, 1f}), EPS);
    }
}
