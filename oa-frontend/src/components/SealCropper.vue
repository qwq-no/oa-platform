<template>
  <div class="cropper">
    <div class="left">
      <div class="stage" ref="stage" @mousedown.self="startMoveCrop">
        <img ref="img" :src="src" class="stage-img" draggable="false" @load="onImageLoad" />
        <!-- 裁剪框：box-shadow 把框外压暗，不需要四块遮罩 -->
        <div class="crop" :class="{ circle: shape === 'CIRCLE' }" :style="cropStyle" @mousedown.stop.prevent="startMoveCrop">
          <span class="grid v1" /><span class="grid v2" />
          <span class="grid h1" /><span class="grid h2" />
          <span
            v-for="corner in CORNERS"
            :key="corner"
            class="corner"
            :class="'corner-' + corner"
            @mousedown.stop.prevent="startResize($event, corner)"
          />
        </div>
      </div>
      <p class="hint">拖动框体移动，拖四角改大小；框外压暗的部分会被裁掉。</p>
    </div>

    <div class="right">
      <el-form label-width="80px" size="small">
        <el-form-item label="形状">
          <el-radio-group v-model="shape" @change="onShapeChange">
            <el-radio-button value="CIRCLE">圆形</el-radio-button>
            <el-radio-button value="SQUARE">方形</el-radio-button>
            <el-radio-button value="RECT">长方形</el-radio-button>
          </el-radio-group>
        </el-form-item>

        <el-form-item label="原图">
          <span class="hint">{{ naturalSize.w }} × {{ naturalSize.h }} px（短边 {{ shortEdge }} px）</span>
        </el-form-item>
        <el-form-item label="宽 px">
          <el-input-number v-model="cropPx.w" :min="8" :max="Math.max(8, naturalSize.w)" :step="10" @change="onSizeChange" />
        </el-form-item>
        <el-form-item v-if="shape === 'RECT'" label="高 px">
          <el-input-number v-model="cropPx.h" :min="8" :max="Math.max(8, naturalSize.h)" :step="10" @change="onSizeChange" />
        </el-form-item>
        <el-form-item label="占短边">
          <el-button v-for="p in [50, 60, 80, 100]" class="pct-btn" :key="p" size="small" @click="applyPercent(p)">{{ p }}%</el-button>
        </el-form-item>

        <el-form-item label="裁剪结果">
          <div class="preview-row">
            <img v-if="previewUrl" :src="previewUrl" class="crop-preview" :style="previewStyle" />
            <span v-else class="hint">—</span>
            <span class="hint">{{ cropPx.w }} × {{ cropPx.h }} px</span>
          </div>
        </el-form-item>

        <el-form-item v-if="classifyHint" label="校验">
          <span class="classify">{{ classifyHint }}</span>
        </el-form-item>
      </el-form>

      <div class="actions">
        <el-button size="small" @click="$emit('cancel')">取消</el-button>
        <el-button size="small" type="primary" :loading="cropping" @click="confirm">确定</el-button>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'

const props = defineProps({
  src: { type: String, required: true },
})
const emit = defineEmits(['confirm', 'cancel'])

const CORNERS = ['nw', 'ne', 'sw', 'se']

const stage = ref(null)
const img = ref(null)
const shape = ref('CIRCLE')
const cropping = ref(false)
const previewUrl = ref('')
const classifyHint = ref('')
const naturalSize = ref({ w: 1000, h: 1000 })

/**
 * 裁剪框（百分比，用于 CSS 定位）。
 * 对外交互以"像素"为准：cropPx 是用户看到和输入的值，crop 是它的渲染形式。
 */
const crop = ref({ x: 10, y: 10, w: 80, h: 80 })
const cropPx = ref({ w: 200, h: 200 })

const shortEdge = computed(() => Math.min(naturalSize.value.w, naturalSize.value.h))
const cropStyle = computed(() => ({
  left: crop.value.x + '%',
  top: crop.value.y + '%',
  width: crop.value.w + '%',
  height: crop.value.h + '%',
}))

/** 结果预览按比例缩到 160px 内，避免大图撑坏布局 */
const previewStyle = computed(() => {
  const max = 160
  const long = Math.max(cropPx.value.w, cropPx.value.h) || 1
  const scale = Math.min(1, max / long)
  return { width: Math.round(cropPx.value.w * scale) + 'px', height: Math.round(cropPx.value.h * scale) + 'px' }
})

function onImageLoad() {
  const el = img.value
  if (!el) return
  naturalSize.value = { w: el.naturalWidth || 1, h: el.naturalHeight || 1 }
  // 默认取短边的 80%，印章在图上一般占一部分而不是整张截图
  const base = Math.round(shortEdge.value * 0.8)
  cropPx.value = { w: base, h: shape.value === 'RECT' ? Math.round(base * 0.56) : base }
  applySizeToCrop()
  updatePreview()
}

