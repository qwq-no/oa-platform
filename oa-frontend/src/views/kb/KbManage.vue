<script setup>
import { computed, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { UploadFilled } from '@element-plus/icons-vue'
import ProTable from '@/components/ProTable.vue'
import { useTable } from '@/composables/useTable'
import {
  deleteKbDoc,
  listKbDocs,
  rebuildKbIndex,
  uploadKbDoc,
} from '@/api/kb'
import { categoryOptions, formatKbTime, scopeText, validateKbFile } from '@/utils/kbDoc'

/**
 * 知识库管理（B88）：看有哪些语料、上传一篇、删一篇、重建索引。
 *
 * 三个刻意的做法：
 * - 上传走 `el-upload` 的 `auto-upload=false`：文件先过一遍前端校验再发请求，
 *   否则 el-upload 会自己发一个不带 token 的请求；
 * - 上传/删除/重建都放大 axios 超时（见 `api/kb.js`），因为导入是同步的；
 * - 删完**重新拉列表**而不是本地删行：磁盘 .md 是否真删掉只有后端知道，
 *   本地乐观更新会掩盖「删了库但文件还在、下次导入又复活」这种问题。
 */
const columns = [
  { prop: 'title', label: '标题', minWidth: '200' },
  { prop: 'category', label: '分类', width: '110', slot: 'category' },
  { prop: 'chunkCount', label: '块数', width: '80' },
  { prop: 'version', label: '版本', width: '80' },
  { prop: 'scope', label: '可见范围', minWidth: '150', slot: 'scope' },
  { prop: 'updatedAt', label: '更新时间', width: '150', slot: 'updatedAt' },
]

const { data, loading, pagination, searchForm, fetch, search, reset, handleSizeChange, handlePageChange } =
  useTable(listKbDocs, { defaultSearch: { keyword: '', category: '' } })

const categories = computed(() => categoryOptions(data.value))

const uploading = ref(false)
const rebuilding = ref(false)

/** 选完文件先校验（后缀/大小），通过才真的上传。 */
async function handleFileChange(uploadFile) {
  const raw = uploadFile?.raw
  const error = validateKbFile(raw)
  if (error) {
    ElMessage.error(error)
    return
  }
  uploading.value = true
  try {
    const form = new FormData()
    form.append('file', raw)
    const res = await uploadKbDoc(form)
    const result = res.data || {}
    ElMessage.success(`已导入「${result.docKey}」：${result.chunks} 块，${result.embedded} 块已向量化`)
    // 回到第一页并按最近更新排序，刚传的那篇一定在最上面
    pagination.page = 1
    await fetch()
  } catch {
    /* 拦截器已弹出后端 msg（如「只支持 Markdown（.md）文件」） */
  } finally {
    uploading.value = false
  }
}

async function handleDelete(row) {
  try {
    await ElMessageBox.confirm(
      `删除后「${row.title}」的 ${row.chunkCount ?? 0} 个块会从索引移除，问答不再命中，不可恢复。`,
      '删除语料',
      {
        type: 'warning',
        confirmButtonText: '删除',
        cancelButtonText: '取消',
        confirmButtonClass: 'el-button--danger',
      },
    )
  } catch {
    return // 用户取消
  }
  try {
    await deleteKbDoc(row.id)
    ElMessage.success('已删除')
    await fetch()
  } catch {
    /* 拦截器已提示 */
  }
}

async function handleRebuild() {
  rebuilding.value = true
  try {
    const res = await rebuildKbIndex()
    const result = res.data || {}
    ElMessage.success(`已重建：${result.indexedChunks} 块 / ${result.vectorCount} 向量`)
  } catch {
    /* 拦截器已提示 */
  } finally {
    rebuilding.value = false
  }
}
</script>

<template>
  <div class="kb-manage">
    <ProTable
      title="知识库管理"
      :columns="columns"
      :data="data"
      :loading="loading"
      :pagination="pagination"
      :show-add="false"
      :show-edit="false"
      :show-delete="false"
      :actions-width="100"
      row-key="id"
      @search="search"
      @reset="reset"
      @size-change="handleSizeChange"
      @page-change="handlePageChange"
    >
      <template #search-form>
        <el-form-item label="关键字">
          <el-input
            v-model="searchForm.keyword"
            placeholder="标题或文档键"
            clearable
            style="width: 200px"
            @keyup.enter="search"
          />
        </el-form-item>
        <el-form-item label="分类">
          <el-select v-model="searchForm.category" placeholder="全部" clearable style="width: 160px">
            <el-option v-for="c in categories" :key="c" :label="c" :value="c" />
          </el-select>
        </el-form-item>
      </template>

      <template #card-header-extra>
        <el-upload
          :auto-upload="false"
          :show-file-list="false"
          accept=".md"
          :on-change="handleFileChange"
        >
          <el-button
            v-permission="'kb:manage'"
            type="primary"
            :icon="UploadFilled"
            :loading="uploading"
          >
            {{ uploading ? '导入中…' : '上传制度文件' }}
          </el-button>
        </el-upload>
        <el-button
          v-permission="'kb:manage'"
          :loading="rebuilding"
          @click="handleRebuild"
        >
          重建索引
        </el-button>
      </template>

      <template #table-header>
        <p class="tip">
          只收 Markdown（.md，≤ 5 MB，需带 title 或正文 H1）。上传即同步导入并重建索引，问答立刻能命中。
        </p>
      </template>

      <template #category="{ row }">{{ row.category || '—' }}</template>
      <template #scope="{ row }">{{ scopeText(row.deptScope, row.roleScope) }}</template>
      <template #updatedAt="{ row }">{{ formatKbTime(row.updatedAt) }}</template>

      <template #actions="{ row }">
        <el-button v-permission="'kb:manage'" type="danger" link @click.stop="handleDelete(row)">
          删除
        </el-button>
      </template>
    </ProTable>
  </div>
</template>

<style scoped>
.tip {
  margin: 0 0 12px;
  color: var(--el-text-color-secondary);
  font-size: 13px;
  line-height: 1.6;
}

/* 375px：表格横向滚动而不是把页面撑破（ProTable 的 .table-wrap 默认没有 overflow） */
.kb-manage :deep(.table-wrap) {
  overflow-x: auto;
}

.kb-manage :deep(.el-table) {
  min-width: 820px;
}

@media (max-width: 767px) {
  .kb-manage :deep(.card-header) {
    flex-wrap: wrap;
    gap: 8px;
  }
}
</style>
