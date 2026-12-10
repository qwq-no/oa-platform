<script setup>
import { ref, onMounted } from 'vue'
import { getMyLeaves } from '@/api/business/leave'
import { useTable } from '@/composables/useTable'
import ProTable from '@/components/ProTable.vue'
import LeaveDetailDrawer from '@/components/LeaveDetailDrawer.vue'
import {
  leaveTypeText, progressText, statusTagType, statusText,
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
    <template #approverName="{ row }">{{ row.approverName || '-' }}</template>
    <template #approveComment="{ row }">{{ row.approveComment || '-' }}</template>
    <template #actions="{ row }">
      <el-button type="primary" link @click.stop="openDetail(row)">详情</el-button>
    </template>
  </ProTable>

  <LeaveDetailDrawer v-model="drawerVisible" :leave-id="drawerRow?.id || ''" :row="drawerRow" />
</template>
