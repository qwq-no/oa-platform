<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { cancelLeave, getMyLeaves } from '@/api/business/leave'
import { useTable } from '@/composables/useTable'
import ProTable from '@/components/ProTable.vue'
import LeaveDetailDrawer from '@/components/LeaveDetailDrawer.vue'
import {
  approverText, leaveTypeText, progressText, statusTagType, statusText,
} from '@/utils/leaveStatus'

const columns = [
  { prop: 'leaveType', label: '类型', width: '80', slot: 'leaveType' },
  { prop: 'startDate', label: '开始日期', width: '120' },
  { prop: 'endDate', label: '结束日期', width: '120' },
  { prop: 'durationDays', label: '天数', width: '70' },
  { prop: 'reason', label: '原因', minWidth: '160' },
  { prop: 'status', label: '状态', width: '100', slot: 'status' },
  { prop: 'currentLevel', label: '审批进度', width: '190', slot: 'progress' },
  { prop: 'approverName', label: '审批人', width: '100', slot: 'approverName' },
  { prop: 'approveComment', label: '审批意见', minWidth: '120', slot: 'approveComment' },
  { prop: 'createdAt', label: '申请时间', width: '170' },
]

const statusOptions = [
  { label: '待审批', value: 'pending' },
  { label: '已通过', value: 'approved' },
  { label: '已拒绝', value: 'rejected' },
  { label: '已撤回', value: 'cancelled' },
]

const statusFilter = ref('')

const drawerVisible = ref(false)
const drawerRow = ref(null)

function openDetail(row) {
  drawerRow.value = row
  drawerVisible.value = true
}

/**
 * 撤回 / 撤销的两种口径（`70`）：
 * - `pending` 撤回：原因可留空，流程立即终止；
 * - `approved` 撤销：原因必填，后端会回滚已扣的年假额度。
 */
const CANCEL_CONFIG = {
  pending: {
    title: '撤回请假',
    tip: '撤回后审批流程立即终止。',
    reasonRequired: false,
    success: '已撤回',
  },
  approved: {
    title: '撤销请假',
    tip: '撤销后将回滚已扣的年假额度，且无法恢复。',
    reasonRequired: true,
    success: '已撤销',
  },
}

async function handleCancel(row) {
  const cfg = CANCEL_CONFIG[row.status]
  if (!cfg) return

  let reason = ''
  try {
    const res = await ElMessageBox.prompt(
      cfg.tip,
      cfg.title,
      {
        inputType: 'textarea',
        inputPlaceholder: cfg.reasonRequired ? '撤销原因（必填）' : '原因（可留空）',
        inputValidator: (v) => (!cfg.reasonRequired || (v && v.trim()) ? true : '请填写撤销原因'),
      },
    )
    reason = (res.value || '').trim()
  } catch {
    return // 用户取消
  }

  try {
    await cancelLeave(row.id, reason ? { reason } : {})
    ElMessage.success(cfg.success)
    // 不做乐观更新：以后端状态为准，重新拉列表
    fetchRecords()
  } catch {
    /* 失败时 request 拦截器已把后端 msg 弹出，这里不再弹第二次 */
  }
}

function buildParams() {
  const params = {}
  if (statusFilter.value) params.status = statusFilter.value
  return params
}

const { data, loading, pagination, fetch: _fetch } =
  useTable(getMyLeaves, { skipAutoFetch: true })

async function fetchRecords() {
  await _fetch(buildParams())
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

function handleStatusChange() {
  pagination.page = 1
  fetchRecords()
}

onMounted(fetchRecords)
</script>

<template>
  <ProTable
    title="我的请假"
    :columns="columns" :data="data" :loading="loading"
    :pagination="pagination"
    :show-search="false" :show-add="false"
    :show-edit="false" :show-delete="false"
    :actions-width="190"
    class="my-leaves"
    @size-change="handleSizeChange"
    @page-change="handlePageChange"
    @row-click="openDetail"
  >
    <template #filter-bar>
      <el-select v-model="statusFilter" clearable placeholder="全部状态" style="width: 140px" @change="handleStatusChange">
        <el-option v-for="opt in statusOptions" :key="opt.value" :label="opt.label" :value="opt.value" />
      </el-select>
    </template>
    <template #leaveType="{ row }">{{ leaveTypeText(row.leaveType) }}</template>
    <template #status="{ row }">
      <el-tag :type="statusTagType(row.status)" size="small">{{ statusText(row.status) }}</el-tag>
    </template>
    <template #progress="{ row }">{{ progressText(row) }}</template>
    <template #approverName="{ row }">{{ approverText(row) }}</template>
    <template #approveComment="{ row }">{{ row.approveComment || '-' }}</template>
    <template #actions="{ row }">
      <el-button type="primary" link @click.stop="openDetail(row)">详情</el-button>
      <el-button v-if="row.status === 'pending'" type="warning" link @click.stop="handleCancel(row)">撤回</el-button>
      <el-button v-else-if="row.status === 'approved'" type="danger" link @click.stop="handleCancel(row)">撤销</el-button>
    </template>
  </ProTable>

  <LeaveDetailDrawer v-model="drawerVisible" :leave-id="drawerRow?.id || ''" :row="drawerRow" />
</template>
