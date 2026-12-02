<template>
  <div class="doc-settings">
    <el-row :gutter="16">
      <el-col :span="4">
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

      <el-col :span="20">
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
            <el-tab-pane label="字段标注" name="fields" class="pane-fields">
              <el-row :gutter="16">
                <el-col :span="9">
                  <div class="preview-side">
                  <PagePreview ref="fieldsPreview" :src="previewUrl">
                    <template v-for="a in anchorsOnPage" :key="a.key">
                      <div
                        v-if="true"
                        class="anchor-box"
                        :class="{ inactive: !a.fieldKey, active: a.index === selectedIndex, readonly: a.bindType !== 'BOX' }"
                        :style="anchorStyle(a)"
                        :title="boxTitle(a)"
                        @mousedown.stop.prevent="onBoxMouseDown($event, a)"
                        @mousemove="onBoxHover($event)"
                        @click.stop="selectRow(a.index)"
                      >
                        <span class="anchor-no">{{ a.no }}</span>
                        <!-- 命中区在 JS 里按像素算：靠边=改大小，中间=移动 -->
                      </div>
                    </template>
                  </PagePreview>
                  <p class="hint">
                    滚轮缩放，按住拖动平移（不会把图拖出可视区）；红框 = 坐标框（可拖可缩放，按它绘制）
                  </p>
                  </div>
                </el-col>

                <el-col :span="15">
                  <div class="fields-side">
                  <div class="toolbar">
