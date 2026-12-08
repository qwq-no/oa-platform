package com.example.oa.business.kb.support;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * float32 小端 blob 编解码（B49）。
 * <p>
 * 为什么不用 JSON 存向量：512 维 float 的 JSON 约 6–7KB 且要解析字符串，而 blob 固定 2048 字节、
 * 解码只是 {@link ByteBuffer#asFloatBuffer()}，178 块启动解码总共不到 1ms。
 * 小端是 ONNX / numpy 的默认序，将来用 Python 核对向量也直接对得上。
 */
public final class FloatBlob {

    private static final int BYTES_PER_FLOAT = 4;

    private FloatBlob() {
    }

    public static byte[] encode(float[] vector) {
        ByteBuffer buffer = ByteBuffer.allocate(vector.length * BYTES_PER_FLOAT).order(ByteOrder.LITTLE_ENDIAN);
        for (float value : vector) {
            buffer.putFloat(value);
        }
        return buffer.array();
    }

    /**
     * @throws IllegalArgumentException 长度不是 4 的倍数（说明不是 float32 数组，宁可炸也不返回半截向量）
     */
    public static float[] decode(byte[] blob) {
        if (blob == null || blob.length == 0) {
            return new float[0];
        }
        if (blob.length % BYTES_PER_FLOAT != 0) {
            throw new IllegalArgumentException("向量 blob 长度 " + blob.length + " 不是 4 的倍数");
        }
        float[] vector = new float[blob.length / BYTES_PER_FLOAT];
        ByteBuffer buffer = ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < vector.length; i++) {
            vector[i] = buffer.getFloat();
        }
        return vector;
    }
}
