package com.example.oa.business.kb.support;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** float32 小端 blob（B49）：512 维恰好 2048 字节，round-trip 无损。 */
class FloatBlobTest {

    @Test
    void 五百一十二维编成2048字节() {
        float[] vector = new float[512];
        vector[0] = 0.5f;
        vector[511] = -0.25f;
        assertEquals(2048, FloatBlob.encode(vector).length);
    }

    @Test
    void 编解码roundTrip无损() {
        float[] vector = {0f, 1f, -1f, 0.125f, 3.14159f};
        assertArrayEquals(vector, FloatBlob.decode(FloatBlob.encode(vector)));
    }

    @Test
    void 小端序与numpy口径一致() {
        // 1.0f 的 IEEE754 是 0x3F800000，小端落盘应是 00 00 80 3F
        byte[] blob = FloatBlob.encode(new float[]{1f});
        assertArrayEquals(new byte[]{0x00, 0x00, (byte) 0x80, 0x3F}, blob);
    }

    @Test
    void 长度不是4的倍数直接失败() {
        assertThrows(IllegalArgumentException.class, () -> FloatBlob.decode(new byte[]{1, 2, 3}));
    }

    @Test
    void null与空blob返回空向量() {
        assertEquals(0, FloatBlob.decode(null).length);
        assertEquals(0, FloatBlob.decode(new byte[0]).length);
    }
}