<el-button size="small" type="primary" @click="addBoxRow">新增字段</el-button>
                    <el-button size="small" :loading="detecting" @click="runDetect">自动识别</el-button>
                    <el-button size="small" type="success" :loading="saving" @click="save">保存</el-button>
                    <el-button size="small" :disabled="!canUndo" @click="undo">撤回</el-button>
                    <el-button size="small" @click="openDict">字段字典</el-button>
                    <el-button size="small" @click="resetView">重置视图</el-button>
                    <span class="hint">Ctrl+S 保存 · Ctrl+Z 撤回（最多退到上次保存）· Delete 删选中</span>
                  </div>

                  <div class="table-wrap">
                  <el-table
                    :data="rows"
                    border
                    size="small"
                    height="100%"
                    :row-class-name="rowClassName"
                    @row-click="onRowClick"
                  >
                    <el-table-column label="字段键" width="105">
                      <template #default="{ row }">
                        <el-input v-model="row.fieldKey" size="small" placeholder="留空=常量" />
                      </template>
                    </el-table-column>

                    <el-table-column label="位置（%）" width="220">
                      <template #default="{ row }">
                        <div class="box-inputs">
                          <el-input-number v-model="row.xPct" :min="0" :max="100" :controls="false" size="small" />
                          <el-input-number v-model="row.yPct" :min="0" :max="100" :controls="false" size="small" />
                          <el-input-number v-model="row.wPct" :min="1" :max="100" :controls="false" size="small" />
                          <el-input-number v-model="row.hPct" :min="1" :max="100" :controls="false" size="small" />
                        </div>
                        <div class="pos-mini">x / y / 宽 / 高</div>
                      </template>
                    </el-table-column>

                    <el-table-column label="内容（左右可加字，中间是值）" min-width="200">
                      <template #default="{ row }">
                        <div class="content-cell">
                          <el-input v-model="row.leftText" size="small" placeholder="前置" />
                          <span class="token" :class="{ unbound: !row.fieldKey }">字段</span>
                          <el-input v-model="row.rightText" size="small" placeholder="后置" />
                        </div>
                      </template>
                    </el-table-column>

                    <!-- 字号/加粗/对齐/颜色偶尔才调，收进弹层，主表只留常用列 -->
                    <el-table-column label="样式" width="72">
                      <template #default="{ row }">
                        <el-popover trigger="click" :width="250" placement="left">
                          <template #reference>
                            <el-button size="small" link>字号 {{ row.fontSize || 10 }}</el-button>
                          </template>
                          <div class="style-panel">
                            <div class="sp-row">
                              <span>字号</span>
                              <el-input-number v-model="row.fontSize" :min="6" :max="36" size="small" />
                            </div>
                            <div class="sp-row">
                              <span>加粗</span>
                              <el-checkbox v-model="row.bold" :true-value="1" :false-value="0" />
                            </div>
                            <div class="sp-row">
                              <span>对齐</span>
                              <el-select v-model="row.align" size="small">
                                <el-option label="左" value="LEFT" />
                                <el-option label="中" value="CENTER" />
                                <el-option label="右" value="RIGHT" />
                              </el-select>
                            </div>
                            <div class="sp-row">
                              <span>颜色</span>
                              <el-color-picker v-model="row.color" size="small" />
                            </div>
                          </div>
                        </el-popover>
                      </template>
                    </el-table-column>
                    <el-table-column label="" width="52" fixed="right">
                      <template #default="{ $index }">
                        <el-button link type="danger" size="small" @click="deleteAt($index)">删</el-button>
                      </template>
                    </el-table-column>
                  </el-table>
                  </div>
                  </div>
                </el-col>
              </el-row>
            </el-tab-pane>

            <el-tab-pane label="印章位置" name="seal">
              <el-row :gutter="16">
                <el-col :span="10">
                  <div class="preview-side">
                  <PagePreview
                    ref="sealPreview"
                    :src="previewUrl"
                    empty-height="380px"
                    @page-click="placeSeal"
                  >
                    <img
                      v-if="selectedSeal && selectedSeal.preview"
                      :src="selectedSeal.preview"
                      class="seal-on-page"
                      draggable="false"
                      :style="sealStyle"
                      @mousedown.stop.prevent="startMove"
                    />
                  </PagePreview>
                  <p class="hint">点一下定位，按住印章拖动微调；大小用右边的规格选，不用手拖。</p>
                  </div>
                </el-col>

                <el-col :span="14">
                  <el-form label-width="90px" size="small">
                    <el-form-item label="印章方案">
                      <el-select v-model="schemeId" placeholder="选择方案" style="width: 190px" @change="onSchemeChange">
                        <el-option
                          v-for="s in schemes"
                          :key="s.id"
                          :label="`${s.name}（${(s.items || []).length} 个章）`"
                          :value="s.id"
                        />
                      </el-select>
                      <el-button size="small" style="margin-left: 8px" @click="newScheme">新建</el-button>
                      <el-button size="small" :disabled="!schemeId" @click="removeScheme">删除</el-button>
                    </el-form-item>
                    <el-form-item label="方案名">
                      <el-input v-model="schemeName" size="small" placeholder="例如：单章·右下" style="width: 220px" />
                    </el-form-item>
                    <el-form-item label="印章">
                      <el-select v-model="sealId" placeholder="选择印章" style="width: 190px">
                        <el-option v-for="s in seals" :key="s.id" :label="s.name" :value="s.id" />
                      </el-select>
                      <el-button size="small" style="margin-left: 8px" @click="addSealToScheme">加入本方案</el-button>
                    </el-form-item>
                    <el-form-item label="规格">
                      <el-select v-model="sealSizeMm" style="width: 190px" @change="onSealSizeChange">
                        <el-option
                          v-for="opt in SEAL_SIZES"
                          :key="opt.mm"
                          :label="opt.label + '（' + opt.mm + ' mm）'"
                          :value="opt.mm"
                        />
                        <el-option label="自定义" :value="0" />
                      </el-select>
                      <el-input-number
                        v-model="sealSizeMmCustom"
                        :min="10"
                        :max="80"
                        :step="1"
                        size="small"
                        style="margin-left: 8px; width: 120px"
                        @change="applySealDiameter"
                      />
                    </el-form-item>
                    <el-form-item label="位置 %">
                      <div class="seal-xy">
                        <span class="hint">X</span>
                        <el-input-number
                          v-model="sealPos.xPct"
                          :min="0"
                          :max="maxSealPercent.x"
                          :step="0.5"
                          :precision="2"
                          size="small"
                          controls-position="right"
                          @change="clampSealPos"
                        />
                        <span class="hint">Y</span>
                        <el-input-number
                          v-model="sealPos.yPct"
                          :min="0"
                          :max="maxSealPercent.y"
                          :step="0.5"
                          :precision="2"
                          size="small"
                          controls-position="right"
                          @change="clampSealPos"
                        />
                        <el-button link type="primary" size="small" @click="centerSeal">居中</el-button>
                      </div>
                    </el-form-item>
                  </el-form>

                  <el-table :data="schemeItems" size="small" border max-height="200" style="margin-bottom: 8px">
                    <el-table-column label="印章" width="130">
                      <template #default="{ row }">{{ sealName(row.sealId) }}</template>
                    </el-table-column>
                    <el-table-column label="页" width="56" prop="page" />
                    <el-table-column label="位置（%）" width="150">
                      <template #default="{ row }">{{ row.xPct }} , {{ row.yPct }}</template>
                    </el-table-column>
                    <el-table-column label="直径" width="80">
                      <template #default="{ row }">{{ row.diameterMm || '—' }} mm</template>
                    </el-table-column>
                    <el-table-column label="" width="56">
                      <template #default="{ $index }">
                        <el-button link type="danger" size="small" @click="schemeItems.splice($index, 1)">删</el-button>
                      </template>
                    </el-table-column>
                  </el-table>
                  <el-button type="primary" size="small" :loading="savingSeal" @click="saveSeal">保存方案</el-button>
                  <span class="hint" style="margin-left: 8px">方案只在设置页配；生成页选方案即可，不再调位置</span>
                </el-col>
              </el-row>
            </el-tab-pane>
          </el-tabs>
        </el-card>
      </el-col>
    </el-row>
    <el-dialog v-model="dictDialog" title="字段字典（别名只有你知道，按需补充）" width="860px" destroy-on-close>
      <div class="dict-toolbar">
        <span class="hint">这里维护"标签 → 字段键"的对应关系；识别时按标签自动匹配，匹配不上才需要手工补别名。</span>
        <el-button size="small" type="primary" @click="addDictRow">新增字段</el-button>
      </div>
      <el-table :data="dictRows" border size="small" max-height="440">
        <el-table-column label="字段键" width="150">
          <template #default="{ row }">
            <el-input v-model="row.fieldKey" size="small" placeholder="如 vessel" />
          </template>
        </el-table-column>
        <el-table-column label="显示名" width="140">
          <template #default="{ row }">
            <el-input v-model="row.label" size="small" placeholder="如 船名" />
          </template>
        </el-table-column>
        <el-table-column label="别名（逗号分隔，模板上出现的写法都写上）">
          <template #default="{ row }">
            <el-input v-model="row.aliasText" size="small" placeholder="Ocean Vessel, 船名, Vessel" />
          </template>
        </el-table-column>
        <el-table-column label="" width="60">
          <template #default="{ $index }">
            <el-button link type="danger" size="small" @click="dictRows.splice($index, 1)">删</el-button>
          </template>
        </el-table-column>
      </el-table>
      <template #footer>
        <el-button size="small" @click="dictDialog = false">取消</el-button>
        <el-button size="small" type="primary" :loading="dictSaving" @click="saveDict">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import PagePreview from '@/components/PagePreview.vue'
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
  listFieldDict,
  saveFieldDict,
  listSealSchemes,
  saveSealScheme,
  deleteSealScheme,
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
const fieldsPreview = ref(null)
const sealPreview = ref(null)

