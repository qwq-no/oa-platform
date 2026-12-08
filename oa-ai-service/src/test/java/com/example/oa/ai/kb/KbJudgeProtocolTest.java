package com.example.oa.ai.kb;

import com.example.oa.common.dto.KbJudgeResponse;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 判定协议（B48）：紧凑数组的解析与清洗。
 * <p>
 * 重点覆盖"模型输出坏了怎么办"：被截断、序号越界、重复序号、分数越界。
 * 这几种情况在真实调用里都出现过，且都不会抛错到用户面前——只会让那一条变成不相关。
 */
class KbJudgeProtocolTest {

    private static final List<Long> CHUNK_IDS = List.of(101L, 102L, 103L);

    @Test
    void 预算按条数放大并夹在300到900之间() {
        assertThat(KbJudgeProtocol.maxTokensFor(1)).isEqualTo(300);
        assertThat(KbJudgeProtocol.maxTokensFor(3)).isEqualTo(300);
        assertThat(KbJudgeProtocol.maxTokensFor(10)).isEqualTo(320);
        assertThat(KbJudgeProtocol.maxTokensFor(20)).isEqualTo(560);
        // 上限：再多的材料也不会把判定预算放大到 900 以上
        assertThat(KbJudgeProtocol.maxTokensFor(200)).isEqualTo(900);
    }

    @Test
    void 正常输出按下标换回chunkId() {
        List<KbJudgeResponse.Verdict> verdicts = KbJudgeProtocol.parse(
                "{\"v\":[[0,1,0.92,\"住宿上限与超标处理\"],[2,0,0.1,\"讲的是报销流程\"]]}", CHUNK_IDS);

        assertThat(verdicts).hasSize(2);
        assertThat(verdicts.get(0).getChunkId()).isEqualTo(101L);
        assertThat(verdicts.get(0).isRelevant()).isTrue();
        assertThat(verdicts.get(0).getScore()).isEqualTo(0.92);
        assertThat(verdicts.get(1).getChunkId()).isEqualTo(103L);
        assertThat(verdicts.get(1).isRelevant()).isFalse();
    }

    @Test
    void 输出不是JSON时抛异常让上层整批判false() {
        assertThatThrownBy(() -> KbJudgeProtocol.parse("{\"v\":[[0,1,0.9", CHUNK_IDS))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> KbJudgeProtocol.parse("这不是 JSON", CHUNK_IDS))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> KbJudgeProtocol.parse("[1,2,3]", CHUNK_IDS))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 越界与重复序号被丢弃而不是造出假chunkId() {
        List<KbJudgeResponse.Verdict> verdicts = KbJudgeProtocol.parse(
                "{\"v\":[[9,1,0.9,\"越界\"],[-1,1,0.9,\"负数\"],[1,1,0.8,\"第一次\"],[1,0,0.1,\"重复\"],[2,1,0.7]]}",
                CHUNK_IDS);

        assertThat(verdicts).hasSize(2);
        assertThat(verdicts.get(0).getChunkId()).isEqualTo(102L);
        assertThat(verdicts.get(0).getReason()).isEqualTo("第一次");
        assertThat(verdicts.get(1).getChunkId()).isEqualTo(103L);
    }

    @Test
    void 分数夹到0到1并保留两位() {
        List<KbJudgeResponse.Verdict> verdicts = KbJudgeProtocol.parse(
                "{\"v\":[[0,1,1.7,\"大\"],[1,1,-0.4,\"负\"],[2,1,0.87654,\"小数\"]]}", CHUNK_IDS);

        assertThat(verdicts).extracting(KbJudgeResponse.Verdict::getScore)
                .containsExactly(1.0, 0.0, 0.88);
    }

    @Test
    void 理由超长被截断而不是把整段prompt复述进日志() {
        String longReason = "这是一段非常长的判定理由用来验证截断逻辑是否真的只保留二十个字以内";
        List<KbJudgeResponse.Verdict> verdicts = KbJudgeProtocol.parse(
                "{\"v\":[[0,1,0.9,\"" + longReason + "\"]]}", CHUNK_IDS);

        assertThat(verdicts.get(0).getReason()).hasSize(20);
    }

    @Test
    void 合法JSON但没有v数组时返回空列表() {
        assertThat(KbJudgeProtocol.parse("{\"verdicts\":[]}", CHUNK_IDS)).isEmpty();
        assertThat(KbJudgeProtocol.parse("{}", CHUNK_IDS)).isEmpty();
    }
}
