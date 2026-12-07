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

      <!-- 第一步：两个文件 -->
      <el-row :gutter="16">
        <el-col :span="12">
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
        <el-col :span="12">
          <div class="step-title">2. 选择模板</div>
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

      <div class="actions">
        <el-button type="primary" :loading="extracting" :disabled="!canExtract" @click="doExtract">
          开始识别
        </el-button>
        <span v-if="textHash" class="hint">文本指纹 {{ textHash.slice(0, 12) }}…</span>
      </div>

      <!-- 第三步：校对 -->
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
        <div v-else class="hint seal-hint">方案已自动选中，点「2. 直接盖章」位置和章一次盖完</div>
      </div>

      <div class="actions">
        <el-button @click="doToPdf" :loading="converting" :disabled="!result">1. 转 PDF</el-button>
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
  listSealSchemes,
  listTemplates,
  render,
  renderLayout,
  saveBlob,
  signDoc,
  stampByScheme,
  updateItem,
  uploadDoc,
  verifySign,
} from '@/api/document'

const templates = ref([])
const templateId = ref(null)
const docFile = ref(null)
const extracting = ref(false)
const rendering = ref(false)
const result = ref(null)
const generated = ref(null)
const textHash = ref('')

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

function onTemplateChange() {
  result.value = null
  generated.value = null
  pdfFile.value = null
  stampedFile.value = null
  signedId.value = null
  verifyResult.value = null
  loadSchemes()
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

async function doRender() {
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
    const { file, viaLayout } = await renderOutput(result.value.taskId, 'pdf')
    pdfFile.value = file
    stampedFile.value = null
    signedId.value = null
    verifyResult.value = null
    ElMessage.success(viaLayout ? '已按模板字段位置转 PDF' : '已转 PDF（按占位符）')
    const miss = result.value?.unrecognized?.length || 0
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