// 印章规格：实务上就那几种，手拖大小既不直观也容易拖成非标准尺寸
const SEAL_SIZES = [
  { label: '公章', mm: 42 },
  { label: '财务专用章', mm: 40 },
  { label: '合同专用章', mm: 38 },
  { label: '法人章', mm: 20 },
]
const A4_WIDTH_MM = 210
const A4_HEIGHT_MM = 297
const sealSizeMm = ref(42)
const sealSizeMmCustom = ref(42)

/** mm → 页面宽度的百分比 */
function mmToPct(mm) {
  return round2((Number(mm) || 0) / A4_WIDTH_MM * 100)
}

function onSealSizeChange(mm) {
  if (mm > 0) {
    sealSizeMmCustom.value = mm
    applySealDiameter(mm)
  }
}

function applySealDiameter(mm) {
  const value = Number(mm) || Number(sealSizeMmCustom.value) || 42
  sealPos.value.diameterPct = mmToPct(value)
  clampSealPos()
}

/** 印章是方的还是条章取决于图片本身：圆/方章比例 1:1，条章会更高或更宽 */
const sealAspect = ref(1)

// 注意：这里不能直接写 watch(selectedSeal, ...)——selectedSeal 声明在下方，
// const 不提升，setup 阶段会抛 "Cannot access before initialization"，整页白屏。
watch(
  () => seals.value.find((s) => s.id === sealId.value)?.preview,
  (src) => {
    if (!src) return
    const img = new Image()
    img.onload = () => {
      if (img.naturalWidth > 0) {
        sealAspect.value = img.naturalHeight / img.naturalWidth
        clampSealPos()
      }
    }
    img.src = src
  },
)

