package com.example.oa.ai.client;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 上游 SSE 行解析（B48）。
 * <p>
 * 这里喂的都是真实抓到的上游帧形状：思考块只有 reasoning_content，正文块只有 content，
 * 最后一块才带 finish_reason 与 usage；{@code [DONE]} 与空行必须被正确跳过。
 */
class KbStreamParserTest {

    @Test
    void 解析正文增量() {
        KbStreamParser.Parsed parsed = KbStreamParser.parse(
                "data: {\"choices\":[{\"delta\":{\"content\":\"一类城市每晚\"},\"finish_reason\":null}]}");

        assertThat(parsed.done()).isFalse();
        assertThat(parsed.content()).isEqualTo("一类城市每晚");
        assertThat(parsed.reasoning()).isEmpty();
    }

    @Test
    void 解析思考增量并保留正文为空() {
        KbStreamParser.Parsed parsed = KbStreamParser.parse(
                "data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"先看材料 1\"},\"finish_reason\":null}]}");

        assertThat(parsed.reasoning()).isEqualTo("先看材料 1");
        assertThat(parsed.content()).isEmpty();
        assertThat(parsed.finishReason()).isEmpty();
    }

    @Test
    void 解析收尾块的finish_reason与用量() {
        KbStreamParser.Parsed parsed = KbStreamParser.parse(
                "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}],"
                        + "\"usage\":{\"prompt_tokens\":812,\"completion_tokens\":210,"
                        + "\"completion_tokens_details\":{\"reasoning_tokens\":96}}}");

        assertThat(parsed.finishReason()).isEqualTo("stop");
        assertThat(parsed.usage()).isNotNull();
        assertThat(parsed.usage().promptTokens()).isEqualTo(812);
        assertThat(parsed.usage().completionTokens()).isEqualTo(210);
        assertThat(parsed.usage().reasoningTokens()).isEqualTo(96);
    }

    @Test
    void DONE行标记结束() {
        KbStreamParser.Parsed parsed = KbStreamParser.parse("data: [DONE]");

        assertThat(parsed.done()).isTrue();
    }

    @Test
    void 非数据行被跳过() {
        assertThat(KbStreamParser.parse("")).isNull();
        assertThat(KbStreamParser.parse(": keep-alive")).isNull();
        assertThat(KbStreamParser.parse("event: message")).isNull();
        assertThat(KbStreamParser.parse("id: 3")).isNull();
        assertThat(KbStreamParser.parse("data:")).isNull();
        assertThat(KbStreamParser.parse(null)).isNull();
    }

    @Test
    void 数据行不是JSON时抛异常让调用方归为解析失败() {
        assertThatThrownBy(() -> KbStreamParser.parse("data: <html>502 Bad Gateway</html>"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
