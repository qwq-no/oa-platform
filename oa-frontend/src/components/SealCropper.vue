<template>
  <div class="cropper">
    <div class="left">
      <div class="stage" ref="stage" @mousedown.self="startMoveCrop">
        <img ref="img" :src="src" class="stage-img" draggable="false" @load="onImageLoad" />
        <!-- 裁剪框：box-shadow 把框外压暗，不需要四块遮罩 -->
        <div class="crop" :style="cropStyle" @mousedown.stop.prevent="startMoveCrop">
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

        <el-form-item label="宽 mm">
          <el-input-number v-model="widthMm" :min="10" :max="80" :step="1" @change="onSizeChange" />
        </el-form-item>
        <el-form-item v-if="shape === 'RECT'" label="高 mm">
          <el-input-number v-model="heightMm" :min="5" :max="80" :step="1" @change="onSizeChange" />
        </el-form-item>

        <el-form-item label="预览">
          <div class="preview-row">
            <img v-if="previewUrl" :src="previewUrl" class="crop-preview" :style="previewStyle" />
            <span v-else class="hint">—</span>
            <span class="hint">{{ sizeText }}</span>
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
/**
 * 印章裁剪：左边拖框（框外压暗），右边选形状与物理尺寸，确认后裁出 PNG。
 * <p>
 * 坐标系用百分比（相对图片显示尺寸），和预览组件一致；
 * 但"宽高比"要按图片真实像素算，否则非正方形原图会裁出椭圆。
 */
import { computed, onMounted, ref } from 'vue'

const props = defineProps({
  src: { type: String, required: true },
})
const emit = defineEmits(['confirm', 'cancel'])

const CORNERS = ['nw', 'ne', 'sw', 'se']

const stage = ref(null)
const img = ref(null)
const shape = ref('CIRCLE')
const widthMm = ref(42)
const heightMm = ref(42)
const cropping = ref(false)
const previewUrl = ref('')
const classifyHint = ref('')
const naturalSize = ref({ w: 1, h: 1 })

// 裁剪框（百分比）
const crop = ref({ x: 10, y: 10, w: 80, h: 80 })

const cropStyle = computed(() => ({
  left: crop.value.x + '%',
  top: crop.value.y + '%',
  width: crop.value.w + '%',
  height: crop.value.h + '%',
}))

const previewStyle = computed(() => ({
  width: widthMm.value * 2 + 'px',
  height: (shape.value === 'RECT' ? heightMm.value : widthMm.value) * 2 + 'px',
  objectFit: 'contain',
}))

const sizeText = computed(() =>
  shape.value === 'RECT'
    ? `${widthMm.value} × ${heightMm.value} mm`
    : `${widthMm.value} × ${widthMm.value} mm`,
)

function onImageLoad() {
  const el = img.value
  if (!el) return
  naturalSize.value = { w: el.naturalWidth || 1, h: el.naturalHeight || 1 }
  crop.value = { x: 10, y: 10, w: 80, h: 80 }
  onShapeChange()
  updatePreview()
}

/** 圆形/方形锁 1:1：百分比要按真实像素换算，否则非正方形原图会被拉成椭圆 */
function lockRatio() {
  if (shape.value === 'RECT') return
  const { w: nw, h: nh } = naturalSize.value
  // 目标：裁出区域的像素宽 == 像素高
  crop.value.h = Math.min(95, (crop.value.w * nw) / nh)
  if (crop.value.h > 95) {
    crop.value.h = 95
    crop.value.w = Math.min(95, (crop.value.h * nh) / nw)
  }
  fitInside()
}

function fitInside() {
  crop.value.x = Math.max(0, Math.min(crop.value.x, 100 - crop.value.w))
  crop.value.y = Math.max(0, Math.min(crop.value.y, 100 - crop.value.h))
}

function onShapeChange() {
  if (shape.value === 'RECT') {
    heightMm.value = Math.max(5, Math.round(widthMm.value * 0.56))
  } else {
    heightMm.value = widthMm.value
    lockRatio()
  }
  updatePreview()
}

function onSizeChange() {
  heightMm.value = shape.value === 'RECT' ? heightMm.value : widthMm.value
  updatePreview()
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
    w = Math.max(8, w)
    h = Math.max(8, h)
    crop.value = { x, y, w, h }
    if (shape.value !== 'RECT') {
      // 锁比例：以宽为准推算高，再贴边
      const { w: nw, h: nh } = naturalSize.value
      crop.value.h = Math.min(100 - crop.value.y, (crop.value.w * nw) / nh)
    }
    fitInside()
  }
  const onUp = () => {
    window.removeEventListener('mousemove', onMove)
    window.removeEventListener('mouseup', onUp)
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
  canvas.getContext('2d').drawImage(el, sx, sy, sw, sh, 0, 0, canvas.width, canvas.height)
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
      // 透明或有色都算"有内容"；纯白当空白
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
    if (detected !== shape.value) {
      classifyHint.value = `检测更像${names[detected]}（宽高比 ${wh.toFixed(2)}，四角内容 ${(cornerRatio * 100).toFixed(0)}%），确认下形状？`
    } else {
      classifyHint.value = `与所选形状一致（宽高比 ${wh.toFixed(2)}）`
    }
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
    emit('confirm', {
      blob,
      shape: shape.value,
      widthMm: widthMm.value,
      heightMm: shape.value === 'RECT' ? heightMm.value : widthMm.value,
    })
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
  width: 280px;
}
.preview-row {
  display: flex;
  align-items: center;
  gap: 10px;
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