/** 印章能放的最大左上角百分比：横向按宽度占比，纵向按高度占比（要乘宽高比） */
const maxSealPercent = computed(() => {
  const d = Number(sealPos.value.diameterPct) || 0
  const dy = d * (A4_WIDTH_MM / A4_HEIGHT_MM) * (sealAspect.value || 1)
  return {
    x: round2(Math.max(0, 100 - d)),
    y: round2(Math.max(0, 100 - dy)),
  }
})

function clampSealPos() {
  const d = Number(sealPos.value.diameterPct) || 0
  const dy = d * (A4_WIDTH_MM / A4_HEIGHT_MM) * (sealAspect.value || 1)
  sealPos.value.xPct = round2(clampRange(Number(sealPos.value.xPct) || 0, 0, Math.max(0, 100 - d)))
  sealPos.value.yPct = round2(clampRange(Number(sealPos.value.yPct) || 0, 0, Math.max(0, 100 - dy)))
}

/** 一键放到页面正中（偏下一点，符合盖章习惯） */
function centerSeal() {
  const d = Number(sealPos.value.diameterPct) || 0
  const dy = d * (A4_WIDTH_MM / A4_HEIGHT_MM) * (sealAspect.value || 1)
  sealPos.value.xPct = round2((100 - d) / 2)
  sealPos.value.yPct = round2(Math.max(0, Math.min(100 - dy, 62 - dy / 2)))
  clampSealPos()
}

const selectedSeal = computed(() => seals.value.find((s) => s.id === sealId.value))
const sealStyle = computed(() => ({
  left: sealPos.value.xPct + '%',
  top: sealPos.value.yPct + '%',
  width: sealPos.value.diameterPct + '%',
}))

onMounted(async () => {
  window.addEventListener('keydown', onKeydown)
  await Promise.all([loadTemplates(), loadSeals()])
})

onUnmounted(() => {
  window.removeEventListener('keydown', onKeydown)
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
    // 重新载入 = 回到已保存的状态，撤销栈清空
    undoStack.value = []
    selectedIndex.value = -1
    await loadPreview()
    await loadSealPos()
    await loadSchemes()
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
    markUndo()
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
      // 把存下来的百分比反推成 mm，规格下拉才不会显示成空
      const mm = Math.round(Number(sealPos.value.diameterPct) / 100 * A4_WIDTH_MM)
      sealSizeMmCustom.value = mm
      const matched = SEAL_SIZES.find((o) => o.mm === mm)
      sealSizeMm.value = matched ? matched.mm : 0
      clampSealPos()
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
  if (!row.fieldKey) {
    row.literalText = tpl
    row.leftText = ''
    row.rightText = ''
    return row
  }
  // 占位符的大小写可能与当前字段键不一致（历史数据存过 ${bookingNo}，字段键已统一小写），
  // 按不区分大小写匹配，否则会被当成"后置文字"再拼一遍，存成 ${a}${A}
  const escaped = row.fieldKey.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
  const pattern = new RegExp('\\$\\{\\s*' + escaped + '\\s*\\}', 'i')
  const hit = pattern.exec(tpl)
  if (!hit) {
    // 老数据或手误：整体当作后置文字，仍保证占位符存在
    row.leftText = ''
    row.rightText = tpl
    return row
  }
  row.leftText = tpl.slice(0, hit.index)
  // 同一字段的占位符只留一个，多出来的直接丢掉
  row.rightText = tpl.slice(hit.index + hit[0].length).replace(new RegExp(pattern.source, 'gi'), '')
  return row
}

/** 左文字 / 右文字 → 内容模板 */
function joinContent(row) {
  if (!row.fieldKey) {
    return row.literalText || ''
  }
  return (row.leftText || '') + tokenOf(row) + (row.rightText || '')
}

// ---------- 字段字典 ----------

const dictDialog = ref(false)
const dictRows = ref([])
const dictSaving = ref(false)

async function openDict() {
  if (!current.value) return
  dictDialog.value = true
  dictRows.value = []
  try {
    const res = await listFieldDict(current.value.docType || 'BL')
    dictRows.value = (res.data || []).map((d) => ({
      id: d.id,
      fieldKey: d.fieldKey,
      label: d.label,
      aliasText: parseAlias(d.synonyms).join(', '),
    }))
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '读取字典失败')
  }
}

