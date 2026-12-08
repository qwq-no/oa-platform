package com.example.oa.business.kb.support;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 引用校验（B48 第五步）。模型给的 id 一律视为不可信输入。
 */
class CitationCheckerTest {

    private static final List<Long> CANDIDATES = List.of(11L, 12L, 13L);

    @Test
    void 子集引用原样保留() {
        assertThat(CitationChecker.valid(List.of(12L, 11L), CANDIDATES))
                .containsExactly(12L, 11L);
    }

    @Test
    void 编造的id被剔除且不改变顺序() {
        assertThat(CitationChecker.valid(List.of(99L, 13L, 100L, 11L), CANDIDATES))
                .containsExactly(13L, 11L);
    }

    @Test
    void 重复引用去重且空输入返回空() {
        assertThat(CitationChecker.valid(List.of(12L, 12L, 12L), CANDIDATES)).containsExactly(12L);
        assertThat(CitationChecker.valid(List.of(), CANDIDATES)).isEmpty();
        assertThat(CitationChecker.valid(null, CANDIDATES)).isEmpty();
        assertThat(CitationChecker.valid(List.of(12L), List.of())).isEmpty();
    }

    @Test
    void 有正文却一条合法引用都没有时必须拒答() {
        assertThat(CitationChecker.mustRefuse("一类城市每晚 600 元。", List.of())).isTrue();
        // 正文为空不算"必须拒答"：那属于模型自己拒答或降级，由上层另一种分支处理
        assertThat(CitationChecker.mustRefuse("", List.of())).isFalse();
        assertThat(CitationChecker.mustRefuse("一类城市每晚 600 元。", List.of(12L))).isFalse();
    }
}
