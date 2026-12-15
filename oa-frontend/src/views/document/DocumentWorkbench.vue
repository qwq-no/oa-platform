<template>
  <div class="doc-workbench">
  <!-- 单卡片单列：录入 → 印章与签名 → 生成 → 结果（B38 把右栏签章合并进来） -->
  <el-card shadow="never" class="wb-card">
    <template #header>
      <div class="card-header">
        <span>文档智能填单</span>
        <el-tag type="info" size="small">填单 → 生成正式件（一步）</el-tag>
      </div>
    </template>

    <!-- 录入方式三选一：上传单证 / 手工填写 / 粘贴文本 -->
    <el-radio-group v-model="mode" class="mode-group" @change="onModeChange">
      <el-radio-button value="upload">上传单证</el-radio-button>
      <el-radio-button value="manual">手工填写</el-radio-button>
      <el-radio-button value="paste">粘贴文本</el-radio-button>
    </el-radio-group>

    <el-row :gutter="16" class="mode-row">
      <el-col v-if="mode === 'upload'" :span="12" :xs="24" :sm="12">
        <div class="step-title">1. 上传待填单证（.docx）</div>
        <el-upload
          drag
          :auto-upload="false"
          :show-file-list="false"
          accept=".docx"
          :on-change="onDocChange"
        >
          <div class="upload-hint">
            <div v-if="docFile">{{ docFile.name }}</div>
            <div v-else>拖入或点击选择 docx</div>
          </div>
        </el-upload>
      </el-col>
      <el-col :span="mode === 'upload' ? 12 : 24" :xs="24" :sm="mode === 'upload' ? 12 : 24">
        <div class="step-title">{{ mode === 'upload' ? '2. 选择模板' : '选择模板' }}</div>
        <el-select
          v-model="templateId"
          placeholder="请选择模板"
          style="width: 100%"
          @change="onTemplateChange"
        >
          <el-option
            v-for="t in templates"
            :key="t.id"
            :label="`${t.name}（${t.code} · ${templateCategoryText(t.docType)}）`"
            :value="t.id"
          />
        </el-select>
        <!-- 建模板只在「文档设置」里做：模板和印章方案是一套，这里不再重复入口 -->
        <div class="hint" style="margin-top: 8px">模板在「文档设置」里建，字段用 ${字段键} 占位</div>
      </el-col>
    </el-row>

    <!-- 模式一：上传单证（识别得到 values） -->
    <template v-if="mode === 'upload'">
      <div class="actions">
        <el-button type="primary" :loading="extracting" :disabled="!canExtract" @click="doExtract">
          开始识别
        </el-button>
        <span v-if="textHash" class="hint">文本指纹 {{ textHash.slice(0, 12) }}…</span>
        <span v-if="!result" class="hint">先识别，再点下方「生成」</span>
      </div>

      <template v-if="result">
        <el-divider content-position="left">
          3. 校对（共 {{ result.items.length }} 个字段，未识别 {{ result.unrecognized.length }} 个）
        </el-divider>

        <el-table
          :data="result.items"
          border
          size="small"
          :max-height="isNarrow ? undefined : 340"
          empty-text="暂无字段"
        >
          <el-table-column prop="label" label="字段" :width="isNarrow ? 104 : 140" />
          <el-table-column label="值" :min-width="isNarrow ? undefined : 220">
            <template #default="{ row }">
              <div class="val-cell">
                <el-input
                  v-model="row.quote"
                  size="small"
                  placeholder="未识别，可手工补录"
                  @change="onValueChange(row)"
                />
                <!-- 窄屏隐藏「状态」列后，用小圆点保留已识别/未识别信息 -->
                <span
                  v-if="isNarrow"
                  class="st-dot"
                  :class="row.status === 'MATCHED' ? 'is-ok' : 'is-warn'"
                  :title="row.status === 'MATCHED' ? '已识别' : '未识别'"
                />
              </div>
            </template>
          </el-table-column>
          <el-table-column v-if="!isNarrow" label="原文位置" width="160">
            <template #default="{ row }">
              <span v-if="row.t === -1">段落 {{ row.r + 1 }}</span>
              <span v-else-if="row.t !== null && row.t !== undefined">
                表{{ row.t }} 行{{ row.r }} 列{{ row.c }}
              </span>
              <span v-else class="muted">—</span>
            </template>
          </el-table-column>
          <el-table-column v-if="!isNarrow" label="状态" width="120">
            <template #default="{ row }">
              <el-tag :type="row.status === 'MATCHED' ? 'success' : 'warning'" size="small">
                {{ row.status === 'MATCHED' ? '已识别' : '未识别' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column v-if="!isNarrow" label="置信度" width="90">
            <template #default="{ row }">
              {{ row.confidence == null ? '—' : row.confidence.toFixed(2) }}
            </template>
          </el-table-column>
        </el-table>
      </template>
    </template>

    <!-- 模式二：手工填写（不传单证，直接按模板字段填） -->
    <template v-else-if="mode === 'manual'">
      <el-alert
        v-if="templateId && !manualLoading && !manualRows.length"
        class="field-alert"
        type="info"
        :closable="false"
        show-icon
        title="该模板还没标注字段，请先去 文档设置"
      />
      <el-table
        v-else
        class="manual-table"
        :data="manualRows"
        border
        size="small"
        :max-height="isNarrow ? undefined : 380"
        empty-text="先选一个模板"
      >
        <el-table-column prop="label" label="字段" :width="isNarrow ? 120 : 180" />
        <el-table-column label="值" :min-width="isNarrow ? undefined : 240">
          <template #default="{ row }">
            <el-input v-model="row.value" size="small" placeholder="填写内容" />
          </template>
        </el-table-column>
        <el-table-column v-if="!isNarrow" label="来源" width="90" align="center">
          <template #default>
            <el-tag type="info" size="small">手工</el-tag>
          </template>
        </el-table-column>
      </el-table>

      <div class="actions">
        <span class="hint">已填 {{ filledCount }} / 共 {{ manualRows.length }}</span>
      </div>
    </template>

    <!-- 模式三：粘贴文本（规则 + AI 识别成值，可再手改） -->
    <template v-else>
      <el-input
        v-model="pasteText"
        class="paste-box"
        type="textarea"
        :rows="6"
        placeholder="把公文 / 单证正文粘进来，点「识别」按模板字段自动填表"
      />
      <div class="actions">
        <el-button type="primary" :loading="parsing" :disabled="!templateId" @click="doParse">
          识别
        </el-button>
        <span class="hint">识别只读：不写库，结果先在表里给你改</span>
      </div>

      <template v-if="parseItems.length">
        <el-table
          class="paste-table"
          :data="parseItems"
          border
          size="small"
          :max-height="isNarrow ? undefined : 380"
        >
          <el-table-column prop="label" label="字段" :width="isNarrow ? 120 : 180" />
          <el-table-column label="值" :min-width="isNarrow ? undefined : 240">
            <template #default="{ row }">
              <div class="val-cell">
                <el-input
                  v-model="row.value"
                  size="small"
                  placeholder="未识别，可手填"
                  @change="markManual(row)"
                />
                <span
                  v-if="isNarrow"
                  class="st-dot"
                  :class="sourceDot(row)"
                  :title="sourceLabel(row)"
                />
              </div>
            </template>
          </el-table-column>
          <el-table-column v-if="!isNarrow" label="来源" width="100" align="center">
            <template #default="{ row }">
              <el-tag :type="sourceType(row)" size="small">{{ sourceLabel(row) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column v-if="!isNarrow" label="置信度" width="90">
            <template #default="{ row }">
              {{ row.confidence == null ? '—' : row.confidence }}
            </template>
          </el-table-column>
        </el-table>

        <div class="unmatched">
          <span class="unmatched-count hint">未识别 {{ parseUnmatched.length }} 项</span>
          <el-button
            v-if="parseUnmatched.length"
            link
            type="primary"
            size="small"
            @click="parseExpanded = !parseExpanded"
          >{{ parseExpanded ? '收起' : '展开' }}</el-button>
          <span v-if="parseExpanded" class="hint">{{ parseUnmatched.join('、') }}</span>
        </div>

        <div class="actions">
          <span class="hint">已填 {{ filledCount }} / 共 {{ parseItems.length }}</span>
        </div>
      </template>
    </template>

    <!-- 印章与签名：章和位置都在「文档设置 → 印章位置」配好，这里只选方案 -->
    <el-divider content-position="left">印章与签名（可选）</el-divider>
    <div class="opt-row seal-row">
      <span class="opt-label">印章方案</span>
      <el-select
        v-model="schemeId"
        class="scheme-select"
        :disabled="!templateId"
        :placeholder="templateId ? '选择印章方案' : '先选模板'"
        :style="{ width: isNarrow ? '100%' : '320px' }"
      >
        <el-option label="不盖章" value="none" />
        <el-option
          v-for="s in schemes"
          :key="s.id"
          :label="`${s.name}（${(s.items || []).length} 个章）`"
          :value="s.id"
        />
      </el-select>
      <span v-if="schemes.length > 1" class="hint seal-hint">
        这个模板有 {{ schemes.length }} 套方案，可多选一套方案（不选就不盖章）
      </span>
    </div>
    <div class="opt-row">
      <span class="opt-label">数字签名</span>
      <el-switch v-model="sign" class="sign-switch" />
      <span class="hint">签名证书已由系统自签，本地可直接使用</span>
    </div>

    <div class="actions">
      <el-button
        type="primary"
        class="btn-generate"
        :loading="generating"
        :disabled="!canSubmit || generating"
        @click="doGenerate"
      >生成</el-button>
      <span class="hint">一次生成：渲染 → PDF → {{ schemeId && schemeId !== 'none' ? '盖章 → ' : '' }}签名 → 验签</span>
    </div>

    <!-- 结果：五步状态（skipped 灰、失败红、没走到的不显示进度） -->
    <div v-if="stepRows.length" class="steps">
      <div
        v-for="s in stepRows"
        :key="s.name"
        class="step"
        :class="s.cls"
        :data-step="s.name"
      >
        <span class="step-dot" />
        <span class="step-name">{{ s.label }}</span>
        <span class="step-state">{{ s.state }}</span>
        <span v-if="s.msg" class="step-msg">{{ s.msg }}</span>
      </div>
    </div>

    <div v-if="generated" class="result">
      <el-button type="success" plain @click="doDownload">下载</el-button>
      <span class="hint">{{ generated.fileName }}（{{ generated.sizeBytes ?? '—' }} 字节）</span>
    </div>
    <div v-else-if="genError" class="gen-error">{{ genError }}</div>

    <el-alert
      v-if="verifyInfo"
      class="verify-alert"
      :type="verifyInfo.valid ? 'success' : 'error'"
      :title="verifyInfo.message || (verifyInfo.valid ? '验签通过' : '验签未通过')"
      :description="`签名者 ${verifyInfo.signer || '-'}｜证书 ${(verifyInfo.certFingerprint || '').slice(0, 16)}…`"
      :closable="false"
      show-icon
    />
  </el-card>
  </div>
</template>

<script setup>
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { templateCategoryText } from '@/utils/archiveStatus'
import {
  extract,
  fetchFileBlob,
  generate,
  getLayoutFields,
  listSealSchemes,
  listTemplates,
  parseText,
  saveBlob,
  updateItem,
  uploadDoc,
} from '@/api/document'

/** 录入方式：upload=上传单证（原链路）/ manual=按模板字段手填 / paste=粘贴文本识别 */
const mode = ref('upload')

const templates = ref([])
const templateId = ref(null)
const docFile = ref(null)
const extracting = ref(false)
const result = ref(null)
const textHash = ref('')

// 手工填写
const manualRows = ref([])
const manualLoading = ref(false)

// 粘贴文本
const pasteText = ref('')
const parsing = ref(false)
const parseItems = ref([])
const parseUnmatched = ref([])
const parseExpanded = ref(false)

// 印章与签名：schemeId='' 未选（模板未选）/ 'none' 不盖章 / 数字 = 方案 id
const schemes = ref([])
const schemeId = ref('')
const sign = ref(true)

// 一步生成的结果
const generating = ref(false)
const generated = ref(null)
const steps = ref([])
const verifyInfo = ref(null)
const genError = ref('')

/** 五步固定顺序与中文名（后端 steps[].name 是 RENDER/PDF/STAMP/SIGN/VERIFY） */
const STEP_META = [
  { name: 'RENDER', label: '渲染' },
  { name: 'PDF', label: 'PDF' },
  { name: 'STAMP', label: '盖章' },
  { name: 'SIGN', label: '签名' },
  { name: 'VERIFY', label: '验签' },
]

const canExtract = computed(() => !!docFile.value && !!templateId.value)

/** 当前模式下正在编辑的行（手工/粘贴共用一套取值/计数逻辑） */
const editingRows = computed(() => (mode.value === 'manual' ? manualRows.value : parseItems.value))

const filledCount = computed(
  () => editingRows.value.filter((r) => String(r.value ?? '').trim() !== '').length,
)

/** 上传模式要先识别出 values；手工/粘贴有字段行即可 */
const canSubmit = computed(() => {
  if (!templateId.value) return false
  if (mode.value === 'upload') return !!result.value
  return editingRows.value.length > 0
})

const stepRows = computed(() => {
  const got = steps.value || []
  if (!got.length) return []
  return STEP_META.map((m) => {
    const s = got.find((x) => x && x.name === m.name)
    if (!s) return { name: m.name, label: m.label, state: '未执行', cls: 'is-pending' }
    if (!s.ok) return { name: m.name, label: m.label, state: '失败', msg: s.msg, cls: 'is-failed' }
    if (s.skipped) return { name: m.name, label: m.label, state: '已跳过', cls: 'is-skipped' }
    return { name: m.name, label: m.label, state: '完成', cls: 'is-ok' }
  })
})

/** 窄屏（<768，与全局 mobile.css 断点一致）：堆叠栅格、表格只留字段+值、生成区纵向 */
const narrowMq = window.matchMedia('(max-width: 767px)')
const isNarrow = ref(narrowMq.matches)

function onNarrowChange(e) {
  isNarrow.value = e.matches
}

onMounted(async () => {
  narrowMq.addEventListener('change', onNarrowChange)
  await loadTemplates()
})

onUnmounted(() => {
  narrowMq.removeEventListener('change', onNarrowChange)
})

async function loadTemplates() {
  // 不按 docType 过滤：托书/提单是 BL，合同是 CONTRACT，单据该用哪个模板由人挑
  const res = await listTemplates()
  templates.value = res.data || []
}

function onDocChange(file) {
  docFile.value = file.raw
}

function resetOutput() {
  generated.value = null
  steps.value = []
  verifyInfo.value = null
  genError.value = ''
}

/** 切模式：清掉上一次的表格与产物，避免把上传模式的 taskId 带到按值生成上 */
function onModeChange() {
  result.value = null
  resetOutput()
  parseItems.value = []
  parseUnmatched.value = []
  parseExpanded.value = false
  manualRows.value = []
  if (mode.value === 'manual' && templateId.value) loadManualFields()
  ElMessage.info('已切换，请重新识别/填写')
}

function onTemplateChange() {
  result.value = null
  resetOutput()
  manualRows.value = []
  schemeId.value = ''
  loadSchemes()
  if (mode.value === 'manual') loadManualFields()
}

/** 手工填写：表格行 = 模板里已标注且有 fieldKey 的字段 */
async function loadManualFields() {
  if (!templateId.value) {
    manualRows.value = []
    return
  }
  manualLoading.value = true
  try {
    const res = await getLayoutFields(templateId.value)
    const list = (res.data || []).filter((f) => f.fieldKey && String(f.fieldKey).trim())
    manualRows.value = list.map((f) => ({
      fieldKey: f.fieldKey,
      label: f.label || f.fieldKey,
      value: '',
      source: 'MANUAL',
    }))
  } catch (e) {
    manualRows.value = []
    ElMessage.error(e?.response?.data?.msg || '读取模板字段失败')
  } finally {
    manualLoading.value = false
  }
}

function markManual(row) {
  // 粘贴模式：人改过的值就不能再算 AI/规则的结论
  row.source = 'MANUAL'
  row.inferred = false
}

function sourceLabel(row) {
  if (row.source === 'MANUAL') return '手工'
  if (row.inferred) return 'AI 推断'
  return row.source === 'AI' ? 'AI' : '规则'
}

function sourceType(row) {
  if (row.source === 'MANUAL') return 'info'
  if (row.inferred) return 'warning'
  return row.source === 'AI' ? 'primary' : 'success'
}

/** 窄屏隐藏「来源」列后，用圆点颜色表达同一信息（规则绿/AI 蓝/AI 推断橙/手工灰） */
function sourceDot(row) {
  if (row.source === 'MANUAL') return 'is-masked'
  if (row.inferred) return 'is-warn'
  return row.source === 'AI' ? 'is-info' : 'is-ok'
}

/** 拼 fieldKey → 值：空值不发，避免把模板里已有的内容覆盖成空 */
function collectValues() {
  const rows = mode.value === 'upload'
    ? (result.value?.items || []).map((r) => ({ fieldKey: r.fieldKey, value: r.quote }))
    : editingRows.value
  const values = {}
  for (const r of rows) {
    const v = String(r.value ?? '').trim()
    if (r.fieldKey && v !== '') values[r.fieldKey] = v
  }
  return values
}

async function doExtract() {
  extracting.value = true
  resetOutput()
  try {
    const up = await uploadDoc(docFile.value)
    const res = await extract(up.data.id, templateId.value)
    result.value = res.data
    textHash.value = res.data.textHash || ''
    ElMessage.success(`识别完成：${res.data.items.length - res.data.unrecognized.length} 命中`)
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '识别失败')
  } finally {
    extracting.value = false
  }
}

async function onValueChange(row) {
  try {
    const res = await updateItem(result.value.taskId, row.fieldKey, row.quote)
    result.value = res.data
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '保存失败')
  }
}

/** 粘贴文本识别：失败只提示，绝不清空用户已经填/改过的表 */
async function doParse() {
  if (!templateId.value) {
    ElMessage.warning('先选一个模板')
    return
  }
  if (!pasteText.value.trim()) {
    ElMessage.warning('先粘贴一段文本')
    return
  }
  parsing.value = true
  try {
    const res = await parseText(templateId.value, pasteText.value)
    const data = res.data || {}
    parseItems.value = (data.items || []).map((it) => ({
      fieldKey: it.fieldKey,
      label: it.label || it.fieldKey,
      value: it.value ?? '',
      source: it.source || 'RULE',
      inferred: it.inferred === true,
      confidence: it.confidence,
      evidence: it.evidence,
    }))
    parseUnmatched.value = data.unmatched || []
    parseExpanded.value = false
    ElMessage.success(`识别到 ${parseItems.value.length} 项，未识别 ${parseUnmatched.value.length} 项`)
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '识别失败')
  } finally {
    parsing.value = false
  }
}

/**
 * 方案跟着模板走：换模板就重新拉一遍。
 * 只有一套时直接选中（用户没得挑）；多套或没有时停在「不盖章」，绝不替用户偷偷盖章。
 */
async function loadSchemes() {
  if (!templateId.value) {
    schemes.value = []
    schemeId.value = ''
    return
  }
  try {
    const res = await listSealSchemes(templateId.value)
    schemes.value = res.data || []
  } catch {
    schemes.value = []
  }
  schemeId.value = schemes.value.length === 1 ? schemes.value[0].id : 'none'
}

/** 选中方案 → 请求里的 schemeId；「不盖章」与"没选"都发 null */
function payloadSchemeId() {
  return typeof schemeId.value === 'number' ? schemeId.value : null
}

/** 一步生成：渲染 → PDF →（盖章）→ 签名 → 验签，只调 /document/generate */
async function doGenerate() {
  if (generating.value) return
  if (!templateId.value) {
    ElMessage.warning('先选一个模板')
    return
  }
  if (mode.value === 'upload' && !result.value) {
    ElMessage.warning('先点「开始识别」拿到字段值')
    return
  }
  const values = collectValues()
  if (!Object.keys(values).length) {
    ElMessage.warning('先填至少一个字段')
    return
  }
  const miss = mode.value === 'upload' ? (result.value?.unrecognized?.length || 0) : 0
  if (miss > 0) {
    try {
      await ElMessageBox.confirm(
        `还有 ${miss} 个字段未识别，生成后这些位置会留空（不留占位符）。要不要先回校对台补齐？`,
        '确认生成',
        { confirmButtonText: '直接生成', cancelButtonText: '回校对', type: 'warning' },
      )
    } catch {
      return
    }
  }

  generating.value = true
  resetOutput()
  try {
    const res = await generate({
      templateId: templateId.value,
      values,
      schemeId: payloadSchemeId(),
      sign: sign.value,
      format: 'pdf',
    })
    const data = res.data || {}
    generated.value = { ...data, fileId: data.fileId }
    steps.value = data.steps || []
    verifyInfo.value = data.verify || null
    ElMessage.success('生成完成')
  } catch (e) {
    const body = e?.response?.data
    // 失败的 400 里也带 steps：最后一条就是停下的那步
    steps.value = body?.data?.steps || []
    genError.value = body?.msg || '生成失败'
    ElMessage.error(genError.value)
  } finally {
    generating.value = false
  }
}

async function doDownload() {
  try {
    const blob = await fetchFileBlob(generated.value.fileId)
    saveBlob(blob, generated.value.fileName)
  } catch (e) {
    ElMessage.error('下载失败')
  }
}
</script>

<style scoped>
/* 单卡片：高度由内容决定，整页可滚（不再左右对齐，也不写死像素高度） */
.doc-workbench {
  padding: 4px;
  overflow: auto;
}
.wb-card {
  margin-bottom: 12px;
}
.card-header {
  display: flex;
  align-items: center;
  gap: 8px;
}
.mode-group {
  margin-bottom: 12px;
}
.mode-row {
  margin-top: 4px;
}
.step-title {
  font-weight: 600;
  margin-bottom: 8px;
}
.upload-hint {
  padding: 24px 12px;
  color: #606266;
}
.actions {
  display: flex;
  align-items: center;
  gap: 12px;
  margin: 16px 0;
}
.hint {
  color: #909399;
  font-size: 12px;
}
.muted {
  color: #c0c4cc;
}
/* 值输入框 +（窄屏）状态圆点：隐藏列不丢信息 */
.val-cell {
  display: flex;
  align-items: center;
  gap: 6px;
}
.st-dot {
  flex: none;
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #c0c4cc;
}
.st-dot.is-ok {
  background: #67c23a;
}
.st-dot.is-info {
  background: #409eff;
}
.st-dot.is-warn {
  background: #e6a23c;
}
.st-dot.is-masked {
  background: #909399;
}
.field-alert {
  margin-top: 12px;
}
.paste-box {
  margin-top: 4px;
}
.unmatched {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 8px;
}
.opt-row {
  display: flex;
  align-items: center;
  gap: 12px;
  margin: 10px 0;
}
.opt-label {
  width: 72px;
  color: #606266;
  font-size: 13px;
}
.seal-hint {
  margin: 0;
}
.btn-generate {
  min-width: 112px;
}
.steps {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px 18px;
  margin: 12px 0 4px;
}
.step {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
}
.step-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #c0c4cc;
}
.step.is-ok .step-dot {
  background: #67c23a;
}
.step.is-skipped .step-dot {
  background: #c0c4cc;
}
.step.is-failed .step-dot {
  background: #f56c6c;
}
.step.is-ok .step-state {
  color: #67c23a;
}
.step.is-skipped {
  color: #909399;
}
.step.is-failed {
  color: #f56c6c;
}
.step.is-pending {
  color: #c0c4cc;
}
.step-msg {
  color: #f56c6c;
}
.result {
  display: flex;
  align-items: center;
  gap: 12px;
  margin: 8px 0;
}
.gen-error {
  color: #f56c6c;
  font-size: 13px;
  margin: 8px 0;
}
.verify-alert {
  margin-top: 8px;
}
/* 窄屏（<768）：单列堆叠、表格只留字段+值、生成区纵向、五步两列网格 */
@media (max-width: 767px) {
  .card-header {
    flex-wrap: wrap;
  }
  .mode-group {
    display: flex;
    width: 100%;
  }
  .mode-group :deep(.el-radio-button) {
    flex: 1;
  }
  .mode-group :deep(.el-radio-button__inner) {
    width: 100%;
    padding: 10px 0;
    font-size: 13px;
    white-space: nowrap;
  }
  .upload-hint {
    padding: 16px 8px;
  }
  .opt-row {
    flex-direction: column;
    align-items: stretch;
    gap: 8px;
  }
  .opt-label {
    width: auto;
  }
  .seal-hint {
    display: block;
  }
  .btn-generate {
    width: 100%;
    min-height: 44px;
  }
  .actions {
    flex-wrap: wrap;
  }
  .steps {
    display: grid;
    grid-template-columns: repeat(2, 1fr);
    gap: 8px 10px;
    align-items: start;
  }
  .step {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
  }
  .step-state {
    white-space: nowrap;
  }
  .step-msg {
    flex-basis: 100%;
    white-space: normal;
  }
  .result {
    flex-wrap: wrap;
  }
}
</style>
