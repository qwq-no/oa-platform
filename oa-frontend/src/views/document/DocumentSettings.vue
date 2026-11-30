<template>
  <div class="doc-settings">
    <el-row :gutter="16">
      <el-col :span="6">
        <el-card shadow="never">
          <template #header>
            <div class="head">
              <span>文档模板</span>
              <el-upload :auto-upload="false" :show-file-list="false" accept=".docx" :on-change="uploadTemplate">
                <el-button size="small" type="primary" :loading="uploading">上传</el-button>
              </el-upload>
            </div>
          </template>
          <el-empty v-if="templates.length === 0" description="还没有模板" :image-size="60" />
          <div v-else class="tpl-items">
            <div
              v-for="t in templates"
              :key="t.id"
              class="tpl-item"
              :class="{ active: current && current.id === t.id }"
              @click="selectTemplate(t)"
            >
              <div class="name">{{ t.name }}</div>
              <div class="sub">{{ t.code }} · {{ t.docType }}</div>
            </div>
          </div>
        </el-card>
      </el-col>

      <el-col :span="18">
        <el-card v-if="!current" shadow="never">
          <el-empty description="选择左侧模板开始标注" />
        </el-card>

        <el-card v-else shadow="never">
          <template #header>
            <div class="head">
              <span>{{ current.name }}（{{ current.code }}）</span>
              <el-button size="small" :loading="loading" @click="loadAll">刷新</el-button>
            </div>
          </template>

          <el-tabs v-model="tab">
            <el-tab-pane label="字段标注" name="fields">
              <el-row :gutter="16">
                <el-col :span="9">
                  <div
                    class="preview-box"
                    ref="previewBox"
                    @wheel.prevent="onWheel"
                    @mousedown="onPanStart"
                  >
                    <div v-if="previewUrl" class="preview-transform" :style="previewStyle">
                      <img :src="previewUrl" alt="页面预览" draggable="false" />
                      <template v-for="a in anchorsOnPage" :key="a.key">
                        <div
                          v-if="a.bindType === 'BOX' || showStructural || a.index === selectedIndex"
                          class="anchor-box"
                          :class="{ inactive: !a.fieldKey, active: a.index === selectedIndex, readonly: a.bindType !== 'BOX' }"
                          :style="anchorStyle(a)"
                          :title="boxTitle(a)"
                          @mousedown.stop.prevent="onBoxMouseDown($event, a)"
                          @click.stop="selectRow(a.index)"
                        >
                          <span class="anchor-no">{{ a.no }}</span>
                          <span class="handle handle-r" @mousedown.stop.prevent="startResize($event, a, 'w')" />
                          <span class="handle handle-b" @mousedown.stop.prevent="startResize($event, a, 'h')" />
                          <span class="handle handle-rb" @mousedown.stop.prevent="startResize($event, a, 'both')" />
                        </div>
                      </template>
                    </div>
                    <div v-else class="ph">无预览</div>
                  </div>
                  <p class="hint">
                    滚轮缩放，按住拖动平移；红框 = 坐标框（可拖可缩放，按它绘制）；
                    结构锚点的框只在选中该行时显示（位置由文档结构决定）
                  </p>
                  <el-checkbox v-model="showStructural" size="small">显示全部结构锚点框</el-checkbox>
                </el-col>

                <el-col :span="15">
                  <div class="toolbar">
