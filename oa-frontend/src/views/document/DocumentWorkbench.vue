<template>
  <div class="doc-workbench">
  <!-- 左右两栏：左=识别与校对，右=签章与用印；各自内部滚动，整页不滚 -->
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
          <div class="template-upload">
            <el-input v-model="newTemplateName" placeholder="新模板名称" size="small" style="width: 45%" />
            <el-upload
              :auto-upload="false"
              :show-file-list="false"
              accept=".docx"
              :on-change="onTemplateFileChange"
            >
              <el-button size="small" :loading="creating">上传模板</el-button>
            </el-upload>
            <span class="hint">模板中用 ${字段键} 占位</span>
          </div>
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

      <div class="seal-block">
          <div class="step-title">印章方案（在「文档设置」里配好）</div>
          <div class="seal-row">
            <el-select v-model="schemeId" placeholder="选择印章方案" style="flex: 1">
              <el-option
                v-for="s in schemes"
                :key="s.id"
                :label="`${s.name}（${(s.items || []).length} 个章）`"
                :value="s.id"
              />
            </el-select>
          </div>
          <div class="hint" style="margin: 4px 0 10px">
            {{ schemes.length ? '选好方案后点「2. 直接盖章」，位置和章一次盖完' : '当前模板还没有印章方案，请先去「文档设置 → 印章位置」配置' }}
          </div>
          <div class="step-title">印章素材</div>
          <div class="seal-row">
            <el-select v-model="sealId" placeholder="选择印章" style="flex: 1" @change="onSealChange">
              <el-option v-for="s in seals" :key="s.id" :label="s.name" :value="s.id" />
            </el-select>
            <el-input v-model="newSealName" placeholder="新印章名称" size="small" style="width: 130px" />
            <el-upload :auto-upload="false" :show-file-list="false" accept=".png" :on-change="onSealFileChange">
              <el-button size="small" :loading="sealUploading">上传 PNG</el-button>
            </el-upload>
          </div>
          <div v-if="selectedSeal && selectedSeal.preview" class="seal-preview">
            <img :src="selectedSeal.preview" alt="印章预览" />
            <span class="hint">印章图按直径等比缩放</span>
          </div>
      </div>

      <div class="seal-block">
          <div class="step-title">盖章位置（点一下即可，可拖动微调）</div>
          <div
            v-if="previewUrl"
            ref="canvasRef"
            class="seal-canvas"
            @click="placeSeal"
          >
            <img :src="previewUrl" alt="页面预览" class="page-img" draggable="false" />
            <img
              v-if="selectedSeal && selectedSeal.preview"
              :src="selectedSeal.preview"
              class="seal-on-page"
              draggable="false"
              :style="sealStyle"
              @mousedown.stop.prevent="startMove"
            />
          </div>
          <div v-else class="preview-placeholder">转 PDF 后在此点击定位</div>
          <div class="pos-hint">
            页码
            <el-input-number v-model="pos.page" :min="1" :max="20" size="small" @change="loadPreview" />
            ｜ X {{ pos.xPct }}% · Y {{ pos.yPct }}% · 直径 {{ pos.diameterPct }}%
          </div>
      </div>

      <div class="actions">
        <el-button @click="doToPdf" :loading="converting" :disabled="!result">1. 转 PDF</el-button>
        <el-button v-if="canDirectSeal" @click="doStamp" :loading="stamping" :disabled="!pdfFile || !sealId">
          2. 直接盖章
        </el-button>
        <el-button v-else @click="openApplyDialog" :disabled="!pdfFile || !sealId">2. 发起用印申请</el-button>
        <el-button @click="doSign" :loading="signing" :disabled="!stampedFile">3. 签名</el-button>
        <el-button @click="doVerify" :loading="verifying" :disabled="!signedId">4. 验签</el-button>
      </div>

      <!-- 我的用印申请 -->
      <el-divider content-position="left">我的用印申请</el-divider>
      <el-table :data="myApplies" border size="small" max-height="260" empty-text="暂无申请">
        <el-table-column prop="bizNo" label="单号" width="170" />
        <el-table-column prop="reason" label="事由" min-width="140" />
        <el-table-column prop="copies" label="份数" width="70" />
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag :type="statusType(row.status)" size="small">{{ statusText(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="150">
          <template #default="{ row }">
            <el-button
              v-if="row.status === 'APPROVED'"
              size="small"
              type="primary"
              link
              @click="stampWithApply(row)"
            >用此申请盖章</el-button>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
      </el-table>

      <!-- 待审批（仅审批权限可见） -->
      <template v-if="canApprove">
        <el-divider content-position="left">待我审批</el-divider>
        <el-table :data="pendingApplies" border size="small" max-height="260" empty-text="没有待审批的申请">
          <el-table-column prop="bizNo" label="单号" width="170" />
          <el-table-column prop="applicantId" label="申请人" width="100" />
          <el-table-column prop="reason" label="事由" min-width="140" />
          <el-table-column label="操作" width="170">
            <template #default="{ row }">
              <el-button size="small" type="success" link @click="doApprove(row)">通过</el-button>
              <el-button size="small" type="danger" link @click="doReject(row)">驳回</el-button>
            </template>
          </el-table-column>
        </el-table>
      </template>

      <!-- 发起申请 -->
      <el-dialog v-model="applyDialog" title="发起用印申请" width="420px">
        <el-form label-width="80px" size="small">
          <el-form-item label="文件">
            <span>{{ pdfFile ? pdfFile.fileName : '请先转 PDF' }}</span>
          </el-form-item>
          <el-form-item label="印章">
            <span>{{ selectedSeal ? selectedSeal.name : '请选择印章' }}</span>
          </el-form-item>
          <el-form-item label="事由">
            <el-input v-model="applyReason" placeholder="如：与 XX 公司签订合同" />
          </el-form-item>
          <el-form-item label="份数">
            <el-input-number v-model="applyCopies" :min="1" :max="20" />
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button @click="applyDialog = false">取消</el-button>
          <el-button type="primary" :loading="applying" @click="doApply">提交</el-button>
        </template>
      </el-dialog>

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

    <el-dialog v-model="cropDialog" title="裁剪印章并设定形状" width="920px" destroy-on-close>
      <div class="seal-name-row">
        <span class="label">印章名称</span>
        <el-input v-model="newSealName" size="small" placeholder="例如：公司公章" style="width: 240px" />
      </div>
      <SealCropper
        v-if="cropSrc"
        :src="cropSrc"
        @confirm="onSealCropConfirm"
        @cancel="cropDialog = false"
      />
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import SealCropper from '@/components/SealCropper.vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useUserStore } from '@/stores/user'
import {
  approveApply,
  createSeal,
  createSealApply,
  createTemplate,
  fetchFileBlob,
  fetchPreviewBlob,
  saveBlob,
  extract,
  listMyApplies,
  listPendingApplies,
  listSeals,
  listSealSchemes,
  stampByScheme,
  listTemplates,
  rejectApply,
  render,
  renderLayout,
  sealImage,
  signDoc,
  stamp,
  updateItem,
  uploadDoc,
  verifySign,
} from '@/api/document'

const templates = ref([])
const templateId = ref(null)
const docFile = ref(null)
const newTemplateName = ref('')
const templateFile = ref(null)
const creating = ref(false)
const extracting = ref(false)
const rendering = ref(false)
const result = ref(null)
const generated = ref(null)
const textHash = ref('')

// 签章链路状态
const seals = ref([])
const sealId = ref(null)
const schemes = ref([])
const schemeId = ref(null)
const newSealName = ref('')
const sealUploading = ref(false)
const cropDialog = ref(false)
const cropSrc = ref('')
const pdfFile = ref(null)
const stampedFile = ref(null)
const signedId = ref(null)
const verifyResult = ref(null)
const converting = ref(false)
const stamping = ref(false)
const signing = ref(false)
const verifying = ref(false)
const pos = ref({ page: 1, xPct: 44, yPct: 60, diameterPct: 14 })
const previewUrl = ref('')
const canvasRef = ref(null)

const sealStyle = computed(() => ({
  left: pos.value.xPct + '%',
  top: pos.value.yPct + '%',
  width: pos.value.diameterPct + '%',
}))

// 用印申请与审批
const userStore = useUserStore()
const myApplies = ref([])
const pendingApplies = ref([])
const applyDialog = ref(false)
const applyReason = ref('')
const applyCopies = ref(1)
const applying = ref(false)

const canDirectSeal = computed(() => (userStore.permissions || []).includes('seal:use'))
const canApprove = computed(() => (userStore.permissions || []).includes('seal:approve'))

const canExtract = computed(() => !!docFile.value && !!templateId.value)

onMounted(async () => {
  await loadTemplates()
  await loadSeals()
  await loadApplies()
})

async function loadTemplates() {
  // 不按 docType 过滤：托书/提单是 BL，合同是 CONTRACT，单据该用哪个模板由人挑
  const res = await listTemplates()
  templates.value = res.data || []
}

function onDocChange(file) {
  docFile.value = file.raw
}

function onTemplateFileChange(file) {
  templateFile.value = file.raw
  submitTemplate()
}

function onTemplateChange() {
  result.value = null
  generated.value = null
  loadSchemes()
}

async function submitTemplate() {
  if (!templateFile.value) return
  if (!newTemplateName.value) {
    ElMessage.warning('先填模板名称')
    return
  }
  creating.value = true
  try {
    const res = await createTemplate(templateFile.value, {
      code: `TPL-${Date.now()}`,
      name: newTemplateName.value,
      docType: 'CONTRACT',
    })
    ElMessage.success(`模板已创建，占位符 ${Object.keys(res.data.fieldMap || {}).length} 个`)
    templateFile.value = null
    await loadTemplates()
    templateId.value = res.data.id
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '模板创建失败')
  } finally {
    creating.value = false
  }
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

async function loadSeals() {
  const res = await listSeals()
  const list = res.data || []
  // 印章图带 token 取回后再转成对象 URL，供 <img> 直接使用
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

const selectedSeal = computed(() => seals.value.find((s) => s.id === sealId.value))

function onSealChange() {
  // 换印章后，之前的签名结果作废
  stampedFile.value = null
  signedId.value = null
  verifyResult.value = null
}

/**
 * 选好图直接开裁剪弹窗——名称在弹窗里填。
 * 之前这里先校验名称，没填就直接 return，用户会以为"点了没反应"。
 */
function onSealFileChange(file) {
  if (!file || !file.raw) return
  if (cropSrc.value) URL.revokeObjectURL(cropSrc.value)
  // 名称没填就用文件名兜底，省一步输入
  if (!newSealName.value) {
    newSealName.value = (file.name || '印章').replace(/\.png$/i, '')
  }
  cropSrc.value = URL.createObjectURL(file.raw)
  cropDialog.value = true
}

async function onSealCropConfirm(payload) {
  if (!newSealName.value || !newSealName.value.trim()) {
    ElMessage.warning('填一下印章名称')
    return
  }
  sealUploading.value = true
  try {
    const res = await createSeal(payload.blob, newSealName.value.trim(), { shape: payload.shape })
    ElMessage.success('印章已保存')
    newSealName.value = ''
    cropDialog.value = false
    if (cropSrc.value) URL.revokeObjectURL(cropSrc.value)
    cropSrc.value = ''
    await loadSeals()
    sealId.value = res.data.id
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '印章上传失败')
  } finally {
    sealUploading.value = false
  }
}

async function doToPdf() {
  converting.value = true
  try {
    const { file, viaLayout } = await renderOutput(result.value.taskId, 'pdf')
    pdfFile.value = file
    await loadPreview()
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

/** 方案跟着模板走：换模板就重新拉一遍 */
async function loadSchemes() {
  if (!templateId.value) {
    schemes.value = []
    schemeId.value = null
    return
  }
  try {
    const res = await listSealSchemes(templateId.value)
    schemes.value = res.data || []
    schemeId.value = schemes.value.length ? schemes.value[0].id : null
  } catch {
    schemes.value = []
    schemeId.value = null
  }
}

// ---------- 用印申请 ----------

async function loadApplies() {
  try {
    const mine = await listMyApplies()
    myApplies.value = mine.data || []
    if (canApprove.value) {
      const pending = await listPendingApplies()
      pendingApplies.value = pending.data || []
    }
  } catch {
    // 无权限时静默
  }
}

function openApplyDialog() {
  applyReason.value = ''
  applyCopies.value = 1
  applyDialog.value = true
}

async function doApply() {
  if (!applyReason.value.trim()) {
    ElMessage.warning('请填写用印事由')
    return
  }
  applying.value = true
  try {
    const res = await createSealApply({
      fileId: pdfFile.value.id,
      sealId: sealId.value,
      reason: applyReason.value.trim(),
      copies: applyCopies.value,
    })
    ElMessage.success(`已提交，单号 ${res.data.bizNo}`)
    applyDialog.value = false
    await loadApplies()
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '提交失败')
  } finally {
    applying.value = false
  }
}

async function stampWithApply(row) {
  stamping.value = true
  try {
    const res = await stamp({
      fileId: row.fileId,
      sealId: row.sealId,
      page: pos.value.page,
      xPct: pos.value.xPct,
      yPct: pos.value.yPct,
      diameterPct: pos.value.diameterPct,
      opacity: 0.9,
      applyId: row.id,
    })
    stampedFile.value = res.data.file
    signedId.value = null
    verifyResult.value = null
    ElMessage.success(`盖章完成（${res.data.applyBizNo}）`)
    await loadApplies()
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '盖章失败')
  } finally {
    stamping.value = false
  }
}

async function doApprove(row) {
  try {
    await approveApply(row.id)
    ElMessage.success('已通过')
    await loadApplies()
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '审批失败')
  }
}

async function doReject(row) {
  try {
    const { value } = await ElMessageBox.prompt('请填写驳回原因', '驳回用印申请', { inputValue: '材料不齐' })
    await rejectApply(row.id, value)
    ElMessage.success('已驳回')
    await loadApplies()
  } catch {
    // 取消
  }
}

function statusText(status) {
  return {
    SUBMITTED: '待审批',
    APPROVED: '已通过',
    REJECTED: '已驳回',
    USED: '已用印',
    CANCELED: '已作废',
    DRAFT: '草稿',
  }[status] || status
}

function statusType(status) {
  return {
    SUBMITTED: 'warning',
    APPROVED: 'success',
    USED: 'info',
    REJECTED: 'danger',
  }[status] || 'info'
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


// ---------- 预览与定位 ----------

async function loadPreview() {
  if (!pdfFile.value) return
  try {
    const blob = await fetchPreviewBlob(pdfFile.value.id, pos.value.page)
    if (previewUrl.value) URL.revokeObjectURL(previewUrl.value)
    previewUrl.value = URL.createObjectURL(blob)
  } catch {
    previewUrl.value = ''
  }
}

function placeSeal(event) {
  if (!canvasRef.value) return
  const rect = canvasRef.value.getBoundingClientRect()
  const x = ((event.clientX - rect.left) / rect.width) * 100
  const y = ((event.clientY - rect.top) / rect.height) * 100
  const half = pos.value.diameterPct / 2
  pos.value.xPct = clamp(x - half)
  pos.value.yPct = clamp(y - half)
}

function startMove(event) {
  if (!canvasRef.value) return
  const rect = canvasRef.value.getBoundingClientRect()
  const startX = event.clientX
  const startY = event.clientY
  const originX = pos.value.xPct
  const originY = pos.value.yPct

  const onMove = (e) => {
    const dx = ((e.clientX - startX) / rect.width) * 100
    const dy = ((e.clientY - startY) / rect.height) * 100
    pos.value.xPct = clamp(originX + dx)
    pos.value.yPct = clamp(originY + dy)
  }
  const onUp = () => {
    window.removeEventListener('mousemove', onMove)
    window.removeEventListener('mouseup', onUp)
  }
  window.addEventListener('mousemove', onMove)
  window.addEventListener('mouseup', onUp)
}

function clamp(v) {
  return Math.max(0, Math.min(100, Math.round(v)))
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
.template-upload {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 8px;
}
.seal-name-row {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
}
.seal-name-row .label {
  font-size: 13px;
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
.seal-preview {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 10px;
}
.seal-canvas {
  position: relative;
  width: 100%;
  max-width: 320px;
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
.preview-placeholder {
  border: 1px dashed #dcdfe6;
  border-radius: 4px;
  height: 180px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #c0c4cc;
  font-size: 12px;
}
.pos-hint {
  margin-top: 6px;
  color: #909399;
  font-size: 12px;
  display: flex;
  align-items: center;
  gap: 6px;
}
.seal-preview img {
  width: 72px;
  height: 72px;
  object-fit: contain;
  border: 1px dashed #dcdfe6;
  border-radius: 4px;
}
</style>






