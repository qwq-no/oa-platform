<script setup>
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  fetchArchiveBlob, getArchiveDetail, getArchiveList, getArchiveStats,
  saveBlob, scanArchiveDue, voidArchive,
} from '@/api/document'
import { useTable } from '@/composables/useTable'
import ProTable from '@/components/ProTable.vue'
import {
  archiveCategoryText, archiveStatusTag, archiveStatusText, dueDateText,
  dueSoonCount, formatDateTime, generatorText, retentionText, thisYearCount,
} from '@/utils/archiveStatus'

/**
 * 档案台账（`63`/`64` 后端，`81` 页面）。
 * 列表默认只查 `archived`（后端口径），撤销过的档案在「已撤销」筛选下才出现；
 * 「到期扫描」是演示「自动提醒」的入口（幂等，重复扫不会重复发）。
 */

const columns = [
  { prop: 'archiveNo', label: '档案号', width: '150' },
  { prop: 'title', label: '题名', minWidth: '180' },
  { prop: 'category', label: '类别', width: '80', slot: 'category' },
  { prop: 'generatedByName', label: '生成人', width: '100', slot: 'generator' },
  { prop: 'retentionYears', label: '保管期', width: '90', slot: 'retention' },
  { prop: 'dueDate', label: '到期日', width: '110', slot: 'dueDate' },
  { prop: 'status', label: '状态', width: '100', slot: 'status' },
  { prop: 'createdAt', label: '生成时间', width: '170', slot: 'createdAt' },
]

const search = reactive({ keyword: '', category: '', year: '' })
const yearOptions = ref([])

const stats = ref({ total: 0, byCategory: [], byYear: [], byTemplate: [] })
/** 近 30 天到期：`/stats` 没有这个聚合，见 `loadStats()` 里的折中 */
const dueSoon = ref(0)

const { data, loading, pagination, fetch: _fetch } =
  useTable(getArchiveList, { skipAutoFetch: true })

function buildParams() {
  const params = {}
  if (search.keyword) params.keyword = search.keyword.trim()
  if (search.category) params.category = search.category
  if (search.year) params.year = search.year
  return params
}

async function fetchRecords() {
  await _fetch(buildParams())
}

function handleSearch() {
  pagination.page = 1
  fetchRecords()
}

function handleReset() {
  Object.assign(search, { keyword: '', category: '', year: '' })
  handleSearch()
}

function handleSizeChange(size) {
  pagination.size = size
  pagination.page = 1
  fetchRecords()
}

function handlePageChange(page) {
  pagination.page = page
  fetchRecords()
}

/**
 * 顶部三张卡片：
 * - 档案总数 / 本年度新增 直接取 `/stats`（`total`、`byYear`）；
 * - 近 30 天到期 `/stats` 里没有，用一次 `pageSize=100` 的已归档列表在**纯函数**里数（`dueSoonCount`）。
 *   规模超过 100 条时会偏少，已在报告「偏差」里写明，没有在前端假装是精确聚合。
 */
async function loadStats() {
  try {
    const res = await getArchiveStats()
    stats.value = res?.data || { total: 0, byCategory: [], byYear: [], byTemplate: [] }
    yearOptions.value = (stats.value.byYear || []).map((x) => x.label).filter((x) => x !== null && x !== undefined)
    const list = await getArchiveList({ page: 1, pageSize: 100, status: 'archived' })
    dueSoon.value = dueSoonCount(list?.data?.records || [], 30)
  } catch {
    /* 统计失败不影响列表与检索；错误由拦截器提示 */
  }
}

onMounted(async () => {
  await Promise.all([fetchRecords(), loadStats()])
})

const total = computed(() => Number(stats.value.total) || 0)
const thisYear = computed(() => thisYearCount(stats.value.byYear))

/* ---------- 详情抽屉 ---------- */

const mq = window.matchMedia('(max-width: 767px)')
const isNarrow = ref(mq.matches)
function onNarrowChange(e) {
  isNarrow.value = e.matches
}
onMounted(() => mq.addEventListener('change', onNarrowChange))
onUnmounted(() => mq.removeEventListener('change', onNarrowChange))
const drawerSize = computed(() => (isNarrow.value ? '92%' : '560px'))