/** 像素尺寸 → 百分比裁剪框并居中 */
function applySizeToCrop() {
  const { w: nw, h: nh } = naturalSize.value
  const w = Math.min(cropPx.value.w, nw)
  const h = Math.min(cropPx.value.h, nh)
  crop.value = {
    w: (w / nw) * 100,
    h: (h / nh) * 100,
    x: ((nw - w) / 2 / nw) * 100,
    y: ((nh - h) / 2 / nh) * 100,
  }
}

/** 拖完框后回写像素值，让右侧数字跟着变 */
function syncPxFromCrop() {
  const { w: nw, h: nh } = naturalSize.value
  cropPx.value = {
    w: Math.round((crop.value.w / 100) * nw),
    h: Math.round((crop.value.h / 100) * nh),
  }
}

function onShapeChange() {
  if (shape.value === 'RECT') {
    cropPx.value.h = Math.max(8, Math.round(cropPx.value.w * 0.56))
  } else {
    cropPx.value.h = cropPx.value.w
  }
  applySizeToCrop()
  updatePreview()
}

function onSizeChange() {
  if (shape.value !== 'RECT') {
    cropPx.value.h = cropPx.value.w
  }
  applySizeToCrop()
  updatePreview()
}

/** 快捷：按短边百分比设宽（圆/方同时设高） */
function applyPercent(percent) {
  const w = Math.round((shortEdge.value * percent) / 100)
  cropPx.value.w = w
  cropPx.value.h = shape.value === 'RECT' ? Math.max(8, Math.round(w * 0.56)) : w
  applySizeToCrop()
  updatePreview()
}

function fitInside() {
  crop.value.x = Math.max(0, Math.min(crop.value.x, 100 - crop.value.w))
  crop.value.y = Math.max(0, Math.min(crop.value.y, 100 - crop.value.h))
}

function startMoveCrop(event) {
  const stageEl = stage.value
  if (!stageEl) return
  const rect = stageEl.getBoundingClientRect()
  const sx = event.clientX
  const sy = event.clientY
  const start = { ...crop.value }

  const onMove = (e) => {
    const dx = ((e.clientX - sx) / rect.width) * 100
    const dy = ((e.clientY - sy) / rect.height) * 100
    crop.value.x = start.x + dx
    crop.value.y = start.y + dy
    fitInside()
  }
  const onUp = () => {
    window.removeEventListener('mousemove', onMove)
    window.removeEventListener('mouseup', onUp)
    syncPxFromCrop()
    updatePreview()
  }
  window.addEventListener('mousemove', onMove)
  window.addEventListener('mouseup', onUp)
}

function startResize(event, corner) {
  const stageEl = stage.value
  if (!stageEl) return
  const rect = stageEl.getBoundingClientRect()
  const sx = event.clientX
  const sy = event.clientY
  const start = { ...crop.value }
  const { w: nw, h: nh } = naturalSize.value

  const onMove = (e) => {
    const dx = ((e.clientX - sx) / rect.width) * 100
    const dy = ((e.clientY - sy) / rect.height) * 100
    let { x, y, w, h } = start
    if (corner.includes('e')) w = start.w + dx
    if (corner.includes('s')) h = start.h + dy
    if (corner.includes('w')) {
      w = start.w - dx
      x = start.x + dx
    }
    if (corner.includes('n')) {
      h = start.h - dy
      y = start.y + dy
    }
    w = Math.max(4, w)
    h = Math.max(4, h)
    // 圆/方锁 1:1：按像素算，非正方形原图也不会裁成椭圆
    if (shape.value !== 'RECT') {
      const targetH = (w / 100) * nw / nh * 100
      if (corner.includes('n')) {
        y = start.y + (start.h - targetH)
      }
      h = targetH
    }
    crop.value = { x, y, w, h }
    fitInside()
  }
  const onUp = () => {
    window.removeEventListener('mousemove', onMove)
    window.removeEventListener('mouseup', onUp)
    syncPxFromCrop()
    updatePreview()
  }
  window.addEventListener('mousemove', onMove)
  window.addEventListener('mouseup', onUp)
}

/** 把裁剪结果画到 canvas，供预览与最终导出 */
function drawCropped(canvas) {
  const el = img.value
  if (!el) return
  const nw = el.naturalWidth
  const nh = el.naturalHeight
  const sx = (crop.value.x / 100) * nw
  const sy = (crop.value.y / 100) * nh
  const sw = (crop.value.w / 100) * nw
  const sh = (crop.value.h / 100) * nh
  canvas.width = Math.max(1, Math.round(sw))
  canvas.height = Math.max(1, Math.round(sh))
  const ctx = canvas.getContext('2d')
  ctx.drawImage(el, sx, sy, sw, sh, 0, 0, canvas.width, canvas.height)
  // 圆形章：把方框四角抹成透明，否则盖到纸上会带一块背景
  if (shape.value === 'CIRCLE') {
    ctx.globalCompositeOperation = 'destination-in'
    ctx.beginPath()
    ctx.arc(canvas.width / 2, canvas.height / 2, Math.min(canvas.width, canvas.height) / 2, 0, Math.PI * 2)
    ctx.fill()
    ctx.globalCompositeOperation = 'source-over'
  }
}

