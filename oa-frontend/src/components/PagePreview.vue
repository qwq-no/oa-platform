<template>
  <div class="pp-box" ref="box" @wheel.prevent="onWheel" @mousedown="onPanStart">
    <div v-if="src" class="pp-transform" :style="transformStyle">
      <img
        ref="img"
        :src="src"
        class="pp-img"
        draggable="false"
        alt="页面预览"
        @load="recalc"
      />
      <!-- 叠加层（锚点框、印章）放在这里，跟着缩放/平移一起动 -->
      <slot />
    </div>
    <div v-else class="pp-ph" :style="{ height: emptyHeight }">{{ placeholder }}</div>
  </div>
</template>

<script setup>
/**
 * 页面预览：缩放、平移（带边界约束）、百分比坐标换算。
 * <p>
 * 字段标注和印章定位共用这一个组件：两处都需要"图上任意一点的百分比坐标"，
 * 以前各写一套，滚动/缩放的边界行为就不一致。
 */
import { computed, ref, watch } from 'vue'

const props = defineProps({
  src: { type: String, default: '' },
  placeholder: { type: String, default: '无预览' },
  emptyHeight: { type: String, default: '200px' },
  /** 最小缩放 / 最大缩放 */
  minZoom: { type: Number, default: 0.4 },
  maxZoom: { type: Number, default: 5 },
})

const emit = defineEmits(['page-click'])

const box = ref(null)
const img = ref(null)
const zoom = ref(1)
const panX = ref(0)
const panY = ref(0)

const transformStyle = computed(() => ({
  transform: `translate(${panX.value}px,${panY.value}px) scale(${zoom.value})`,
  transformOrigin: 'top left',
  cursor: 'grab',
  userSelect: 'none',
}))

/** 图片相对视口的位置与尺寸（已含缩放），所有百分比换算都以它为准 */
function imageRect() {
  const el = img.value
  if (!el || !el.offsetWidth) return null
  return el.getBoundingClientRect()
}

function toPercent(event) {
  const r = imageRect()
  if (!r) return null
  return {
    xPct: clampPct(((event.clientX - r.left) / r.width) * 100),
    yPct: clampPct(((event.clientY - r.top) / r.height) * 100),
  }
}

function deltaPercent(dx, dy) {
  const r = imageRect()
  if (!r) return { dxPct: 0, dyPct: 0 }
  return { dxPct: (dx / r.width) * 100, dyPct: (dy / r.height) * 100 }
}

function clampPct(v) {
  return Math.max(0, Math.min(100, v))
}

/** 平移范围：内容大于容器时最多贴边，小于容器时居中，避免把图拖丢 */
function recalc() {
  const b = box.value
  const el = img.value
  if (!b || !el || !el.offsetWidth) return
  const bw = b.clientWidth
  const bh = b.clientHeight
  const cw = el.offsetWidth * zoom.value
  const ch = el.offsetHeight * zoom.value

  if (cw <= bw) {
    panX.value = Math.round((bw - cw) / 2)
  } else {
    panX.value = Math.min(0, Math.max(bw - cw, panX.value))
  }
  if (ch <= bh) {
    panY.value = Math.round((bh - ch) / 2)
  } else {
    panY.value = Math.min(0, Math.max(bh - ch, panY.value))
  }
}

function onWheel(event) {
  const step = event.deltaY < 0 ? 1.12 : 1 / 1.12
  zoom.value = Math.min(props.maxZoom, Math.max(props.minZoom, zoom.value * step))
  recalc()
}

function onPanStart(event) {
  const sx = event.clientX
  const sy = event.clientY
  const ox = panX.value
  const oy = panY.value
  let moved = false

  const onMove = (e) => {
    const dx = e.clientX - sx
    const dy = e.clientY - sy
    if (Math.abs(dx) + Math.abs(dy) > 3) moved = true
    panX.value = ox + dx
    panY.value = oy + dy
    recalc()
  }
  const onUp = (e) => {
    window.removeEventListener('mousemove', onMove)
    window.removeEventListener('mouseup', onUp)
    // 没拖动就是一次"点击"，把百分比坐标交给使用方（印章定位用）
    if (!moved) {
      const pct = toPercent(e)
      if (pct) emit('page-click', pct)
    }
  }
  window.addEventListener('mousemove', onMove)
  window.addEventListener('mouseup', onUp)
}

function reset() {
  zoom.value = 1
  panX.value = 0
  panY.value = 0
  recalc()
}

watch(() => props.src, () => {
  // 换页/换模板后重新贴边
  requestAnimationFrame(recalc)
})

defineExpose({ reset, toPercent, deltaPercent, recalc, zoom })
</script>

<style scoped>
.pp-box {
  position: relative;
  border: 1px solid #ebeef5;
  background: #fafafa;
  max-height: 72vh;
  overflow: auto;
}
.pp-transform {
  position: relative;
  display: inline-block;
  width: 100%;
}
.pp-img {
  width: 100%;
  display: block;
}
.pp-ph {
  display: flex;
  align-items: center;
  justify-content: center;
  color: #c0c4cc;
  font-size: 12px;
}
</style>
