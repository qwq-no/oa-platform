<script setup>
import { computed } from 'vue'
import { decisionText, decisionTagType } from '@/utils/leaveStatus'

/**
 * 审批链时间轴。只渲染后端 `chain[]`，不推断审批人、不拼状态日志。
 * 历史单（`chain=[]`）显示空态文案，不报错、不空白。
 */
const props = defineProps({
  chain: { type: Array, default: () => [] },
  currentLevel: { type: Number, default: 1 },
})

const steps = computed(() => (Array.isArray(props.chain) ? props.chain : []))

/** 空心点用于「未开始」，实心用于已经发生的级 */
function isHollow(step) {
  return step?.decision === 'waiting'
}

function isCurrent(step) {
  return step?.decision === 'pending' && Number(step?.level) === Number(props.currentLevel)
}
</script>

<template>
  <div class="leave-chain">
    <div v-if="steps.length === 0" class="chain-empty">单级审批（历史单据）</div>
    <el-timeline v-else>
      <el-timeline-item
        v-for="step in steps"
        :key="step.level"
        :type="decisionTagType(step.decision)"
        :hollow="isHollow(step)"
        placement="top"
        :class="['chain-item', { 'is-current': isCurrent(step) }]"
      >
        <div class="step-head">
          <span class="step-title">第 {{ step.level }} 级 · {{ step.label || '-' }}</span>
          <el-tag :type="decisionTagType(step.decision)" size="small">
            {{ decisionText(step.decision) }}
          </el-tag>
        </div>
        <div v-if="step.decidedByName || step.decidedAt" class="step-meta">
          <span v-if="step.decidedByName">{{ step.decidedByName }}</span>
          <span v-if="step.decidedByName && step.decidedAt" class="dot">·</span>
          <span v-if="step.decidedAt">{{ step.decidedAt }}</span>
        </div>
        <div v-if="step.comment" class="step-comment">意见：{{ step.comment }}</div>
      </el-timeline-item>
    </el-timeline>
  </div>
</template>

<style scoped>
.leave-chain {
  padding: 4px 0 0;
}
.chain-empty {
  color: var(--el-text-color-secondary, #909399);
  font-size: 13px;
  padding: 12px 0;
}
.step-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.step-title {
  font-size: 14px;
  font-weight: 600;
}
.step-meta {
  margin-top: 4px;
  color: var(--el-text-color-secondary, #909399);
  font-size: 12px;
  word-break: break-word;
}
.step-meta .dot {
  margin: 0 4px;
}
.step-comment {
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-text-color-regular, #606266);
  word-break: break-word;
}
@media (max-width: 767px) {
  .step-title {
    font-size: 13px;
  }
  .step-meta {
    white-space: normal;
  }
}
</style>
