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
    <!-- 翻页条：只有多页时才出现；mousedown/click 停止冒泡，避免触发平移和"点一下定位" -->
    <div v-if="totalPages > 1" class="pp-pager" @mousedown.stop @click.stop>
      <button class="pp-pager-btn" :disabled="page <= 1" @click="changePage(page - 1)">上一页</button>
      <span class="pp-pager-text">第 {{ page }}/{{ totalPages }} 页</span>
      <button class="pp-pager-btn" :disabled="page >= totalPages" @click="changePage(page + 1)">下一页</button>
    </div>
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
  /** 当前页 / 总页数：父组件负责按页取图，组件只画翻页条 */
  page: { type: Number, default: 1 },
  totalPages: { type: Number, default: 0 },
})

const emit = defineEmits(['page-click', 'page-change'])

function changePage(next) {
  const max = props.totalPages || 1
  if (next < 1 || next > max || next === props.page) return
  emit('page-change', next)
}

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

/**
 * 拖拽到边缘时自动滚屏：指针越靠边滚得越快，往回拉就停。
 * 拖框 / 拖角时由父组件开，收手时关。
 */
const EDGE_BAND = 48
const MAX_SPEED = 7

let edgeRAF = null
let lastPointer = null

function trackPointer(e) {
  lastPointer = { x: e.clientX, y: e.clientY }
}

/** 越靠边越快（平方曲线），避免一进边缘就猛地窜出去 */
function edgeSpeed(depth) {
  const t = Math.max(0, Math.min(1, depth / EDGE_BAND))
  return t * t * MAX_SPEED
}

function applyEdgeScroll() {
  const b = box.value
  if (!b || !lastPointer) return
  const r = b.getBoundingClientRect()
  const p = lastPointer
  let dx = 0
  let dy = 0
  if (p.x < r.left + EDGE_BAND) dx = edgeSpeed(EDGE_BAND - (p.x - r.left))
  else if (p.x > r.right - EDGE_BAND) dx = -edgeSpeed(EDGE_BAND - (r.right - p.x))
  if (p.y < r.top + EDGE_BAND) dy = edgeSpeed(EDGE_BAND - (p.y - r.top))
  else if (p.y > r.bottom - EDGE_BAND) dy = -edgeSpeed(EDGE_BAND - (r.bottom - p.y))
  if (!dx && !dy) return
  panX.value += dx
  panY.value += dy
  recalc()
}

function startEdgeScroll() {
  if (edgeRAF) return
  window.addEventListener('mousemove', trackPointer)
  const tick = () => {
    applyEdgeScroll();
    edgeRAF = requestAnimationFrame(tick);
  }
  edgeRAF = requestAnimationFrame(tick)
}

function stopEdgeScroll() {
  if (edgeRAF) cancelAnimationFrame(edgeRAF)
  edgeRAF = null
  lastPointer = null
  window.removeEventListener('mousemove', trackPointer)
}

defineExpose({ reset, toPercent, deltaPercent, recalc, zoom, startEdgeScroll, stopEdgeScroll })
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
.pp-pager {
  position: absolute;
  top: 8px;
  right: 8px;
  z-index: 5;
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 4px 8px;
  background: rgba(255, 255, 255, 0.92);
  border: 1px solid #e4e7ed;
  border-radius: 4px;
  font-size: 12px;
  color: #606266;
}
.pp-pager-btn {
  padding: 2px 8px;
  border: 1px solid #dcdfe6;
  border-radius: 3px;
  background: #fff;
  color: #606266;
  font-size: 12px;
  cursor: pointer;
}
.pp-pager-btn:disabled {
  color: #c0c4cc;
  cursor: not-allowed;
}
</style>