<el-button size="small" type="primary" @click="addRow">新增字段</el-button>
                    <el-button size="small" @click="addBoxRow">新增定位框</el-button>
                    <el-button size="small" :loading="detecting" @click="runDetect">自动识别</el-button>
                    <el-button size="small" type="success" :loading="saving" @click="save">保存</el-button>
                    <el-button size="small" @click="resetView">重置视图</el-button>
                    <span class="hint">坐标框可拖动/缩放；单元格与段落锚点由文档结构决定，框仅示意</span>
                  </div>

                  <el-table
                    :data="rows"
                    border
                    size="small"
                    max-height="430"
                    :row-class-name="rowClassName"
                    @row-click="onRowClick"
                  >
                    <el-table-column label="字段键" width="120">
                      <template #default="{ row }">
                        <el-input v-model="row.fieldKey" size="small" placeholder="留空=常量" />
                      </template>
                    </el-table-column>

                    <el-table-column label="绑定" width="86">
                      <template #default="{ row }">
                        <el-select v-model="row.bindType" size="small">
                          <el-option label="坐标框" value="BOX" />
                          <el-option label="段落" value="TEXT" />
                          <el-option label="单元格" value="CELL" />
                        </el-select>
                      </template>
                    </el-table-column>

                    <el-table-column label="位置" width="260">
                      <template #default="{ row }">
                        <template v-if="row.bindType === 'CELL'">
                          <el-select
                            size="small"
                            filterable
                            placeholder="选单元格"
                            :model-value="cellKeyOf(row)"
                            @update:model-value="(v) => applyCell(row, v)"
                          >
                            <el-option
                              v-for="cell in grid"
                              :key="cellKey(cell)"
                              :label="cellOptionLabel(cell)"
                              :value="cellKey(cell)"
                            />
                          </el-select>
                                                  </template>
                        <template v-else-if="row.bindType === 'TEXT'">
                          <div class="box-inputs">
                            <el-input-number v-model="row.r" :min="0" size="small" controls-position="right" />
                            <el-input-number v-model="row.charStart" :min="0" size="small" controls-position="right" />
                            <el-input-number v-model="row.charLen" :min="0" size="small" controls-position="right" />
                          </div>
                          <div class="pos-mini">
                            段落 / 字符起 / 替换长 ·
                            <el-button link type="primary" size="small" @click="convertToBox(row)">转坐标框</el-button>
                          </div>
                        </template>
                        <template v-else>
                          <div class="box-inputs">
                            <el-input-number v-model="row.xPct" :min="0" :max="100" size="small" controls-position="right" />
                            <el-input-number v-model="row.yPct" :min="0" :max="100" size="small" controls-position="right" />
                            <el-input-number v-model="row.wPct" :min="1" :max="100" size="small" controls-position="right" />
                            <el-input-number v-model="row.hPct" :min="1" :max="100" size="small" controls-position="right" />
                          </div>
                          <div class="pos-mini">x / y / 宽 / 高（%）</div>
                        </template>
                      </template>
                    </el-table-column>

                    <el-table-column label="内容（左右可加字，中间是值）" width="340">
                      <template #default="{ row }">
                        <div class="content-cell">
                          <el-input v-model="row.leftText" size="small" placeholder="前置" />
                          <span class="token" :class="{ unbound: !row.fieldKey }">字段</span>
                          <el-input v-model="row.rightText" size="small" placeholder="后置" />
                        </div>
                      </template>
                    </el-table-column>
                    <el-table-column label="行数" width="76">
                      <template #default="{ row }">
                        <el-input-number
                          v-model="row.lineRows"
                          :min="1"
                          :max="8"
                          size="small"
                          controls-position="right"
                          @change="syncRows(row)"
                        />
                      </template>
                    </el-table-column>

                    <el-table-column label="字号" width="80">
                      <template #default="{ row }">
                        <el-input-number v-model="row.fontSize" :min="6" :max="36" size="small" controls-position="right" />
                      </template>
                    </el-table-column>
                    <el-table-column label="B" width="46">
                      <template #default="{ row }">
                        <el-checkbox v-model="row.bold" />
                      </template>
                    </el-table-column>
                    <el-table-column label="对齐" width="84">
                      <template #default="{ row }">
                        <el-select v-model="row.align" size="small">
                          <el-option label="左" value="LEFT" />
                          <el-option label="中" value="CENTER" />
                          <el-option label="右" value="RIGHT" />
                        </el-select>
                      </template>
                    </el-table-column>
                    <el-table-column label="色" width="62">
                      <template #default="{ row }">
                        <el-color-picker v-model="row.color" size="small" />
                      </template>
                    </el-table-column>
                    <el-table-column label="" width="52">
                      <template #default="{ $index }">
                        <el-button link type="danger" size="small" @click="rows.splice($index, 1)">删</el-button>
                      </template>
                    </el-table-column>
                  </el-table>
                </el-col>
              </el-row>
            </el-tab-pane>

            <el-tab-pane label="印章位置" name="seal">
              <el-row :gutter="16">
                <el-col :span="10">
                  <div v-if="previewUrl" ref="canvasRef" class="seal-canvas" @click="placeSeal">
                    <img :src="previewUrl" class="page-img" draggable="false" alt="页面预览" />
                    <img
                      v-if="selectedSeal && selectedSeal.preview"
                      :src="selectedSeal.preview"
                      class="seal-on-page"
                      draggable="false"
                      :style="sealStyle"
                      @mousedown.stop.prevent="startMove"
                    />
                  </div>
                  <div v-else class="ph big">无预览</div>
                  <p class="hint">点一下定位，按住印章拖动微调。</p>
                </el-col>

                <el-col :span="14">
                  <el-form label-width="90px" size="small">
                    <el-form-item label="印章">
                      <el-select v-model="sealId" placeholder="选择印章" style="width: 220px">
                        <el-option v-for="s in seals" :key="s.id" :label="s.name" :value="s.id" />
                      </el-select>
                    </el-form-item>
                    <el-form-item label="直径 %">
                      <el-input-number v-model="sealPos.diameterPct" :min="4" :max="40" />
                    </el-form-item>
                    <el-form-item label="位置">
                      <span class="hint">X {{ sealPos.xPct }}% · Y {{ sealPos.yPct }}%</span>
                    </el-form-item>
                  </el-form>
                  <el-button type="primary" size="small" :loading="savingSeal" @click="saveSeal">保存印章位置</el-button>
                </el-col>
              </el-row>
            </el-tab-pane>
          </el-tabs>
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import {
  createTemplate,
  detectLayoutFields,
  fetchPreviewBlob,
  getLayoutFields,
  getSealPosition,
  getTemplateGrid,
  listSeals,
  listTemplates,
  saveLayoutFields,
  saveSealPosition,
  sealImage,
} from '@/api/document'

