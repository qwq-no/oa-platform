package com.example.oa.ai.kb.embed;

/**
 * 向量小工具：归一化、点积、余弦。
 * <p>
 * 存库与比对的向量**都已 L2 归一化**，所以检索时余弦 = 点积；仍然保留 {@link #cosine}
 * 给测试与人工排查用（两者必须一致，这是归一化正确性的自检）。
 */
public final class VectorMath {

    private VectorMath() {
    }

    public static double dot(float[] a, float[] b) {
        int n = Math.min(a.length, b.length);
        double sum = 0;
        for (int i = 0; i < n; i++) {
            sum += (double) a[i] * b[i];
        }
        return sum;
    }

    public static double norm(float[] v) {
        double sum = 0;
        for (float x : v) {
            sum += (double) x * x;
        }
        return Math.sqrt(sum);
    }

    /** 原地 L2 归一化；零向量原样返回（不产生 NaN）。 */
    public static void normalizeInPlace(float[] v) {
        double n = norm(v);
        if (n == 0) {
            return;
        }
        for (int i = 0; i < v.length; i++) {
            v[i] = (float) (v[i] / n);
        }
    }

    public static double cosine(float[] a, float[] b) {
        double na = norm(a);
        double nb = norm(b);
        if (na == 0 || nb == 0) {
            return 0;
        }
        return dot(a, b) / (na * nb);
    }

    public static boolean isZero(float[] v) {
        for (float x : v) {
            if (x != 0f) {
                return false;
            }
        }
        return true;
    }
}
