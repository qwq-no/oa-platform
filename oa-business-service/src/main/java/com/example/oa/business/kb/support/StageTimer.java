package com.example.oa.business.kb.support;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 各阶段耗时（B48）：每调一次 {@link #mark} 记一段，落 {@code kb_ask_log.stage_ms}。
 * <p>
 * 记的是<b>段内耗时</b>而不是累计时间点：排查"慢在召回还是慢在模型"时，
 * 累计值要两两相减，段内值直接看。
 * <p>
 * 非线程安全——一次问答一个实例，只在处理该问答的线程里用。
 */
public final class StageTimer {

    private final long startNanos = System.nanoTime();
    private long lastNanos = startNanos;
    private final Map<String, Long> stages = new LinkedHashMap<>();

    /** @return 本段耗时（毫秒），同一阶段重复 mark 以最后一次为准 */
    public long mark(String stage) {
        long now = System.nanoTime();
        long elapsed = Math.max(0L, (now - lastNanos) / 1_000_000L);
        lastNanos = now;
        stages.put(stage, elapsed);
        return elapsed;
    }

    public long elapsedMs() {
        return Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
    }

    /** 已记录阶段的快照（顺序即记录顺序），供落库与 SSE 使用。 */
    public Map<String, Long> stages() {
        return new LinkedHashMap<>(stages);
    }

    /** 某阶段耗时；没记录过返回 0（而不是 null，落库列是 int）。 */
    public long stageMs(String stage) {
        return stages.getOrDefault(stage, 0L);
    }
}
