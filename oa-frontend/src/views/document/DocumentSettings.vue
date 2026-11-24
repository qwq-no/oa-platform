<template>
  <div class="doc-settings">
    <el-tabs v-model="tab">
      <!-- 模板 -->
      <el-tab-pane label="文档模板" name="templates">
        <div class="toolbar">
          <el-input v-model="tpl.name" placeholder="模板名称" size="small" style="width: 160px" />
          <el-input v-model="tpl.code" placeholder="编码（可留空自动生成）" size="small" style="width: 200px" />
          <el-select v-model="tpl.docType" size="small" style="width: 140px">
            <el-option label="合同" value="CONTRACT" />
            <el-option label="提单" value="BL" />
            <el-option label="发票" value="INVOICE" />
          </el-select>
          <el-upload :auto-upload="false" :show-file-list="false" accept=".docx" :on-change="uploadTemplate">
            <el-button type="primary" size="small" :loading="tpl.uploading">上传模板</el-button>
          </el-upload>
          <span class="hint">模板中用 ${字段键} 占位</span>
        </div>

        <el-empty v-if="templates.length === 0" description="还没有模板" />
        <div v-else class="grid">
          <el-card v-for="t in templates" :key="t.id" shadow="hover" class="tile">
            <div class="thumb">
              <img v-if="t.preview" :src="t.preview" alt="模板预览" />
              <div v-else class="thumb-empty">无预览</div>
            </div>
            <div class="meta">
              <div class="name">{{ t.name }}</div>
              <div class="sub">{{ t.code }} · {{ t.docType }}</div>
              <el-tag size="small" type="info">{{ placeholderCount(t) }} 个字段</el-tag>
            </div>
          </el-card>
        </div>
      </el-tab-pane>

      <!-- 印章 -->
      <el-tab-pane label="电子印章" name="seals">
        <div class="toolbar">
          <el-input v-model="sealName" placeholder="印章名称" size="small" style="width: 180px" />
          <el-upload :auto-upload="false" :show-file-list="false" accept=".png" :on-change="uploadSeal">
            <el-button type="primary" size="small" :loading="sealUploading">上传印章（透明底 PNG）</el-button>
          </el-upload>
        </div>

        <el-empty v-if="seals.length === 0" description="还没有印章" />
        <div v-else class="grid">
          <el-card v-for="s in seals" :key="s.id" shadow="hover" class="tile">
            <div class="thumb seal-thumb">
              <img v-if="s.preview" :src="s.preview" alt="印章" />
              <div v-else class="thumb-empty">无图</div>
            </div>
            <div class="meta">
              <div class="name">{{ s.name }}</div>
              <div class="sub">ID {{ s.id }}</div>
            </div>
          </el-card>
        </div>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import {
  createSeal,
  createTemplate,
  fetchPreviewBlob,
  listSeals,
  listTemplates,
  sealImage,
} from '@/api/document'

const tab = ref('templates')
const templates = ref([])
const seals = ref([])
const sealName = ref('')
const sealUploading = ref(false)
const tpl = reactive({ name: '', code: '', docType: 'CONTRACT', uploading: false })

onMounted(refresh)

async function refresh() {
  await Promise.all([loadTemplates(), loadSeals()])
}

async function loadTemplates() {
  const res = await listTemplates()
  const list = res.data || []
  templates.value = await Promise.all(
    list.map(async (t) => {
      try {
        const blob = await fetchPreviewBlob(t.docxFileId, 1)
        return { ...t, preview: URL.createObjectURL(blob.data) }
      } catch {
        return { ...t, preview: '' }
      }
    }),
  )
}

function placeholderCount(t) {
  try {
    return Object.keys(JSON.parse(t.fieldMap || '{}')).length
  } catch {
    return 0
  }
}

async function loadSeals() {
  const res = await listSeals()
  const list = res.data || []
  seals.value = await Promise.all(
    list.map(async (s) => {
      try {
        const blob = await sealImage(s.id)
        return { ...s, preview: URL.createObjectURL(blob.data) }
      } catch {
        return { ...s, preview: '' }
      }
    }),
  )
}

async function uploadTemplate(file) {
  if (!tpl.name) {
    ElMessage.warning('先填模板名称')
    return
  }
  tpl.uploading = true
  try {
    await createTemplate(file.raw, {
      code: tpl.code || `TPL-${Date.now()}`,
      name: tpl.name,
      docType: tpl.docType,
    })
    ElMessage.success('模板已上传')
    tpl.name = ''
    tpl.code = ''
    await loadTemplates()
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '上传失败')
  } finally {
    tpl.uploading = false
  }
}

async function uploadSeal(file) {
  if (!sealName.value) {
    ElMessage.warning('先填印章名称')
    return
  }
  sealUploading.value = true
  try {
    await createSeal(file.raw, sealName.value)
    ElMessage.success('印章已上传')
    sealName.value = ''
    await loadSeals()
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '上传失败')
  } finally {
    sealUploading.value = false
  }
}
</script>

<style scoped>
.doc-settings {
  padding: 4px;
}
.toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 16px;
  flex-wrap: wrap;
}
.grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(200px, 1fr));
  gap: 16px;
}
.tile :deep(.el-card__body) {
  padding: 10px;
}
.thumb {
  height: 200px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: #fafafa;
  border: 1px solid #f0f0f0;
  overflow: hidden;
}
.thumb img {
  max-width: 100%;
  max-height: 100%;
  object-fit: contain;
}
.seal-thumb {
  height: 140px;
}
.thumb-empty {
  color: #c0c4cc;
  font-size: 12px;
}
.meta {
  margin-top: 8px;
}
.name {
  font-weight: 600;
  font-size: 14px;
}
.sub {
  color: #909399;
  font-size: 12px;
  margin: 2px 0 6px;
}
.hint {
  color: #909399;
  font-size: 12px;
}
</style>
