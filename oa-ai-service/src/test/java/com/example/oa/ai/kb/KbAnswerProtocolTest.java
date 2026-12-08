package com.example.oa.ai.kb;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 生成协议（B48）：非流式 JSON 与流式 {@code [n]} 标注两种形态的解析。
 * <p>
 * 最关键的一条是"正文为空就算拒答"：模型有时会回 {@code refused=false} 但 answer 是空串，
 * 这种结果如果当正常答案返回，前端会出现一个没有任何内容的答案气泡。
 */
class KbAnswerProtocolTest {

    @Test
    void 非流式解析出正文引用与拒答标志() {
        KbAnswerProtocol.Answer answer = KbAnswerProtocol.parse("""
                {"analysis":"材料给出了住宿上限与超标处理","answer":"一类城市每晚 600 元，超标部分不予报销。",
                 "citations":[12,15],"refused":false}
                """);

        assertThat(answer.refused()).isFalse();
        assertThat(answer.analysis()).contains("住宿上限");
        assertThat(answer.answer()).contains("600");
        assertThat(answer.citations()).containsExactly(12L, 15L);
    }

    @Test
    void 正文为空一律当拒答() {
        KbAnswerProtocol.Answer answer = KbAnswerProtocol.parse(
                "{\"analysis\":\"材料不足\",\"answer\":\"\",\"citations\":[],\"refused\":false}");

        assertThat(answer.refused()).isTrue();
        assertThat(answer.answer()).isEmpty();
    }

    @Test
    void 模型说拒答时正文被清空() {
        KbAnswerProtocol.Answer answer = KbAnswerProtocol.parse(
                "{\"analysis\":\"\",\"answer\":\"我猜是三天\",\"citations\":[1],\"refused\":true}");

        assertThat(answer.refused()).isTrue();
        assertThat(answer.answer()).isEmpty();
    }

    @Test
    void 引用去重并丢掉非法值() {
        KbAnswerProtocol.Answer answer = KbAnswerProtocol.parse(
                "{\"analysis\":\"\",\"answer\":\"答\",\"citations\":[12,\"12\",\"abc\",0,-3,13],\"refused\":false}");

        assertThat(answer.citations()).containsExactly(12L, 13L);
    }

    @Test
    void 引用不是数组时当空引用() {
        KbAnswerProtocol.Answer answer = KbAnswerProtocol.parse(
                "{\"analysis\":\"\",\"answer\":\"答\",\"citations\":\"12,13\",\"refused\":false}");

        assertThat(answer.citations()).isEmpty();
    }

    @Test
    void 输出不是JSON对象时抛异常() {
        assertThatThrownBy(() -> KbAnswerProtocol.parse("只回答一句话"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> KbAnswerProtocol.parse("null"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 流式标注按材料编号换回chunkId并丢弃越界() {
        List<Long> indexToChunkId = List.of(101L, 102L, 103L);

        List<Long> citations = KbAnswerProtocol.citationsFromMarkers(
                "一类城市每晚 600 元[1]，超标部分不予报销[3]，另见[9]与[0]。", indexToChunkId);

        assertThat(citations).containsExactly(101L, 103L);
    }

    @Test
    void 流式标注无标记时返回空引用() {
        assertThat(KbAnswerProtocol.citationsFromMarkers("现有制度材料不足以回答这个问题", List.of(101L)))
                .isEmpty();
        assertThat(KbAnswerProtocol.citationsFromMarkers("", List.of(101L))).isEmpty();
        assertThat(KbAnswerProtocol.citationsFromMarkers(null, List.of(101L))).isEmpty();
    }
}
