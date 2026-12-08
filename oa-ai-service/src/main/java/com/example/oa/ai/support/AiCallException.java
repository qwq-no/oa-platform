package com.example.oa.ai.support;

import com.example.oa.common.exception.BusinessException;
import lombok.Getter;

/**
 * 可识别类型的模型调用失败（B48）。
 * <p>
 * 为什么要有 kind：知识问答对"上游挂了"和"输出被截断"的处理不同——
 * 前者立刻降级，后者先按非流式重试一次（截断只是预算不够，重试往往能拿到完整答案）。
 * 只靠 HTTP 状态码区分不出来，所以把类型打在消息前缀上，
 * 调用方（business）落 {@code kb_ask_log} 时能原样记下故障类型。
 */
@Getter
public class AiCallException extends BusinessException {

    public enum Kind {
        /** 上游 4xx/5xx/连接失败 */
        UPSTREAM_5XX,
        /** 上游返回的 SSE 行解析不了 */
        PARSE_ERROR,
        /** finish_reason=length 且正文为空：预算全花在 reasoning 上 */
        TRUNCATED_EMPTY,
        /** 没配 Key */
        NOT_CONFIGURED
    }

    private final Kind kind;

    public AiCallException(Kind kind, String detail) {
        super(kind.name() + ": " + detail);
        this.kind = kind;
    }
}
