package com.example.oa.business.kb.support;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 摘要：120 字、命中词两侧、首尾省略号。 */
class SnippetTest {

    @Test
    void 命中词落在摘要里且两侧有上下文() {
        String content = "甲".repeat(300) + "住宿标准上限" + "乙".repeat(300);

        String snippet = Snippet.of(content, List.of("住宿"), 120);

        assertThat(snippet).contains("住宿标准上限");
        assertThat(snippet).startsWith("…").endsWith("…");
        assertThat(snippet.codePointCount(0, snippet.length())).isLessThanOrEqualTo(122);
    }

    @Test
    void 没有命中词就取开头() {
        String content = "甲".repeat(400);

        String snippet = Snippet.of(content, List.of("住宿"), 120);

        assertThat(snippet).doesNotStartWith("…");
        assertThat(snippet).endsWith("…");
        assertThat(snippet.length()).isEqualTo(121);
    }

    @Test
    void 短内容原样返回不带省略号() {
        assertThat(Snippet.of("住宿标准 600 元。", List.of("住宿"), 120))
                .isEqualTo("住宿标准 600 元。");
        assertThat(Snippet.of("", List.of("住宿"), 120)).isEmpty();
        assertThat(Snippet.of(null, List.of("住宿"), 120)).isEmpty();
    }

    @Test
    void 换行压成空格() {
        assertThat(Snippet.of("住宿\n标准", List.of("住宿"), 120)).isEqualTo("住宿 标准");
    }
}