const templates = ref([])
const current = ref(null)
const grid = ref([])
const rows = ref([])
const tab = ref('fields')
const previewUrl = ref('')
const loading = ref(false)
const saving = ref(false)
const detecting = ref(false)
const uploading = ref(false)
const seals = ref([])
const sealId = ref(null)
const sealPos = ref({ xPct: 44, yPct: 60, diameterPct: 14 })
const savingSeal = ref(false)
const canvasRef = ref(null)

const selectedSeal = computed(() => seals.value.find((s) => s.id === sealId.value))
const sealStyle = computed(() => ({
  left: sealPos.value.xPct + '%',
  top: sealPos.value.yPct + '%',
  width: sealPos.value.diameterPct + '%',
}))

onMounted(async () => {
  await Promise.all([loadTemplates(), loadSeals()])
})

async function loadTemplates() {
  const res = await listTemplates()
  templates.value = res.data || []
  if (templates.value.length && !current.value) {
    await selectTemplate(templates.value[0])
  }
}

async function loadSeals() {
  const res = await listSeals()
  const list = res.data || []
  seals.value = await Promise.all(
    list.map(async (s) => {
      try {
        const blob = await sealImage(s.id)
        return { ...s, preview: URL.createObjectURL(blob) }
      } catch {
        return { ...s, preview: '' }
      }
    }),
  )
}

async function selectTemplate(t) {
  current.value = t
  rows.value = []
  grid.value = []
  previewUrl.value = ''
  await loadAll()
}