function parseAlias(json) {
  if (!json) return []
  try {
    const list = JSON.parse(json)
    return Array.isArray(list) ? list : []
  } catch {
    return String(json).split(/[,，;；]/).map((s) => s.trim()).filter(Boolean)
  }
}

function addDictRow() {
  dictRows.value.push({ id: null, fieldKey: '', label: '', aliasText: '' })
}

async function saveDict() {
  const docType = current.value?.docType || 'BL'
  const rows = dictRows.value.filter((r) => r.fieldKey && r.fieldKey.trim())
  if (rows.length === 0) {
    ElMessage.warning('至少填一个字段键')
    return
  }
  dictSaving.value = true
  try {
    for (const row of rows) {
      const aliases = row.aliasText
        .split(/[,，;；]/)
        .map((s) => s.trim())
        .filter(Boolean)
      await saveFieldDict({
        docType,
        fieldKey: row.fieldKey.trim(),
        label: row.label || row.fieldKey,
        synonyms: aliases,
      })
    }
    ElMessage.success('字典已保存，重新识别即可生效')
    dictDialog.value = false
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '保存失败')
  } finally {
    dictSaving.value = false
  }
}
// ---------- 预览（缩放/平移交给 PagePreview 组件） ----------

/** 当前预览页（第 1 页）上要画的锚点：有纸面坐标的才算 */
const anchorsOnPage = computed(() =>
  rows.value
    .map((r, i) => ({ ...r, index: i, no: i + 1, key: r.id || 'row-' + i }))
    .filter((r) => r.xPct != null && r.yPct != null && r.wPct != null && r.hPct != null)
    .filter((r) => (r.page == null ? 1 : r.page) === 1),
)

const selectedIndex = ref(-1)

// ---------- 撤销：以"保存"为基准 ----------
// 保存 = 落盘，之后栈清空，所以最多只能退回上一次保存时的样子；
// 不做重做，撤回去就回不来了（用户明确要求"不能撤回撤回"）。
const undoStack = ref([])
const UNDO_LIMIT = 50

function snapshotRows() {
  return JSON.parse(JSON.stringify(rows.value))
}

/** 改动发生之前调用一次，压入改动前的快照 */
function markUndo() {
  undoStack.value.push(snapshotRows())
  if (undoStack.value.length > UNDO_LIMIT) {
    undoStack.value.shift()
  }
}

const canUndo = computed(() => undoStack.value.length > 0)

function undo() {
  if (!undoStack.value.length) {
    ElMessage.info('没有可撤回的操作：已经退回到上次保存的状态')
    return
  }
  rows.value = undoStack.value.pop()
  if (selectedIndex.value >= rows.value.length) {
    selectedIndex.value = rows.value.length - 1
  }
}

/** 删除一条；后面的序号自动继承（序号按数组顺序生成） */
function deleteAt(index) {
  if (index < 0 || index >= rows.value.length) return
  markUndo()
  const [removed] = rows.value.splice(index, 1)
  selectedIndex.value = rows.value.length ? Math.min(index, rows.value.length - 1) : -1
  ElMessage.success(`已删除「${removed.fieldKey || removed.label || '未命名字段'}」`)
}

function deleteSelected() {
  if (selectedIndex.value < 0) {
    ElMessage.info('先点一个框或一行，再按 Delete')
    return
  }
  deleteAt(selectedIndex.value)
}

/** 焦点在输入框里时交给浏览器自己处理，别抢 Ctrl+Z 和退格 */
function isTypingTarget(target) {
  if (!target) return false
  const tag = target.tagName
  return tag === 'INPUT' || tag === 'TEXTAREA' || target.isContentEditable
}

function onKeydown(e) {
  const ctrl = e.ctrlKey || e.metaKey
  const key = (e.key || '').toLowerCase()
  if (ctrl && key === 's') {
    e.preventDefault()
    if (!saving.value) save()
    return
  }
  if (ctrl && key === 'z' && !e.shiftKey) {
    if (isTypingTarget(e.target)) return
    e.preventDefault()
    undo()
    return
  }
  if ((e.key === 'Delete' || e.key === 'Backspace') && !isTypingTarget(e.target)) {
    if (selectedIndex.value < 0) return
    e.preventDefault()
    deleteSelected()
  }
}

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

