package com.example.oa.business.kb.support;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RRF 融合（B49）：两路都靠前的块必须排第一；只出现在一路的块按名次拿单份分；
 * 同分按 chunkId 升序，保证两次运行结果一致。
 */
class RrfFusionTest {

    @Test
    void 两路都命中且名次靠前的排第一() {
        List<Long> lexical = List.of(10L, 20L, 30L);
        List<Long> vector = List.of(30L, 40L, 20L);
        List<RrfFusion.Hit> fused = RrfFusion.fuse(60, List.of(lexical, vector));
        // 30 = 1/63 + 1/61，20 = 1/62 + 1/63，30 应第一
        assertEquals(30L, fused.get(0).chunkId());
        assertEquals(20L, fused.get(1).chunkId());
        // 10 只出现在词法第 1，40 只出现在向量第 2
        assertEquals(3, fused.size() >= 3 ? 3 : fused.size());
        assertTrue(fused.get(2).chunkId() == 10L || fused.get(2).chunkId() == 40L);
    }

    @Test
    void 只出现在一路的块拿单份分() {
        List<RrfFusion.Hit> fused = RrfFusion.fuse(60, List.of(List.of(1L), List.of(2L)));
        assertEquals(1.0 / 61, fused.get(0).score(), 1e-9);
        assertEquals(2, fused.size());
    }

    @Test
    void 同分按chunkId升序稳定() {
        List<RrfFusion.Hit> fused = RrfFusion.fuse(60, List.of(List.of(9L, 8L), List.of(8L, 9L)));
        assertEquals(2, fused.size());
        assertEquals(8L, fused.get(0).chunkId());
        assertEquals(9L, fused.get(1).chunkId());
        assertEquals(fused.get(0).score(), fused.get(1).score(), 1e-12);
    }

    @Test
    void 单路输入时退化为原顺序() {
        List<RrfFusion.Hit> fused = RrfFusion.fuse(List.of(new ArrayList<>(List.of(5L, 6L, 7L))));
        assertEquals(List.of(5L, 6L, 7L), fused.stream().map(RrfFusion.Hit::chunkId).toList());
    }

    @Test
    void 空输入返回空列表() {
        assertTrue(RrfFusion.fuse(List.of(List.of(), List.of())).isEmpty());
    }
}
