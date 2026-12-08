package com.example.oa.business.kb.support;

/**
 * 降级决策（B48 第五章"四层预算/时限"）。
 * <p>
 * 任务书的规则只有一句"超时 → 非流式重试 1 次 → 仍失败 DEGRADED"，这里把它变成可单测的纯函数：
 * 能靠"换形态重来"解决的（首 token 超时、整轮超时、截断空正文）值得再花一次钱；
 * 上游已经明确失败（5xx、没配 Key、解析不了）重试只是再失败一次。
 * <p>
 * 注意：重试是<b>非流式</b>，并且只重试生成这一步——判定结果已经拿到，不必重跑召回与判定。
 */
public final class KbDegradation {

    public enum Action {
        /** 改用非流式再调一次生成 */
        RETRY_NON_STREAM,
        /** 直接拒答，refuse_reason=DEGRADED */
        DEGRADED
    }

    private KbDegradation() {
    }

    /**
     * @param alreadyRetried 是否已经重试过一次（重试上限 1 次）
     */
    public static Action decide(KbModelException.Kind kind, boolean alreadyRetried) {
        if (alreadyRetried) {
            return Action.DEGRADED;
        }
        return switch (kind) {
            case FIRST_TOKEN_TIMEOUT, TOTAL_TIMEOUT, TRUNCATED_EMPTY -> Action.RETRY_NON_STREAM;
            case UPSTREAM_5XX, PARSE_ERROR, NOT_CONFIGURED -> Action.DEGRADED;
        };
    }
}