/** 边缘判定：像素阈值，且不超过框的 1/3，保证小框中间还留得住"移动" */
const EDGE_PX = 6

function edgeDir(rect, clientX, clientY) {
  const px = clientX - rect.left
  const py = clientY - rect.top
  const ex = Math.min(EDGE_PX, rect.width / 3)
  const ey = Math.min(EDGE_PX, rect.height / 3)
  let dir = ''
  if (py <= ey) dir += 'n'
  else if (py >= rect.height - ey) dir += 's'
  if (px <= ex) dir += 'w'
  else if (px >= rect.width - ex) dir += 'e'
  return dir
}

const CURSORS = {
  n: 'ns-resize', s: 'ns-resize', w: 'ew-resize', e: 'ew-resize',
  nw: 'nwse-resize', se: 'nwse-resize', ne: 'nesw-resize', sw: 'nesw-resize',
}

/** 悬停时按位置换光标，代替可见手柄 */
function onBoxHover(event) {
  const el = event.currentTarget
  const dir = edgeDir(el.getBoundingClientRect(), event.clientX, event.clientY)
  el.style.cursor = CURSORS[dir] || 'move'
}

/** 靠边=改大小（单边/角），中间=整体移动 */
function onBoxMouseDown(event, a) {
  if (a.bindType !== 'BOX' && !structureWarningShown) {
    structureWarningShown = true
    ElMessage.warning('这是结构锚点：拖动只移动预览框，生成位置仍由文档结构决定')
  }
  const dir = edgeDir(event.currentTarget.getBoundingClientRect(), event.clientX, event.clientY)
  if (dir) {
    startResize(event, a, dir)
  } else {
    startDrag(event, a)
  }
}

function startDrag(event, a) {
  selectRow(a.index)
  const row = rows.value[a.index]
  const preview = fieldsPreview.value
  // 用"指针在页面坐标系里的百分比"做基准：自动滚屏时画布在动，这个值也会变，
  // 框才会跟着画面一起长，而不是被屏幕落下
  const from = (preview && preview.toPercent(event)) || { xPct: 0, yPct: 0 }
  const ox = Number(row.xPct) || 0
  const oy = Number(row.yPct) || 0
  const w = Number(row.wPct) || 10
  const h = Number(row.hPct) || 2

  // 真动了才记快照：只点一下不该占一格撤销
  let marked = false
  const onMove = (e) => {
    const to = preview && preview.toPercent(e)
    if (!to) return
    if (!marked) {
      markUndo()
      marked = true
    }
    const d = { dxPct: to.xPct - from.xPct, dyPct: to.yPct - from.yPct }
    const dx = d.dxPct
    const dy = d.dyPct
    row.xPct = clampRange(round2(ox + dx), 0, Math.max(0, 100 - w))
    row.yPct = clampRange(round2(oy + dy), 0, Math.max(0, 100 - h))
  }
  const onUp = () => {
    window.removeEventListener('mousemove', onMove)
    window.removeEventListener('mouseup', onUp)
    preview?.stopEdgeScroll?.()
  }
  window.addEventListener('mousemove', onMove)
  window.addEventListener('mouseup', onUp)
  preview?.startEdgeScroll?.()
}

function startResize(event, a, dir = 'se') {
  selectRow(a.index)
  const row = rows.value[a.index]
  const preview = fieldsPreview.value
  const from = (preview && preview.toPercent(event)) || { xPct: 0, yPct: 0 }
  const ow = Number(row.wPct) || 10
  const oh = Number(row.hPct) || 2
  const ox = Number(row.xPct) || 0
  const oy = Number(row.yPct) || 0
  const MIN_W = 2
  const MIN_H = 1

  let marked = false
  const onMove = (e) => {
    const to = preview && preview.toPercent(e)
    if (!to) return
    if (!marked) {
      markUndo()
      marked = true
    }
    const d = { dxPct: to.xPct - from.xPct, dyPct: to.yPct - from.yPct }
    let x = ox
    let y = oy
    let w = ow
    let h = oh
    // 东边：只改宽；西边：改宽并把左边推出去
    if (dir.includes('e')) {
      w = clampRange(round2(ow + d.dxPct), MIN_W, 100 - ox)
    } else if (dir.includes('w')) {
      w = clampRange(round2(ow - d.dxPct), MIN_W, ox + ow)
      x = round2(ox + ow - w)
    }
    // 南边：只改高；北边：改高并把上边推出去
    if (dir.includes('s')) {
      h = clampRange(round2(oh + d.dyPct), MIN_H, 100 - oy)
    } else if (dir.includes('n')) {
      h = clampRange(round2(oh - d.dyPct), MIN_H, oy + oh)
      y = round2(oy + oh - h)
    }
    row.xPct = x
    row.yPct = y
    row.wPct = w
    row.hPct = h
  }
  const onUp = () => {
    window.removeEventListener('mousemove', onMove)
    window.removeEventListener('mouseup', onUp)
    preview?.stopEdgeScroll?.()
  }
  window.addEventListener('mousemove', onMove)
  window.addEventListener('mouseup', onUp)
  preview?.startEdgeScroll?.()
}