async function loadAll() {
  if (!current.value) return
  loading.value = true
  try {
    const [g, f] = await Promise.all([getTemplateGrid(current.value.id), getLayoutFields(current.value.id)])
    grid.value = g.data || []
    rows.value = (f.data || []).map((r) => splitContent({ ...r, bold: r.bold === 1 }))
    await loadPreview()
    await loadSealPos()
    // 新模板还没有绑定时，先用规则跑一遍，给出默认字段
    if (rows.value.length === 0 && grid.value.length > 0) {
      await runDetect(true)
    }
  } finally {
    loading.value = false
  }
}

/** 规则识别：不调模型，建模板时跑一次即可 */
async function runDetect(silent = false) {
  if (!current.value) return
  detecting.value = true
  try {
    const res = await detectLayoutFields(current.value.id)
    const detected = (res.data || []).map((r) =>
      splitContent({
        ...r,
        bold: r.bold === 1,
        leftText: '',
        rightText: '',
        literalText: '',
      }),
    )
    if (detected.length === 0) {
      if (!silent) ElMessage.warning('没识别到字段，请手工新增')
      return
    }
    rows.value = detected
    if (!silent) ElMessage.success('识别到 ' + detected.length + ' 个字段，确认后请点保存')
  } catch (e) {
    if (!silent) ElMessage.error(e?.response?.data?.msg || '识别失败')
  } finally {
    detecting.value = false
  }
}

async function loadPreview() {
  try {
    const blob = await fetchPreviewBlob(current.value.docxFileId, 1)
    if (previewUrl.value) URL.revokeObjectURL(previewUrl.value)
    previewUrl.value = URL.createObjectURL(blob)
  } catch {
    previewUrl.value = ''
  }
}

async function loadSealPos() {
  try {
    const res = await getSealPosition(current.value.id)
    if (res.data) {
      sealId.value = res.data.sealId
      sealPos.value = {
        xPct: Number(res.data.xPct ?? 44),
        yPct: Number(res.data.yPct ?? 60),
        diameterPct: Number(res.data.diameterPct ?? 14),
      }
    }
  } catch {
    // 未配置时忽略
  }
}

function tokenOf(row) {
  return row.fieldKey ? '${' + row.fieldKey + '}' : ''
}

/** 内容模板 → 左文字 / 右文字（或常量） */
function splitContent(row) {
  const tpl = row.contentTemplate || ''
  const token = tokenOf(row)
  if (!row.fieldKey || !token) {
    row.literalText = tpl
    row.leftText = ''
    row.rightText = ''
    return row
  }
  if (tpl.includes(token)) {
    const [left, ...rest] = tpl.split(token)
    row.leftText = left
    row.rightText = rest.join(token)
  } else {
    // 老数据或手误：整体当作后置文字，仍保证占位符存在
    row.leftText = ''
    row.rightText = tpl
  }
  return row
}

/** 左文字 / 右文字 → 内容模板 */
function joinContent(row) {
  if (!row.fieldKey) {
    return row.literalText || ''
  }
  return (row.leftText || '') + tokenOf(row) + (row.rightText || '')
}

// ---------- 预览缩放 / 平移 ----------

const previewBox = ref(null)
const zoom = ref(1)
const panX = ref(0)
const panY = ref(0)

const previewStyle = computed(() => ({
  transform: 'translate(' + panX.value + 'px,' + panY.value + 'px) scale(' + zoom.value + ')',
  transformOrigin: 'top left',
  cursor: 'grab',
  userSelect: 'none',
}))

/** 当前预览页（第 1 页）上要画的锚点：有纸面坐标的才算 */
const anchorsOnPage = computed(() =>
  rows.value
    .map((r, i) => ({ ...r, index: i, no: i + 1, key: r.id || 'row-' + i }))
    .filter((r) => r.xPct != null && r.yPct != null && r.wPct != null && r.hPct != null)
    .filter((r) => (r.page == null ? 1 : r.page) === 1),
)

const selectedIndex = ref(-1)
/** 结构锚点（单元格/段落）默认不画框：它们的位置由文档结构决定，画出来只会跟坐标框混淆 */
const showStructural = ref(false)

