<script setup>
import { ref, computed, onMounted } from 'vue'
import { getRecords } from '@/api/business/attendance'
import { getDepartmentTree } from '@/api/system/department'
import { useTable } from '@/composables/useTable'
import ProTable from '@/components/ProTable.vue'
import { useUserStore } from '@/stores/user'

const userStore = useUserStore()
const scope = userStore.scope
const canListDept = computed(() => userStore.hasPermission('department:list'))

const month = ref('')
const deptId = ref('')
const checkInType = ref('')
const deptTree = ref([])

const baseColumns = [
  { prop: 'checkInDate', label: '日期', width: '130' },
  { prop: 'checkInTime', label: '签到时间', width: '180' },
  { prop: 'checkInType', label: '类型', width: '100', slot: 'checkInType' },
  { prop: 'timeConfigLabel', label: '时段', width: '100' },
  { prop: 'checkInIp', label: 'IP 地址', width: '150', slot: 'checkInIp' },
]

const columns = computed(() => {
  if (scope >= 2) {
    return [
      { prop: 'employeeName', label: '姓名', width: '100' },
      ...baseColumns,
    ]
  }
  return baseColumns
})

function buildParams() {
  const params = {}
  if (month.value) params.yearMonth = month.value
  if (scope >= 2) {
    if (deptId.value) params.deptId = deptId.value
    if (checkInType.value) params.checkInType = checkInType.value
  }
  return params
}

const { data, loading, pagination, fetch: _fetch } =
  useTable(getRecords, { skipAutoFetch: true })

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

async function fetchDeptTree() {
  try {
    const res = await getDepartmentTree()
    deptTree.value = res.data || []
  } catch { /* ignore */ }
}

onMounted(() => {
  if (scope >= 2 && canListDept.value) fetchDeptTree()
  fetchRecords()
})
</script>

<template>
  <ProTable
    :title="scope >= 2 ? '员工考勤' : '考勤记录'"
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
      <template v-if="scope >= 2">
        <el-tree-select
          v-if="canListDept"
          v-model="deptId"
          :data="deptTree"
          :props="{ label: 'name', value: 'id', children: 'children' }"
          check-strictly clearable placeholder="选择部门"
          style="width: 200px"
          @change="handleFilterChange"
        />
        <span v-else style="color: #999; font-size: 12px; line-height: 32px; white-space: nowrap">无部门查看权限</span>
        <el-select
          v-model="checkInType"
          placeholder="考勤类型" clearable style="width: 120px"
          @change="handleFilterChange"
        >
          <el-option label="全部" value="" />
          <el-option label="正常" value="normal" />
          <el-option label="迟到" value="late" />
        </el-select>
      </template>
    </template>
    <template #checkInType="{ row }">
      <el-tag :type="row.checkInType === 'late' ? 'danger' : 'success'" size="small">
        {{ row.checkInType === 'late' ? '迟到' : '正常' }}
      </el-tag>
    </template>
    <template #checkInIp="{ row }">{{ row.checkInIp || '-' }}</template>
  </ProTable>
</template>