function clampRange(v, min, max) {
  return Math.min(max, Math.max(min, v))
}

function round2(v) {
  return Math.round(v * 100) / 100
}

/** 自由版式才需要坐标框：新增一条空框，拖到位置上再指定字段 */
function addBoxRow() {
  markUndo()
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

function resetView() {
  fieldsPreview.value?.reset()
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
    // 保存即基准：撤不回到这次保存之前
    undoStack.value = []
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

/** 组件已经把点击位置换算成百分比了，这里只负责居中并夹在纸内 */
function placeSeal(point) {
  if (!point) return
  const half = sealPos.value.diameterPct / 2
  sealPos.value.xPct = point.xPct - half
  sealPos.value.yPct = point.yPct - half
  clampSealPos()
}

function startMove(event) {
  const preview = sealPreview.value
  if (!preview) return
  const sx = event.clientX
  const sy = event.clientY
  const ox = sealPos.value.xPct
  const oy = sealPos.value.yPct
  const onMove = (e) => {
    const d = preview.deltaPercent(e.clientX - sx, e.clientY - sy)
    sealPos.value.xPct = ox + d.dxPct
    sealPos.value.yPct = oy + d.dyPct
    clampSealPos()
  }
  const onUp = () => {
    window.removeEventListener('mousemove', onMove)
    window.removeEventListener('mouseup', onUp)
    preview?.stopEdgeScroll?.()
  }
  window.addEventListener('mousemove', onMove)
  window.addEventListener('mouseup', onUp)
}

function clamp(v, ...rest) {
  return Math.max(0, Math.min(100, Math.round(v)))
}

// ---------- 印章方案（一个模板多套印章组合） ----------
const schemes = ref([])
const schemeId = ref(null)
const schemeName = ref('')
const schemeItems = ref([])

async function loadSchemes() {
  if (!current.value) return
  const res = await listSealSchemes(current.value.id)
  schemes.value = res.data || []
  if (schemes.value.length === 0) {
    schemeId.value = null
    schemeName.value = ''
    schemeItems.value = []
    return
  }
  const keep = schemes.value.find((s) => s.id === schemeId.value) || schemes.value[0]
  schemeId.value = keep.id
  schemeName.value = keep.name
  schemeItems.value = (keep.items || []).map((i) => ({ ...i }))
}

function newScheme() {
  schemeId.value = null
  schemeName.value = ''
  schemeItems.value = []
  ElMessage.info('填方案名、选印章和位置，再点「加入本方案」')
}

function onSchemeChange() {
  loadSchemes()
}

function sealName(id) {
  return seals.value.find((s) => s.id === id)?.name || ('印章 ' + id)
}

function addSealToScheme() {
  if (!sealId.value) {
    ElMessage.warning('先选印章')
    return
  }
  schemeItems.value.push({
    sealId: sealId.value,
    page: 1,
    xPct: sealPos.value.xPct,
    yPct: sealPos.value.yPct,
    diameterPct: sealPos.value.diameterPct,
    diameterMm: sealSizeMmCustom.value,
    opacity: 0.9,
  })
}

async function removeScheme() {
  if (!schemeId.value) return
  try {
    await deleteSealScheme(schemeId.value)
    ElMessage.success('方案已删除')
    schemeId.value = null
    await loadSchemes()
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '删除失败')
  }
}

async function saveSeal() {
  if (!current.value) return
  if (!schemeName.value.trim()) {
    ElMessage.warning('先填方案名')
    return
  }
  if (schemeItems.value.length === 0) {
    ElMessage.warning('这套方案还没有印章')
    return
  }
  savingSeal.value = true
  try {
    const res = await saveSealScheme({
      templateId: current.value.id,
      id: schemeId.value,
      name: schemeName.value.trim(),
      items: schemeItems.value.map((i) => ({
        sealId: i.sealId,
        page: i.page || 1,
        xPct: i.xPct,
        yPct: i.yPct,
        diameterPct: i.diameterPct,
        diameterMm: i.diameterMm,
        opacity: i.opacity ?? 0.9,
      })),
    })
    schemeId.value = res.data.id
    ElMessage.success('方案已保存')
    await loadSchemes()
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
  /* 撑满 el-main（el-main 自带 overflow:auto），页面本身不再滚动 */
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  overflow: hidden;
}
/* 三栏都跟着可视高度走：左模板列表、中预览、右表格各自内部滚动 */
.doc-settings > .el-row {
  flex: 1;
  min-height: 0;
}
.doc-settings > .el-row > .el-col {
  height: 100%;
}
.doc-settings > .el-row > .el-col > .el-card {
  height: 100%;
  display: flex;
  flex-direction: column;
}
.doc-settings > .el-row > .el-col > .el-card > :deep(.el-card__body) {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}
.doc-settings :deep(.el-tabs) {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}
.doc-settings :deep(.el-tabs__content) {
  flex: 1;
  min-height: 0;
}
.doc-settings :deep(.el-tab-pane) {
  height: 100%;
  /* el-row 的 gutter 会留 -8px 外边距，用 auto 会多出一条横向滚动条 */
  overflow: hidden;
}
.pane-fields {
  overflow: hidden;
}
.pane-fields > .el-row {
  height: 100%;
}
.pane-fields > .el-row > .el-col {
  height: 100%;
  display: flex;
  flex-direction: column;
  min-height: 0;
}
.preview-side {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}
/* 预览组件自己带 max-height:72vh，这里改成吃满剩余空间 */
.preview-side :deep(.pp-box) {
  flex: 1;
  min-height: 0;
  max-height: none;
}
.preview-side .hint {
  flex: none;
  margin: 6px 0 0;
}
.fields-side {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}
.fields-side .toolbar {
  flex: none;
}
/* 表格在框里滚，表头固定，不再把整页撑长 */
.table-wrap {
  flex: 1;
  min-height: 0;
  overflow: hidden;
}
.head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.tpl-items {
  flex: 1;
  min-height: 0;
  max-height: none;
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
/* 命中区由 JS 按像素算，这里不再需要 DOM 层 */
.z-nw {
  left: 0;
  top: 0;
  cursor: nwse-resize;
}
.z-ne {
  right: 0;
  top: 0;
  cursor: nesw-resize;
}
.z-sw {
  left: 0;
  bottom: 0;
  cursor: nesw-resize;
}
.z-se {
  right: 0;
  bottom: 0;
  cursor: nwse-resize;
}
/* 悬停时给个淡淡的提示，平时不抢眼 */
.anchor-box:hover {
  border-color: #409eff;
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
.dict-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 8px;
}
.toolbar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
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
  grid-template-columns: repeat(4, 1fr);
  gap: 4px;
}
.box-inputs :deep(.el-input-number) {
  width: 100%;
}
/* 四列挤在一起，去掉默认内边距，5 位小数才不会被截成 55.6 */
.box-inputs :deep(.el-input__wrapper) {
  padding: 0 4px;
}
.box-inputs :deep(.el-input__inner) {
  text-align: center;
}
/* 样式弹层：标签定宽、控件占满剩余，行距一致 */
.style-panel {
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.style-panel .sp-row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 6px 0;
}
.style-panel .sp-row > span {
  flex: 0 0 40px;
  font-size: 13px;
  color: #606266;
  white-space: nowrap;
}
.style-panel .sp-row > :deep(.el-input-number),
.style-panel .sp-row > :deep(.el-select) {
  flex: 1;
  min-width: 0;
  width: auto;
}
.style-panel :deep(.el-input-number .el-input__inner) {
  text-align: center;
}
.style-panel :deep(.el-checkbox) {
  margin-right: 0;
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
.seal-xy {
  display: flex;
  align-items: center;
  gap: 6px;
}
.seal-xy :deep(.el-input-number) {
  width: 96px;
}
.seal-on-page {
  position: absolute;
  cursor: move;
  opacity: 0.9;
}
</style>