function anchorStyle(a) {
  return {
    left: a.xPct + '%',
    top: a.yPct + '%',
    width: a.wPct + '%',
    height: a.hPct + '%',
  }
}

function boxTitle(a) {
  const name = (a.fieldKey || '未指定字段') + ' · ' + (a.label || '')
  return a.bindType === 'BOX'
    ? name + '（按此位置绘制，可拖动 / 右下角缩放）'
    : name + '（结构锚点：生成按文档结构走，拖动只移动预览框）'
}

/** 结构锚点第一次被拖动时提示一次，避免"拖了以为生成变了" */
let structureWarningShown = false

function selectRow(index) {
  selectedIndex.value = index
}

function rowClassName({ row }) {
  return rows.value.indexOf(row) === selectedIndex.value ? 'row-active' : ''
}

function onRowClick(row) {
  selectedIndex.value = rows.value.indexOf(row)
}

/** 所有框都能拖；结构锚点拖了只影响预览定位，要按坐标绘制得先"转坐标框" */
function onBoxMouseDown(event, a) {
  if (a.bindType !== 'BOX' && !structureWarningShown) {
    structureWarningShown = true
    ElMessage.warning('这是结构锚点：拖动只移动预览框，生成位置仍由文档结构决定')
  }
  startDrag(event, a)
}

/** 把结构锚点转成坐标框：按预览位置绘制，不再写回文档结构 */
function convertToBox(row) {
  row.bindType = 'BOX'
  if (row.xPct == null || row.yPct == null) {
    row.xPct = 40
    row.yPct = 50
    row.wPct = 22
    row.hPct = 3
  }
  if (row.page == null) row.page = 1
  row.t = null
  row.r = null
  row.c = null
  row.charStart = null
  row.charLen = null
  ElMessage.success('已转为坐标框：按预览位置绘制到 PDF')
}

function dragContext(event) {
  // 百分比要相对整页，而不是相对框本身（缩放后的 rect 会自动带上 transform）
  const container = event.currentTarget.closest('.preview-transform') || event.currentTarget.parentElement
  return { rect: container.getBoundingClientRect() }
}

function startDrag(event, a) {
  selectRow(a.index)
  const row = rows.value[a.index]
  const { rect } = dragContext(event)
  const sx = event.clientX
  const sy = event.clientY
  const ox = Number(row.xPct) || 0
  const oy = Number(row.yPct) || 0
  const w = Number(row.wPct) || 10
  const h = Number(row.hPct) || 2

  const onMove = (e) => {
    const dx = ((e.clientX - sx) / rect.width) * 100
    const dy = ((e.clientY - sy) / rect.height) * 100
    row.xPct = clampRange(round2(ox + dx), 0, Math.max(0, 100 - w))
    row.yPct = clampRange(round2(oy + dy), 0, Math.max(0, 100 - h))
  }
  const onUp = () => {
    window.removeEventListener('mousemove', onMove)
    window.removeEventListener('mouseup', onUp)
  }
  window.addEventListener('mousemove', onMove)
  window.addEventListener('mouseup', onUp)
}

function startResize(event, a, mode = 'both') {
  selectRow(a.index)
  const row = rows.value[a.index]
  const { rect } = dragContext(event)
  const sx = event.clientX
  const sy = event.clientY
  const ow = Number(row.wPct) || 10
  const oh = Number(row.hPct) || 2
  const x = Number(row.xPct) || 0
  const y = Number(row.yPct) || 0

  const onMove = (e) => {
    const dw = ((e.clientX - sx) / rect.width) * 100
    const dh = ((e.clientY - sy) / rect.height) * 100
    if (mode === 'w' || mode === 'both') {
      row.wPct = clampRange(round2(ow + dw), 2, Math.max(2, 100 - x))
    }
    if (mode === 'h' || mode === 'both') {
      row.hPct = clampRange(round2(oh + dh), 1, Math.max(1, 100 - y))
    }
  }
  const onUp = () => {
    window.removeEventListener('mousemove', onMove)
    window.removeEventListener('mouseup', onUp)
  }
  window.addEventListener('mousemove', onMove)
  window.addEventListener('mouseup', onUp)
}

