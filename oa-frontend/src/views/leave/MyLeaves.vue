<script setup>
import { ref, onMounted } from 'vue'
import { getMyLeaves } from '@/api/business/leave'
import { useTable } from '@/composables/useTable'
import ProTable from '@/components/ProTable.vue'

const leaveTypeMap = {
  annual: '年假', sick: '病假', personal: '事假', marriage: '婚假',
  maternity: '产假', bereavement: '丧假', other: '其他',
}

const columns = [
  { prop: 'leaveType', label: '类型', width: '80', slot: 'leaveType' },
  { prop: 'startDate', label: '开始日期', width: '120' },
  { prop: 'endDate', label: '结束日期', width: '120' },
  { prop: 'durationDays', label: '天数', width: '70' },
  { prop: 'reason', label: '原因', minWidth: '160' },
  { prop: 'status', label: '状态', width: '100', slot: 'status' },
  { prop: 'approverName', label: '审批人', width: '100', slot: 'approverName' },
  { prop: 'approveComment', label: '审批意见', minWidth: '120', slot: 'approveComment' },
  { prop: 'createdAt', label: '申请时间', width: '170' },
]

const statusFilter = ref('')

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
    @size-change="handleSizeChange"
    @page-change="handlePageChange"
  >
    <template #filter-bar>
      <el-select v-model="statusFilter" clearable placeholder="全部状态" style="width: 140px" @change="handleStatusChange">
        <el-option label="待审批" value="pending" />
        <el-option label="已通过" value="approved" />
        <el-option label="已拒绝" value="rejected" />
      </el-select>
    </template>
    <template #leaveType="{ row }">{{ leaveTypeMap[row.leaveType] || row.leaveType }}</template>
    <template #status="{ row }">
      <el-tag
        :type="row.status === 'approved' ? 'success' : row.status === 'rejected' ? 'danger' : 'warning'"
        size="small"
      >
        {{ row.status === 'pending' ? '待审批' : row.status === 'approved' ? '已通过' : '已拒绝' }}
      </el-tag>
    </template>
    <template #approverName="{ row }">{{ row.approverName || '-' }}</template>
    <template #approveComment="{ row }">{{ row.approveComment || '-' }}</template>
  </ProTable>
</template>
