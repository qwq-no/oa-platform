package com.example.oa.business.kb.support;

/**
 * 调用 ai-service 生成/判定的可识别失败（B48）。
 * <p>
 * 为什么要 kind：降级策略按故障类型分岔——流式首 token 超时与截断可以改用非流式再试一次，
 * 而上游 5xx 重试只会再失败一次（还多付一次延迟）。
 * <p>
 * ai-service 把类型写在 {@code Result.msg} 前缀上（{@code TRUNCATED_EMPTY: …}），
 * 这里的 {@link #mine(String)} 负责还原；认不出来的一律算上游故障。
 */
public class KbModelException extends RuntimeException {

    public enum Kind {
        /** 8s 内没有任何增量（含思考块）——多半是上游排队或连接卡住 */
        FIRST_TOKEN_TIMEOUT,
        /** 整轮超过预算（默认 20s），主动掐断 */
        TOTAL_TIMEOUT,
        /** 上游 4xx/5xx、连接失败、ai-service 未起 */
        UPSTREAM_5XX,
        /** 流式帧或 JSON 解析不了 */
        PARSE_ERROR,
        /** finish_reason=length 且正文为空：预算被思考吃掉 */
        TRUNCATED_EMPTY,
        /** ai-service 没配 Key */
        NOT_CONFIGURED
    }

    private final Kind kind;

    public KbModelException(Kind kind, String detail) {
        super(kind.name() + ": " + detail);
        this.kind = kind;
    }

    public Kind getKind() {
        return kind;
    }

    /** 从 ai-service 的 msg 前缀还原故障类型；认不出按上游故障处理。 */
    public static Kind mine(String msg) {
        if (msg == null) {
            return Kind.UPSTREAM_5XX;
        }
        for (Kind kind : Kind.values()) {
            if (msg.startsWith(kind.name())) {
                return kind;
            }
        }
        return Kind.UPSTREAM_5XX;
    }
}
