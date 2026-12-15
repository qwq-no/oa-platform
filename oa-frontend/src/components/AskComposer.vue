<template>
  <!--
    `97`：知识库问答的输入区抽成一个组件，空态与对话态共用同一段模板，
    避免两边样式各改各的（以前 `.empty-box` 与 `.composer` 是两份实现）。
    `variant="empty"` 只换外壳宽度，内层卡片完全一致。
  -->
  <div class="ask-composer" :class="variant === 'chat' ? 'composer' : 'empty-box'">
    <div class="ask-card">
      <textarea
        ref="inputEl"
        v-model="text"
        class="box-input"
        rows="1"
        aria-label="问题输入框"
        :placeholder="placeholder"
        @input="autoGrow"
        @keydown="onKeydown"
      />
      <div class="composer-bar">
        <div class="think">
          <el-switch v-model="deepThink" size="small" class="think-switch" />
          <span class="think-label">深度思考</span>
          <span class="think-hint">约多花 1.8× token</span>
        </div>
        <span class="enter-hint">Enter 发送 · Shift+Enter 换行</span>
        <el-button
          v-if="!streaming"
          v-permission="'kb:ask'"
          type="primary"
          class="send"
          :loading="busy"
          :disabled="!text.trim() || busy"
          @click="emit('send')"
        >
          发送
        </el-button>
        <el-button v-else class="stop" @click="emit('stop')">停止</el-button>
      </div>
    </div>
  </div>
</template>

<script setup>
import { nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'

const props = defineProps({
  /** 'chat'：贴底；'empty'：首页居中那一版 */
  variant: { type: String, default: 'chat' },
  placeholder: { type: String, default: '' },
  /** 流式中：按钮变「停止」，但输入框保持可写 */
  streaming: { type: Boolean, default: false },
  /** 问/办路由请求中：发送按钮禁用，避免重复提交（`106`） */
  busy: { type: Boolean, default: false },
})

const emit = defineEmits(['send', 'stop'])

const text = defineModel({ type: String, default: '' })
const deepThink = defineModel('deepThink', { type: Boolean, default: true })

const inputEl = ref(null)
// 375 档只留一行高，桌面 2 行起（任务书：2~4 行自适应）
const compact = ref(false)
const MAX_H = 120 // ≈4 行（15px × 1.6 = 24 → 5 行就滚）
const MIN_ROWS_DESKTOP = 2
let mq = null

function lineHeight() {
  const lh = inputEl.value && parseFloat(getComputedStyle(inputEl.value).lineHeight)
  return Number.isFinite(lh) && lh > 0 ? lh : 24
}

/** 量一次 scrollHeight 再夹住上下限，比 CSS `field-sizing` 在旧 Chrome 上稳 */
function autoGrow() {
  const el = inputEl.value
  if (!el) return
  const lh = lineHeight()
  const min = (compact.value ? 1 : MIN_ROWS_DESKTOP) * lh
  // 空值不能量 scrollHeight：Chrome 会把换行后的 placeholder 也算进去（375 档实测 2 行）
  if (!el.value) {
    el.style.height = `${min}px`
    return
  }
  el.style.height = 'auto'
  el.style.height = `${Math.min(Math.max(el.scrollHeight, min), MAX_H)}px`
}

function onKeydown(e) {
  if (e.key !== 'Enter') return
  if (e.isComposing || e.keyCode === 229) return // 中文输入法选词中
  if (e.shiftKey) return // Shift+Enter 换行
  e.preventDefault()
  if (props.streaming || props.busy) return // 流式/路由中 Enter 不重复提交
  emit('send')
}

function focus() {
  inputEl.value?.focus()
}

function syncCompact(e) {
  compact.value = e.matches
  nextTick(autoGrow)
}

// 发送后父级把 draft 清空 → 高度要跟着回落
watch(text, () => nextTick(autoGrow))

onMounted(() => {
  mq = window.matchMedia('(max-width: 767px)')
  compact.value = mq.matches
  mq.addEventListener?.('change', syncCompact)
  autoGrow()
})

onBeforeUnmount(() => {
  mq?.removeEventListener?.('change', syncCompact)
})

defineExpose({ focus, autoGrow })
</script>

<style scoped>
.ask-composer {
  box-sizing: border-box;
}

/* 对话态：贴底 + 上缘渐隐，消息从下面滚过去也不硬切 */
.ask-composer.composer {
  position: sticky;
  bottom: 0;
  z-index: 5;
  margin: 0 -2px;
  padding: 10px 2px calc(6px + env(safe-area-inset-bottom, 0px));
  background: linear-gradient(to top, var(--el-bg-color, #fff) 78%, rgba(255, 255, 255, 0));
}

/* 空态：宽度仍与示例 chip 对齐（e2e 断言 720px） */
.ask-composer.empty-box {
  width: min(720px, 92%);
}

.ask-card {
  border: 1px solid var(--el-border-color, #dcdfe6);
  border-radius: 12px;
  background: var(--el-bg-color, #fff);
  padding: 10px 12px 6px;
  box-sizing: border-box;
  transition: border-color 0.15s, box-shadow 0.15s;
}

.ask-card:focus-within {
  border-color: var(--el-color-primary, #409eff);
  box-shadow: 0 0 0 3px rgba(64, 158, 255, 0.12);
}

.box-input {
  display: block;
  width: 100%;
  padding: 0;
  border: 0;
  outline: none;
  resize: none;
  overflow-y: auto;
  font: inherit;
  font-size: 15px;
  line-height: 1.6;
  color: var(--el-text-color-primary, #303133);
  background: transparent;
  max-height: 120px;
  box-sizing: border-box;
}

.box-input::placeholder {
  color: var(--el-text-color-placeholder, #a8abb2);
}

.composer-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  padding-top: 6px;
}

.think {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  flex: 0 0 auto;
}

.think-label {
  font-size: 13px;
  color: var(--el-text-color-regular, #606266);
  white-space: nowrap;
}

.think-hint {
  font-size: 12px;
  color: var(--el-text-color-placeholder, #a8abb2);
  white-space: nowrap;
}

.enter-hint {
  flex: 1 1 auto;
  min-width: 0;
  text-align: center;
  font-size: 12px;
  color: var(--el-text-color-placeholder, #c0c4cc);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.send,
.stop {
  flex: 0 0 auto;
}

/* 375 档：一行输入起、工具条只留开关与按钮，不换行 */
@media (max-width: 767px) {
  .ask-composer.composer {
    padding: 8px 0 calc(4px + env(safe-area-inset-bottom, 0px));
    margin: 0;
  }

  .ask-card {
    padding: 8px 10px 4px;
  }

  .box-input {
    font-size: 16px; /* 防 iOS 聚焦放大 */
  }

  .think-hint,
  .enter-hint {
    display: none;
  }

  .send,
  .stop {
    min-height: 36px;
  }
}
</style>