function updatePreview() {
  if (!img.value) return
  const canvas = document.createElement('canvas')
  drawCropped(canvas)
  previewUrl.value = canvas.toDataURL('image/png')
  classify(canvas)
}

/**
 * 裁剪结果分类，用于校验用户选的形状是否靠谱。
 * 只看"外接不透明区域"和"四角是否有内容"：圆章四角透明，方章四角有内容。
 */
function classify(canvas) {
  try {
    const { width, height } = canvas
    const data = canvas.getContext('2d').getImageData(0, 0, width, height).data
    const opaque = (x, y) => {
      const i = (Math.floor(y) * width + Math.floor(x)) * 4
      return data[i + 3] > 30 && !(data[i] > 240 && data[i + 1] > 240 && data[i + 2] > 240)
    }
    const size = Math.max(2, Math.round(Math.min(width, height) * 0.12))
    const corners = [[0, 0], [width - size, 0], [0, height - size], [width - size, height - size]]
    let hit = 0
    let total = 0
    for (const [cx, cy] of corners) {
      for (let y = cy; y < cy + size; y++) {
        for (let x = cx; x < cx + size; x++) {
          total++
          if (opaque(x, y)) hit++
        }
      }
    }
    const cornerRatio = total ? hit / total : 0
    const wh = width / height
    const detected = wh > 1.12 || wh < 0.89 ? 'RECT' : cornerRatio < 0.15 ? 'CIRCLE' : 'SQUARE'
    const names = { CIRCLE: '圆形', SQUARE: '方形', RECT: '长方形' }
    classifyHint.value = detected === shape.value
      ? `与所选形状一致（宽高比 ${wh.toFixed(2)}）`
      : `检测更像${names[detected]}（宽高比 ${wh.toFixed(2)}，四角内容 ${(cornerRatio * 100).toFixed(0)}%）`
  } catch {
    classifyHint.value = ''
  }
}

function confirm() {
  const canvas = document.createElement('canvas')
  drawCropped(canvas)
  cropping.value = true
  canvas.toBlob((blob) => {
    cropping.value = false
    if (!blob) return
    emit('confirm', { blob, shape: shape.value, pixelWidth: canvas.width, pixelHeight: canvas.height })
  }, 'image/png')
}

onMounted(onImageLoad)
</script>

<style scoped>
.cropper {
  display: flex;
  gap: 16px;
}
.left {
  flex: 1;
  min-width: 0;
}
.stage {
  position: relative;
  background: #f5f7fa;
  border: 1px solid #ebeef5;
  overflow: hidden;
  cursor: crosshair;
}
.stage-img {
  width: 100%;
  display: block;
  user-select: none;
}
.crop {
  position: absolute;
  border: 1px solid #fff;
  outline: 1px solid #409eff;
  box-shadow: 0 0 0 9999px rgba(0, 0, 0, 0.45);
  cursor: move;
  box-sizing: border-box;
}
.crop.circle {
  border-radius: 50%;
}
.crop.circle .grid {
  display: none;
}
/* 圆形章：手柄放到圆周 45° 位置，而不是方框角上 */
.crop.circle .corner-nw {
  left: 14.65%;
  top: 14.65%;
}
.crop.circle .corner-ne {
  right: 14.65%;
  top: 14.65%;
}
.crop.circle .corner-sw {
  left: 14.65%;
  bottom: 14.65%;
}
.crop.circle .corner-se {
  right: 14.65%;
  bottom: 14.65%;
}
.grid {
  position: absolute;
  background: rgba(255, 255, 255, 0.5);
}
.grid.v1,
.grid.v2 {
  top: 0;
  bottom: 0;
  width: 1px;
}
.grid.v1 {
  left: 33.3%;
}
.grid.v2 {
  left: 66.6%;
}
.grid.h1,
.grid.h2 {
  left: 0;
  right: 0;
  height: 1px;
}
.grid.h1 {
  top: 33.3%;
}
.grid.h2 {
  top: 66.6%;
}
.corner {
  position: absolute;
  width: 12px;
  height: 12px;
  background: #409eff;
  border: 1px solid #fff;
  border-radius: 2px;
  z-index: 3;
}
.corner-nw {
  left: -6px;
  top: -6px;
  cursor: nwse-resize;
}
.corner-ne {
  right: -6px;
  top: -6px;
  cursor: nesw-resize;
}
.corner-sw {
  left: -6px;
  bottom: -6px;
  cursor: nesw-resize;
}
.corner-se {
  right: -6px;
  bottom: -6px;
  cursor: nwse-resize;
}
.right {
  width: 320px;
  flex: none;
}
.preview-col {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 6px;
}
.percent-row {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.crop-preview {
  border: 1px dashed #dcdfe6;
  background: #fff;
}
.classify {
  font-size: 12px;
  color: #909399;
  line-height: 1.5;
}
.pct-btn {
  margin-left: 0 !important;
}
.hint {
  font-size: 12px;
  color: #909399;
}
.actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}
</style>