function clampRange(v, min, max) {
  return Math.min(max, Math.max(min, v))
}

function round2(v) {
  return Math.round(v * 100) / 100
}

/** 自由版式才需要坐标框：新增一条空框，拖到位置上再指定字段 */
function addBoxRow() {
  rows.value.push({
    fieldKey: '',
    label: '',
    bindType: 'BOX',
    t: null,
    r: null,
    c: null,
    charStart: null,
    charLen: null,
    page: 1,
    xPct: 40,
    yPct: 50,
    wPct: 22,
    hPct: 3,
    lineRows: 1,
    fontSize: 12,
    align: 'LEFT',
    color: '#000000',
    bold: false,
    leftText: '',
    rightText: '',
    literalText: '',
    contentTemplate: '',
  })
  selectedIndex.value = rows.value.length - 1
}

/**
 * 平移范围约束：内容比容器大时不允许把图拖出可视区（最多贴边），
 * 比容器小时直接居中。这样"用力一甩"也不会把文件甩丢。
 */
function clampPan() {
  const box = previewBox.value
  if (!box) return
  const img = box.querySelector('img')
  if (!img || !img.offsetWidth) return
  const bw = box.clientWidth
  const bh = box.clientHeight
  const cw = img.offsetWidth * zoom.value
  const ch = img.offsetHeight * zoom.value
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
  zoom.value = Math.min(5, Math.max(0.4, zoom.value * step))
  clampPan()
}

function onPanStart(event) {
  const sx = event.clientX
  const sy = event.clientY
  const ox = panX.value
  const oy = panY.value
  const onMove = (e) => {
    panX.value = ox + (e.clientX - sx)
    panY.value = oy + (e.clientY - sy)
    clampPan()
  }
  const onUp = () => {
    window.removeEventListener('mousemove', onMove)
    window.removeEventListener('mouseup', onUp)
  }
  window.addEventListener('mousemove', onMove)
  window.addEventListener('mouseup', onUp)
}

function resetView() {
  zoom.value = 1
  panX.value = 0
  panY.value = 0
  clampPan()
}
function cellKey(cell) {
  return `t${cell.t}r${cell.r}c${cell.c}`
}

function cellOptionLabel(cell) {
  const text = (cell.text || '').replace(/\s+/g, ' ').slice(0, 16)
  return `${text || '（空）'} · ${cellKey(cell)}`
}

function cellKeyOf(row) {
  if (row.t == null || row.r == null || row.c == null) return undefined
  return `t${row.t}r${row.r}c${row.c}`
}

function applyCell(row, key) {
  const m = /^t(\d+)r(\d+)c(\d+)$/.exec(key || '')
  if (!m) return
  row.t = Number(m[1])
  row.r = Number(m[2])
  row.c = Number(m[3])
}

function addRow() {
  rows.value.push({
    fieldKey: '',
    bindType: 'CELL',
    t: 0,
    r: rows.value.length,
    c: 1,
    charStart: 0,
    charLen: 0,
    xPct: 40,
    yPct: 60,
    wPct: 20,
    hPct: 4,
    lineRows: 1,
    fontSize: 12,
    align: 'LEFT',
    color: '#000000',
    bold: false,
    leftText: '',
    rightText: '',
    literalText: '',
    contentTemplate: '',
  })
}