const drawerVisible = ref(false)
const detailLoading = ref(false)
const detail = ref(null)

async function openDetail(row) {
  detail.value = row
  drawerVisible.value = true
  detailLoading.value = true
  try {
    const res = await getArchiveDetail(row.id)
    detail.value = res?.data || row
  } catch {
    /* 详情失败仍显示列表行，抽屉不空 */
  } finally {
    detailLoading.value = false
  }
}

/* ---------- 下载 / 撤销 / 到期扫描 ---------- */

async function handleDownload(row) {
  try {
    const blob = await fetchArchiveBlob(row.id)
    saveBlob(blob, row.fileName || `${row.archiveNo}.pdf`)
  } catch {
    /* 拦截器已提示 */
  }
}

function voidValidator(value) {
  return value && String(value).trim() ? true : '请填写撤销原因'
}

async function handleVoid(row) {
  let remark = ''
  try {
    const res = await ElMessageBox.prompt(
      `撤销后默认台账不再显示（详情仍可查看），档案号 ${row.archiveNo} 保留。`,
      '撤销归档',
      {
        inputType: 'textarea',
        inputPlaceholder: '撤销原因（必填）',
        inputValidator: voidValidator,
        confirmButtonText: '撤销归档',
        cancelButtonText: '取消',
      },
    )
    remark = (res.value || '').trim()
  } catch {
    return
  }
  try {
    await voidArchive(row.id, remark)
    ElMessage.success('已撤销归档')
    fetchRecords()
    loadStats()
  } catch {
    /* 拦截器已提示 */
  }
}

const scanning = ref(false)

async function handleScan() {
  scanning.value = true
  try {
    const res = await scanArchiveDue(90)
    const d = res?.data || {}
    await ElMessageBox.alert(
      `扫描 ${d.scanned ?? 0} 份，发提醒 ${d.notified ?? 0} 条，跳过 ${d.skipped ?? 0} 条，`
      + `兜底 ${d.fallback ?? 0} 条（窗口 ${d.windowDays ?? 90} 天，截止 ${d.limit || '-'}）。`,
      '到期扫描完成',
      { confirmButtonText: '知道了' },
    )
  } catch {
    /* 拦截器已提示 */
  } finally {
    scanning.value = false
  }
}
</script>

