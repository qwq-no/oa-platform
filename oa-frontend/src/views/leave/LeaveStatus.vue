<script setup>
import { ref, onMounted } from 'vue'
import { getApprovedLeaves } from '@/api/business/leave'
import { useTable } from '@/composables/useTable'
import ProTable from '@/components/ProTable.vue'

const leaveTypeMap = {
  annual: '年假', sick: '病假', personal: '事假', marriage: '婚假',
  maternity: '产假', bereavement: '丧假', other: '其他',
}

const columns = [
  { prop: 'employeeName', label: '姓名', width: '100' },
  { prop: 'departmentName', label: '部门', width: '120' },
  { prop: 'leaveType', label: '假期类型', width: '90', slot: 'leaveType' },
  { prop: 'startDate', label: '开始日期', width: '120' },
  { prop: 'endDate', label: '结束日期', width: '120' },
  { prop: 'durationDays', label: '天数', width: '70' },
  { prop: 'reason', label: '原因', minWidth: '200', slot: 'reason' },
]

const month = ref('')
const leaveType = ref('')

function buildParams() {
  const params = {}
  if (month.value) params.month = month.value
  if (leaveType.value) params.leaveType = leaveType.value
  return params
}

const { data, loading, pagination, fetch: _fetch } =
  useTable(getApprovedLeaves, { skipAutoFetch: true })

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

function handleFilterChange() {
  pagination.page = 1
  fetchRecords()
}

onMounted(fetchRecords)
</script>

<template>
  <ProTable
    title="请假情况"
    :columns="columns" :data="data" :loading="loading"
    :pagination="pagination"
    :show-search="false" :show-add="false"
    :show-edit="false" :show-delete="false"
    @size-change="handleSizeChange"
    @page-change="handlePageChange"
  >
    <template #filter-bar>
      <el-date-picker
        v-model="month" type="month" placeholder="选择月份"
        value-format="YYYY-MM" clearable @change="handleFilterChange"
      />
      <el-select
        v-model="leaveType"
        placeholder="假期类型" clearable style="width: 120px"
        @change="handleFilterChange"
      >
        <el-option label="全部" value="" />
        <el-option
          v-for="(label, key) in leaveTypeMap" :key="key"
          :label="label" :value="key"
        />
      </el-select>
    </template>
    <template #leaveType="{ row }">
      {{ leaveTypeMap[row.leaveType] || row.leaveType }}
    </template>
    <template #reason="{ row }">{{ row.reason || '-' }}</template>
  </ProTable>
</template>
