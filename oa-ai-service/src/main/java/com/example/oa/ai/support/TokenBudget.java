package com.example.oa.ai.support;

/**
 * 输出预算口径（B36）：{@code clamp(基础 + 每项预算 × 项数, 下限, 上限)}。
 * <p>
 * 三个端点的"每项预算"不同（suggest 24 / match 20 / extract 45），公式相同，
 * 所以只把公式收在这里，端点各自保留自己的常量与 {@code maxTokensFor(int)} 便于单测。
 * <p>
 * B36 同时把上限从 6000 收到 <b>3000</b>：紧凑协议下 50 项的输出也只有约 1000 token，
 * 上限再高只会给"模型啰嗦"留空间。下限 400 是给小批量留的余量。
 */
public final class TokenBudget {

    public static final int MIN = 400;
    public static final int MAX = 3000;
    public static final int BASE = 120;

    private TokenBudget() {
    }

    public static int clamp(int perItem, int items) {
        int wanted = BASE + perItem * Math.max(1, items);
        return Math.min(MAX, Math.max(MIN, wanted));
    }

    /** 重试时翻倍，但不越过上限 */
    public static int doubled(int current) {
        return Math.min(MAX, Math.max(MIN, current * 2));
    }
}
