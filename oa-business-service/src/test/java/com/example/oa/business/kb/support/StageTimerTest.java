package com.example.oa.business.kb.support;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 阶段计时（B48）：{@code kb_ask_log.stage_ms} 的来源。
 * <p>
 * 断言的是"有值且单调"，不是具体毫秒数——跑在 CI 上的耗时每次都不一样。
 */
class StageTimerTest {

    @Test
    void 每阶段都有非负耗时且按记录顺序排列() {
        StageTimer timer = new StageTimer();
        timer.mark("retrieve");
        timer.mark("judge");
        timer.mark("generate");
        timer.mark("verify");

        Map<String, Long> stages = timer.stages();
        assertThat(stages.keySet()).containsExactly("retrieve", "judge", "generate", "verify");
        assertThat(stages.values()).allSatisfy(ms -> assertThat(ms).isGreaterThanOrEqualTo(0L));
        // 总耗时不可能小于已记录的各段之和
        assertThat(timer.elapsedMs()).isGreaterThanOrEqualTo(stages.values().stream().mapToLong(Long::longValue).sum());
    }

    @Test
    void 未记录的阶段返回0而不是null() {
        StageTimer timer = new StageTimer();
        timer.mark("retrieve");

        assertThat(timer.stageMs("judge")).isZero();
        assertThat(timer.stageMs("不存在的阶段")).isZero();
    }

    @Test
    void 阶段快照是副本且重复标记以后一次为准() {
        StageTimer timer = new StageTimer();
        timer.mark("retrieve");
        timer.mark("retrieve");
        Map<String, Long> snapshot = timer.stages();
        snapshot.put("retrieve", 99999L);

        assertThat(timer.stageMs("retrieve")).isNotEqualTo(99999L);
        assertThat(timer.stages()).hasSize(1);
    }
}
