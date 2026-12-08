package com.example.oa.business.kb.support;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 降级决策（B48 第五章"四层预算/时限"）。
 * <p>
 * 这张表就是任务书那句"超时 → 非流式重试 1 次 → 仍失败 DEGRADED"的可执行版本，
 * 单测钉住它，是为了防止以后有人"顺手"把 5xx 也加进重试（那只会多付一次延迟）。
 */
class KbDegradationTest {

    @Test
    void 超时类故障可以改用非流式重试一次() {
        assertThat(KbDegradation.decide(KbModelException.Kind.FIRST_TOKEN_TIMEOUT, false))
                .isEqualTo(KbDegradation.Action.RETRY_NON_STREAM);
        assertThat(KbDegradation.decide(KbModelException.Kind.TOTAL_TIMEOUT, false))
                .isEqualTo(KbDegradation.Action.RETRY_NON_STREAM);
        assertThat(KbDegradation.decide(KbModelException.Kind.TRUNCATED_EMPTY, false))
                .isEqualTo(KbDegradation.Action.RETRY_NON_STREAM);
    }

    @Test
    void 上游已经明确失败时直接降级不重试() {
        assertThat(KbDegradation.decide(KbModelException.Kind.UPSTREAM_5XX, false))
                .isEqualTo(KbDegradation.Action.DEGRADED);
        assertThat(KbDegradation.decide(KbModelException.Kind.PARSE_ERROR, false))
                .isEqualTo(KbDegradation.Action.DEGRADED);
        assertThat(KbDegradation.decide(KbModelException.Kind.NOT_CONFIGURED, false))
                .isEqualTo(KbDegradation.Action.DEGRADED);
    }

    @Test
    void 重试过一次之后一律降级() {
        for (KbModelException.Kind kind : KbModelException.Kind.values()) {
            assertThat(KbDegradation.decide(kind, true))
                    .as("kind=%s", kind)
                    .isEqualTo(KbDegradation.Action.DEGRADED);
        }
    }

    @Test
    void 从ai服务的消息前缀还原故障类型() {
        assertThat(KbModelException.mine("TRUNCATED_EMPTY: 输出被截断且正文为空"))
                .isEqualTo(KbModelException.Kind.TRUNCATED_EMPTY);
        assertThat(KbModelException.mine("UPSTREAM_5XX: 模型调用失败（HTTP 500）"))
                .isEqualTo(KbModelException.Kind.UPSTREAM_5XX);
        assertThat(KbModelException.mine("未配置 DeepSeek API Key"))
                .isEqualTo(KbModelException.Kind.UPSTREAM_5XX);
        assertThat(KbModelException.mine(null)).isEqualTo(KbModelException.Kind.UPSTREAM_5XX);
    }
}