async function save() {
  const unassigned = rows.value.filter((r) => !r.fieldKey || !r.fieldKey.trim())
  if (unassigned.length > 0) {
    ElMessage.warning(`有 ${unassigned.length} 条还没指定字段，保存后这些位置不会生成内容`)
  }
  saving.value = true
  try {
    const payload = rows.value.map((r) => ({
      ...r,
      contentTemplate: joinContent(r),
      bold: r.bold ? 1 : 0,
      // 坐标对所有锚点都保留：CELL/TEXT 不靠它写回，但预览上要画框
      xPct: r.xPct,
      yPct: r.yPct,
      wPct: r.wPct,
      hPct: r.hPct,
      // CELL / TEXT 都要带位置；BOX 只认百分比
      t: r.bindType === 'BOX' ? null : r.t,
      r: r.bindType === 'BOX' ? null : r.r,
      c: r.bindType === 'BOX' || r.bindType === 'TEXT' && r.t < 0 ? null : r.c,
      charStart: r.bindType === 'TEXT' ? r.charStart : null,
      charLen: r.bindType === 'TEXT' ? r.charLen : null,
      lineRows: r.lineRows || 1,
    }))
    await saveLayoutFields(current.value.id, payload)
    ElMessage.success('绑定已保存')
    await loadAll()
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '保存失败')
  } finally {
    saving.value = false
  }
}

async function uploadTemplate(file) {
  const name = file.name.replace(/\.docx$/i, '')
  uploading.value = true
  try {
    await createTemplate(file.raw, { code: `TPL-${Date.now()}`, name, docType: 'CONTRACT' })
    ElMessage.success('模板已上传')
    current.value = null
    await loadTemplates()
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '上传失败')
  } finally {
    uploading.value = false
  }
}

function placeSeal(event) {
  if (!canvasRef.value) return
  const rect = canvasRef.value.getBoundingClientRect()
  const x = ((event.clientX - rect.left) / rect.width) * 100
  const y = ((event.clientY - rect.top) / rect.height) * 100
  const half = sealPos.value.diameterPct / 2
  sealPos.value.xPct = clamp(x - half)
  sealPos.value.yPct = clamp(y - half)
}

function startMove(event) {
  if (!canvasRef.value) return
  const rect = canvasRef.value.getBoundingClientRect()
  const sx = event.clientX
  const sy = event.clientY
  const ox = sealPos.value.xPct
  const oy = sealPos.value.yPct
  const onMove = (e) => {
    sealPos.value.xPct = clamp(ox + ((e.clientX - sx) / rect.width) * 100)
    sealPos.value.yPct = clamp(oy + ((e.clientY - sy) / rect.height) * 100)
  }
  const onUp = () => {
    window.removeEventListener('mousemove', onMove)
    window.removeEventListener('mouseup', onUp)
  }
  window.addEventListener('mousemove', onMove)
  window.addEventListener('mouseup', onUp)
}

/** 行数变化时把框高按"行数 × 字号"重算，框和渲染的行高才对得上 */
function syncRows(row) {
  const lines = Math.max(1, Number(row.lineRows) || 1)
  const fs = Number(row.fontSize) || 12
  // A4 高度 842pt，行高按 1.35 倍字号估
  row.hPct = round2((lines * fs * 1.35) / 842 * 100)
}

function clamp(v, ...rest) {
  return Math.max(0, Math.min(100, Math.round(v)))
}

async function saveSeal() {
  if (!sealId.value) {
    ElMessage.warning('先选择印章')
    return
  }
  savingSeal.value = true
  try {
    await saveSealPosition({
      templateId: current.value.id,
      sealId: sealId.value,
      page: 1,
      xPct: sealPos.value.xPct,
      yPct: sealPos.value.yPct,
      diameterPct: sealPos.value.diameterPct,
      opacity: 0.9,
    })
    ElMessage.success('印章位置已保存')
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '保存失败')
  } finally {
    savingSeal.value = false
  }
}
</script>