<template>
  <div class="archive-ledger">
    <el-row :gutter="20" class="stat-row">
      <el-col :xs="24" :sm="8">
        <el-card shadow="hover">
          <div class="stat">
            <div class="stat-title">档案总数</div>
            <div class="stat-value">{{ total }}<small> 份</small></div>
          </div>
        </el-card>
      </el-col>
      <el-col :xs="24" :sm="8">
        <el-card shadow="hover">
          <div class="stat">
            <div class="stat-title">本年度新增</div>
            <div class="stat-value">{{ thisYear }}<small> 份</small></div>
          </div>
        </el-card>
      </el-col>
      <el-col :xs="24" :sm="8">
        <el-card shadow="hover">
          <div class="stat">
            <div class="stat-title">
              近 30 天到期
              <el-tooltip content="按已归档档案的前 100 条统计；到期精确清单用右上「到期扫描」" placement="top">
                <span class="stat-help">?</span>
              </el-tooltip>
            </div>
            <div class="stat-value">{{ dueSoon }}<small> 份</small></div>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <ProTable
      title="档案台账"
      :columns="columns" :data="data" :loading="loading"
      :pagination="pagination"
      :show-add="false"
      :show-edit="false" :show-delete="false"
      :actions-width="170"
      class="archive-table"
      @search="handleSearch"
      @reset="handleReset"
      @size-change="handleSizeChange"
      @page-change="handlePageChange"
    >
      <template #card-header-extra>
        <el-button
          v-permission="'document:archive:manage'"
          :loading="scanning"
          @click="handleScan"
        >
          到期扫描
        </el-button>
      </template>
      <template #search-form>
        <el-form-item label="关键字">
          <el-input
            v-model="search.keyword" clearable placeholder="档案号或题名"
            style="width: 200px" @keyup.enter="handleSearch"
          />
        </el-form-item>
        <el-form-item label="类别">
          <el-select v-model="search.category" clearable placeholder="全部" style="width: 120px">
            <el-option label="公文" value="GW" />
            <el-option label="单证" value="DJ" />
          </el-select>
        </el-form-item>
        <el-form-item label="年份">
          <el-select v-model="search.year" clearable placeholder="全部" style="width: 120px">
            <el-option v-for="y in yearOptions" :key="y" :label="String(y)" :value="y" />
          </el-select>
        </el-form-item>
      </template>
      <template #table-header>
        <div v-if="!loading && !data.length" class="empty-tip">没有符合条件的档案</div>
      </template>
      <template #category="{ row }">{{ archiveCategoryText(row.category) }}</template>
      <template #generator="{ row }">{{ generatorText(row) }}</template>
      <template #retention="{ row }">{{ retentionText(row.retentionYears) }}</template>
      <template #dueDate="{ row }">{{ dueDateText(row.dueDate) }}</template>
      <template #status="{ row }">
        <el-tag :type="archiveStatusTag(row.status)" size="small">{{ archiveStatusText(row.status) }}</el-tag>
      </template>
      <template #createdAt="{ row }">{{ formatDateTime(row.createdAt) }}</template>
      <template #actions="{ row }">
        <el-button type="primary" link @click.stop="openDetail(row)">详情</el-button>
        <el-button type="primary" link @click.stop="handleDownload(row)">下载</el-button>
        <el-button
          v-if="row.status === 'archived'"
          v-permission="'document:archive:manage'"
          type="danger" link
          @click.stop="handleVoid(row)"
        >
          撤销
        </el-button>
      </template>
    </ProTable>

    <el-drawer v-model="drawerVisible" :size="drawerSize" title="档案详情" class="archive-drawer">
      <div v-loading="detailLoading">
        <el-descriptions v-if="detail" :column="1" border size="small">
          <el-descriptions-item label="档案号">{{ detail.archiveNo || '-' }}</el-descriptions-item>
          <el-descriptions-item label="题名">{{ detail.title || '-' }}</el-descriptions-item>
          <el-descriptions-item label="文件名">{{ detail.fileName || '-' }}</el-descriptions-item>
          <el-descriptions-item label="类别">{{ archiveCategoryText(detail.category) }}</el-descriptions-item>
          <el-descriptions-item label="模板">{{ detail.templateName || '未关联模板' }}</el-descriptions-item>
          <el-descriptions-item label="生成人">{{ generatorText(detail) }}</el-descriptions-item>
          <el-descriptions-item label="签名">
            {{ detail.verifyValid ? '已签名且验签通过' : (detail.signerId ? '已签名，验签未通过' : '未签名') }}
          </el-descriptions-item>
          <el-descriptions-item label="保管期">{{ retentionText(detail.retentionYears) }}</el-descriptions-item>
          <el-descriptions-item label="到期日">{{ dueDateText(detail.dueDate) }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag :type="archiveStatusTag(detail.status)" size="small">{{ archiveStatusText(detail.status) }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="到期提醒">
            {{ detail.notifiedAt ? `已提醒（${formatDateTime(detail.notifiedAt)}）` : '未提醒' }}
          </el-descriptions-item>
          <el-descriptions-item label="备注">{{ detail.remark || '-' }}</el-descriptions-item>
          <el-descriptions-item label="生成时间">{{ formatDateTime(detail.createdAt) }}</el-descriptions-item>
          <el-descriptions-item label="更新时间">{{ formatDateTime(detail.updatedAt) }}</el-descriptions-item>
        </el-descriptions>
        <el-empty v-else description="没有拿到详情" />
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
.stat-row { margin-bottom: 16px; }
.stat-title { font-size: 13px; color: #909399; margin-bottom: 6px; }
.stat-value { font-size: 26px; font-weight: 600; color: #303133; line-height: 1.2; }
.stat-value small { font-size: 12px; font-weight: 400; color: #909399; }
.stat-help {
  display: inline-flex; align-items: center; justify-content: center;
  width: 14px; height: 14px; margin-left: 4px; border-radius: 50%;
  border: 1px solid #c0c4cc; color: #909399; font-size: 10px; cursor: help;
}
.empty-tip { margin-bottom: 12px; font-size: 13px; color: #909399; }
</style>
