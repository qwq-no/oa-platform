<template>
  <div class="doc-workbench">
  <!-- 左右两栏：左=识别与校对，右=签章；各自内部滚动，整页不滚 -->
  <el-row :gutter="12" class="wb-row">
    <el-col :span="13">
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span>文档智能填单</span>
          <el-tag type="info" size="small">规则抽取 · 无模型</el-tag>
        </div>
      </template>

      <!-- 录入方式三选一：上传单证 / 手工填写 / 粘贴文本 -->
      <el-radio-group v-model="mode" class="mode-group" @change="onModeChange">
        <el-radio-button value="upload">上传单证</el-radio-button>
        <el-radio-button value="manual">手工填写</el-radio-button>
        <el-radio-button value="paste">粘贴文本</el-radio-button>
      </el-radio-group>

      <el-row :gutter="16" class="mode-row">
        <el-col v-if="mode === 'upload'" :span="12">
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
        <el-col :span="mode === 'upload' ? 12 : 24">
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
              :label="`${t.name}（${t.code} · ${t.docType || 'CONTRACT'}）`"
              :value="t.id"
            />
          </el-select>
          <!-- 建模板只在「文档设置」里做：模板和印章方案是一套，这里不再重复入口 -->
          <div class="hint" style="margin-top: 8px">模板在「文档设置」里建，字段用 ${字段键} 占位</div>
        </el-col>
      </el-row>

      <!-- 模式一：上传单证（原链路，不动） -->
      <template v-if="mode === 'upload'">
        <div class="actions">
          <el-button type="primary" :loading="extracting" :disabled="!canExtract" @click="doExtract">
            开始识别
          </el-button>
          <span v-if="textHash" class="hint">文本指纹 {{ textHash.slice(0, 12) }}…</span>
        </div>

        <template v-if="result">
          <el-divider content-position="left">
            3. 校对（共 {{ result.items.length }} 个字段，未识别 {{ result.unrecognized.length }} 个）
          </el-divider>

          <el-table :data="result.items" border size="small" max-height="340" empty-text="暂无字段">
            <el-table-column prop="label" label="字段" width="140" />
            <el-table-column label="值" min-width="220">
              <template #default="{ row }">
                <el-input
                  v-model="row.quote"
                  size="small"
                  placeholder="未识别，可手工补录"
                  @change="onValueChange(row)"
                />
              </template>
            </el-table-column>
            <el-table-column label="原文位置" width="160">
              <template #default="{ row }">
                <span v-if="row.t === -1">段落 {{ row.r + 1 }}</span>
                <span v-else-if="row.t !== null && row.t !== undefined">
                  表{{ row.t }} 行{{ row.r }} 列{{ row.c }}
                </span>
                <span v-else class="muted">—</span>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="120">
              <template #default="{ row }">
                <el-tag :type="row.status === 'MATCHED' ? 'success' : 'warning'" size="small">
                  {{ row.status === 'MATCHED' ? '已识别' : '未识别' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="置信度" width="90">
              <template #default="{ row }">
                {{ row.confidence == null ? '—' : row.confidence.toFixed(2) }}
              </template>
            </el-table-column>
          </el-table>

          <div class="actions">
            <el-button type="success" :loading="rendering" @click="doRender">生成文件</el-button>
            <el-button v-if="generated" type="primary" plain @click="doDownload">下载</el-button>
            <span v-if="generated" class="hint">{{ generated.fileName }}（{{ generated.sizeBytes }} 字节）</span>
            <span class="hint">生成优先用「文档设置」里标注的字段位置；没标注则按 ${占位符} 渲染</span>
          </div>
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
          max-height="380"
          empty-text="先选一个模板"
        >
          <el-table-column prop="label" label="字段" width="180" />
          <el-table-column label="值" min-width="240">
            <template #default="{ row }">
              <el-input v-model="row.value" size="small" placeholder="填写内容" />
            </template>
          </el-table-column>
          <el-table-column label="来源" width="90" align="center">
            <template #default>
              <el-tag type="info" size="small">手工</el-tag>
            </template>
          </el-table-column>
        </el-table>

        <div class="actions">
          <el-button type="success" :loading="rendering" :disabled="!canGenerate" @click="doRender">
            生成文件
          </el-button>
          <el-button v-if="generated" type="primary" plain @click="doDownload">下载</el-button>
          <span class="hint">已填 {{ filledCount }} / 共 {{ manualRows.length }}</span>
          <span v-if="generated" class="hint">{{ generated.fileName }}（{{ generated.sizeBytes }} 字节）</span>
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
          <el-table class="paste-table" :data="parseItems" border size="small" max-height="380">
            <el-table-column prop="label" label="字段" width="180" />
            <el-table-column label="值" min-width="240">
              <template #default="{ row }">
                <el-input
                  v-model="row.value"
                  size="small"
                  placeholder="未识别，可手填"
                  @change="markManual(row)"
                />
              </template>
            </el-table-column>
            <el-table-column label="来源" width="100" align="center">
              <template #default="{ row }">
                <el-tag :type="sourceType(row)" size="small">{{ sourceLabel(row) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="置信度" width="90">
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
            <el-button type="success" :loading="rendering" :disabled="!canGenerate" @click="doRender">
              生成文件
            </el-button>
            <el-button v-if="generated" type="primary" plain @click="doDownload">下载</el-button>
            <span class="hint">已填 {{ filledCount }} / 共 {{ parseItems.length }}</span>
            <span v-if="generated" class="hint">{{ generated.fileName }}（{{ generated.sizeBytes }} 字节）</span>
          </div>
        </template>
      </template>
    </el-card>
    </el-col>

    <el-col :span="11">
    <el-card shadow="never" class="seal-card">
      <template #header>
        <div class="card-header">
          <span>电子签章</span>
          <el-tag type="info" size="small">转 PDF → 盖章 → 签名 → 验签</el-tag>
        </div>
      </template>

      <!-- 只走「模板 + 印章方案」：章和位置都在「文档设置 → 印章位置」配好，这里不传素材、不摆位置 -->
      <div class="seal-block">
        <div class="step-title">印章方案（在「文档设置」里配好）</div>
        <div class="seal-row">
          <el-select
            v-model="schemeId"
            class="scheme-select"
            placeholder="选择印章方案"
            style="flex: 1"
          >
            <el-option
              v-for="s in schemes"
              :key="s.id"
              :label="`${s.name}（${(s.items || []).length} 个章）`"
              :value="s.id"
            />
          </el-select>
        </div>
        <div v-if="!schemes.length" class="hint seal-hint">
          当前模板还没有印章方案，请先去 文档设置 → 印章位置 配置
        </div>
        <div v-else-if="schemes.length > 1" class="hint seal-hint">
          这个模板有 {{ schemes.length }} 套方案，先选一套再盖章
        </div>
      </div>

      <div class="actions">
        <el-button @click="doToPdf" :loading="converting" :disabled="!canToPdf">1. 转 PDF</el-button>
        <el-button @click="doStamp" :loading="stamping" :disabled="!pdfFile || !schemeId">
          2. 直接盖章
        </el-button>
        <el-button @click="doSign" :loading="signing" :disabled="!stampedFile">3. 签名</el-button>
        <el-button @click="doVerify" :loading="verifying" :disabled="!signedId">4. 验签</el-button>
      </div>

      <el-alert
        v-if="verifyResult"
        :type="verifyResult.valid ? 'success' : 'error'"
        :title="verifyResult.message"
        :description="`签名者 ${verifyResult.signer || '-'}｜证书 ${(verifyResult.certFingerprint || '').slice(0, 16)}…`"
        :closable="false"
        show-icon
      />
      <div v-else class="hint">
        <span v-if="pdfFile">PDF 文件 ID {{ pdfFile.id }}（{{ pdfFile.sizeBytes }} 字节）</span>
        <span v-if="stampedFile"> → 盖章后 {{ stampedFile.id }}</span>
        <span v-if="signedId"> → 已签名 #{{ signedId }}</span>
      </div>
    </el-card>
    </el-col>
  </el-row>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  extract,
  fetchFileBlob,
  getLayoutFields,
  listSealSchemes,
  listTemplates,
  parseText,
  render,
  renderLayout,
  renderValues,
  saveBlob,
  signDoc,
  stampByScheme,
  updateItem,
  uploadDoc,
  verifySign,
} from '@/api/document'

/** 录入方式：upload=上传单证（原链路）/ manual=按模板字段手填 / paste=粘贴文本识别 */
const mode = ref('upload')

const templates = ref([])
const templateId = ref(null)
const docFile = ref(null)
const extracting = ref(false)
const rendering = ref(false)
const result = ref(null)
const generated = ref(null)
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

// 签章链路状态
const schemes = ref([])
const schemeId = ref(null)
const pdfFile = ref(null)
const stampedFile = ref(null)
const signedId = ref(null)
const verifyResult = ref(null)
const converting = ref(false)
const stamping = ref(false)
const signing = ref(false)
const verifying = ref(false)

const canExtract = computed(() => !!docFile.value && !!templateId.value)

/** 当前模式下正在编辑的行（两种无源模式共用一套取值/计数逻辑） */
const editingRows = computed(() => (mode.value === 'manual' ? manualRows.value : parseItems.value))

const filledCount = computed(
  () => editingRows.value.filter((r) => String(r.value ?? '').trim() !== '').length,
)

const canGenerate = computed(() => !!templateId.value && editingRows.value.length > 0)

/** 转 PDF：上传模式要识别完；手工/粘贴模式只要有模板字段就能按值渲染 */
const canToPdf = computed(() => (mode.value === 'upload' ? !!result.value : canGenerate.value))

onMounted(async () => {
  await loadTemplates()
})

async function loadTemplates() {
  // 不按 docType 过滤：托书/提单是 BL，合同是 CONTRACT，单据该用哪个模板由人挑
  const res = await listTemplates()
  templates.value = res.data || []
}

function onDocChange(file) {
  docFile.value = file.raw
}

/** 切模式：清掉上一次的表格与产物，避免把上传模式的 taskId 带到按值渲染上 */
function onModeChange() {
  result.value = null
  generated.value = null
  pdfFile.value = null
  stampedFile.value = null
  signedId.value = null
  verifyResult.value = null
  parseItems.value = []
  parseUnmatched.value = []
  parseExpanded.value = false
  manualRows.value = []
  if (mode.value === 'manual' && templateId.value) loadManualFields()
  ElMessage.info('已切换，请重新识别/填写')
}

function onTemplateChange() {
  result.value = null
  generated.value = null
  pdfFile.value = null
  stampedFile.value = null
  signedId.value = null
  verifyResult.value = null
  manualRows.value = []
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

/** 拼 fieldKey → 值：空值不发，避免把模板里已有的内容覆盖成空 */
function collectValues() {
  const values = {}
  for (const r of editingRows.value) {
    const v = String(r.value ?? '').trim()
    if (r.fieldKey && v !== '') values[r.fieldKey] = v
  }
  return values
}

async function doExtract() {
  extracting.value = true
  generated.value = null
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
 * 生成文件：优先走「模板字段绑定」（设置页标注的单元格 / 坐标框）；
 * 模板一个字段都没绑时退回旧的占位符渲染，保证只用 ${占位符} 的老模板照常可用。
 * @returns {{file: object, viaLayout: boolean}}
 */
async function renderOutput(taskId, format) {
  try {
    const res = await renderLayout(taskId, format)
    return { file: res.data, viaLayout: true }
  } catch (e) {
    const msg = e?.response?.data?.msg || ''
    // 后端只在"模板还没有字段绑定"时抛这个；其他错误（转换失败等）照常上抛
    if (!msg.includes('字段绑定')) throw e
    const res = await render(taskId, format)
    return { file: res.data, viaLayout: false }
  }
}

/** 无源生成：不传单证、不建任务，直接把表里的值写进模板（docx / pdf 同一个接口） */
async function renderByValues(format) {
  const res = await renderValues({ templateId: templateId.value, format, values: collectValues() })
  return res.data
}

async function doRender() {
  if (mode.value !== 'upload') {
    if (!Object.keys(collectValues()).length) {
      ElMessage.warning('先填至少一个字段')
      return
    }
    rendering.value = true
    try {
      generated.value = await renderByValues('docx')
      ElMessage.success('已按填写内容生成 docx')
    } catch (e) {
      ElMessage.error(e?.response?.data?.msg || '生成失败')
    } finally {
      rendering.value = false
    }
    return
  }

  const miss = result.value?.unrecognized?.length || 0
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
  rendering.value = true
  try {
    const { file, viaLayout } = await renderOutput(result.value.taskId, 'docx')
    generated.value = file
    ElMessage.success(viaLayout ? '已按模板字段位置生成' : '模板未标注字段，已按占位符生成')
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '生成失败')
  } finally {
    rendering.value = false
  }
}

async function doDownload() {
  try {
    const blob = await fetchFileBlob(generated.value.id)
    saveBlob(blob, generated.value.fileName)
  } catch (e) {
    ElMessage.error('下载失败')
  }
}

// ---------- 签章 ----------

async function doToPdf() {
  converting.value = true
  try {
    let file
    if (mode.value === 'upload') {
      const out = await renderOutput(result.value.taskId, 'pdf')
      file = out.file
      ElMessage.success(out.viaLayout ? '已按模板字段位置转 PDF' : '已转 PDF（按占位符）')
    } else {
      if (!Object.keys(collectValues()).length) {
        ElMessage.warning('先填至少一个字段')
        return
      }
      file = await renderByValues('pdf')
      ElMessage.success('已按填写内容转 PDF')
    }
    pdfFile.value = file
    stampedFile.value = null
    signedId.value = null
    verifyResult.value = null
    const miss = mode.value === 'upload' ? result.value?.unrecognized?.length || 0 : 0
    if (miss > 0) ElMessage.warning(`有 ${miss} 个字段未识别，对应位置已留空`)
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '转 PDF 失败，检查 Gotenberg 是否启动')
  } finally {
    converting.value = false
  }
}

async function doStamp() {
  if (!schemeId.value) {
    ElMessage.warning('先选一个印章方案（在「文档设置 → 印章位置」里配）')
    return
  }
  stamping.value = true
  try {
    const res = await stampByScheme(pdfFile.value.id, schemeId.value)
    stampedFile.value = res.data.file
    signedId.value = null
    verifyResult.value = null
    ElMessage.success('盖章完成（' + res.data.fileName + '）')
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '盖章失败')
  } finally {
    stamping.value = false
  }
}

/**
 * 方案跟着模板走：换模板就重新拉一遍。
 * 只有一套时直接选中（用户没得挑）；多套时留空，必须人看一眼再选，避免盖错章。
 */
async function loadSchemes() {
  if (!templateId.value) {
    schemes.value = []
    schemeId.value = null
    return
  }
  try {
    const res = await listSealSchemes(templateId.value)
    schemes.value = res.data || []
    schemeId.value = schemes.value.length === 1 ? schemes.value[0].id : null
  } catch {
    schemes.value = []
    schemeId.value = null
  }
}

async function doSign() {
  signing.value = true
  try {
    const res = await signDoc(stampedFile.value.id, '公文电子签章')
    signedId.value = res.data.signedId
    ElMessage.success('签名完成')
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '签名失败')
  } finally {
    signing.value = false
  }
}

async function doVerify() {
  verifying.value = true
  try {
    const res = await verifySign(signedId.value)
    verifyResult.value = res.data
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '验签失败')
  } finally {
    verifying.value = false
  }
}
</script>

<style scoped>
.doc-workbench {
  padding: 4px;
  height: 100%;
  display: flex;
  flex-direction: column;
  min-height: 0;
  overflow: hidden;
}
.wb-row {
  flex: 1;
  min-height: 0;
}
.wb-row > .el-col {
  height: 100%;
}
.wb-row > .el-col > .el-card {
  height: 100%;
  display: flex;
  flex-direction: column;
}
.wb-row > .el-col > .el-card > :deep(.el-card__body) {
  flex: 1;
  min-height: 0;
  overflow: auto;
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
.seal-card {
  margin-top: 16px;
}
.seal-row {
  display: flex;
  align-items: center;
  gap: 8px;
}
.seal-hint {
  margin: 6px 0 0;
}
</style>