<style scoped>
.doc-settings {
  padding: 4px;
}
.head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.tpl-items {
  max-height: 520px;
  overflow: auto;
}
.tpl-item {
  padding: 8px 10px;
  border-radius: 4px;
  cursor: pointer;
  border: 1px solid transparent;
}
.tpl-item:hover {
  background: #f5f7fa;
}
.tpl-item.active {
  background: #ecf5ff;
  border-color: #a0cfff;
}
.tpl-item .name {
  font-size: 14px;
  font-weight: 600;
}
.tpl-item .sub {
  font-size: 12px;
  color: #909399;
}
.preview-box {
  border: 1px solid #ebeef5;
  background: #fafafa;
  max-height: 72vh;
  overflow: auto;
}
.preview-box img {
  width: 100%;
  display: block;
}
/* 预览图与红框放在同一个缩放容器里，框才会跟着缩放/平移 */
.preview-transform {
  position: relative;
  display: inline-block;
  width: 100%;
}
.anchor-box {
  position: absolute;
  border: 1.5px solid #f56c6c;
  background: rgba(245, 108, 108, 0.12);
  box-sizing: border-box;
  cursor: move;
}
/* 悬停时抬到最上层：否则相邻框会盖住手柄，看起来"只能移动不能改大小" */
.anchor-box:hover {
  z-index: 7;
}
.anchor-box.readonly {
  cursor: move;
  border-style: dashed;
}
.anchor-box.active {
  border-color: #409eff;
  background: rgba(64, 158, 255, 0.18);
  box-shadow: 0 0 0 1px #409eff;
  z-index: 5;
}
.anchor-box.inactive {
  border-color: #909399;
  background: rgba(144, 147, 153, 0.12);
}
.anchor-box.inactive.active {
  border-color: #409eff;
}
/* 三个手柄：右边=调长度，下边=调高度，右下角=同时调 */
.handle {
  position: absolute;
  background: #409eff;
  border: 1px solid #fff;
  border-radius: 2px;
  z-index: 9;
}
.handle-r {
  right: -5px;
  top: 50%;
  width: 10px;
  height: 14px;
  margin-top: -7px;
  cursor: ew-resize;
}
.handle-b {
  left: 50%;
  bottom: -5px;
  width: 14px;
  height: 10px;
  margin-left: -7px;
  cursor: ns-resize;
}
.handle-rb {
  right: -6px;
  bottom: -6px;
  width: 12px;
  height: 12px;
  cursor: nwse-resize;
}
.anchor-no {
  position: absolute;
  left: -1px;
  top: -14px;
  font-size: 10px;
  line-height: 12px;
  color: #fff;
  background: #f56c6c;
  padding: 0 3px;
  border-radius: 2px;
}
.anchor-box.inactive .anchor-no {
  background: #909399;
}
/* 表格里选中的行与预览上的框联动 */
:deep(.row-active) {
  background: #ecf5ff !important;
}
.ph {
  height: 200px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #c0c4cc;
  font-size: 12px;
}
.ph.big {
  height: 380px;
}
.toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
}
.hint {
  color: #909399;
  font-size: 12px;
}
.content-cell {
  display: flex;
  align-items: center;
  gap: 4px;
}
.content-cell .el-input {
  flex: 1;
}
.token {
  flex: none;
  padding: 0 10px;
  line-height: 24px;
  background: #ecf5ff;
  border: 1px dashed #409eff;
  border-radius: 4px;
  color: #1f2d3d;
  font-size: 13px;
  font-weight: 700;
  letter-spacing: 1px;
  white-space: nowrap;
  user-select: none;
}
.token.unbound {
  background: #fafafa;
  border-color: #dcdfe6;
  color: #c0c4cc;
}
.pos-mini {
  font-size: 11px;
  color: #909399;
  margin-top: 2px;
}
.box-inputs {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 4px;
}
.box-inputs :deep(.el-input-number) {
  width: 100%;
}
.seal-canvas {
  position: relative;
  border: 1px solid #ebeef5;
  background: #fff;
  cursor: crosshair;
  user-select: none;
}
.page-img {
  width: 100%;
  display: block;
  pointer-events: none;
}
.seal-on-page {
  position: absolute;
  cursor: move;
  opacity: 0.9;
}
</style>









