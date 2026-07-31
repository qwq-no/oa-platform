<script setup>
import { ElMessage, ElMessageBox } from 'element-plus'
import { getPendingLeaves, approveLeave } from '@/api/business/leave'
import { useTable } from '@/composables/useTable'
import ProTable from '@/components/ProTable.vue'

const leaveTypeMap = {
  annual: '年假', sick: '病假', personal: '事假', marriage: '婚假',
  maternity: '产假', bereavement: '丧假', other: '其他',
}

const columns = [
  { prop: 'employeeName', label: '申请人', width: '100' },
  { prop: 'departmentName', label: '部门', width: '120' },
  { prop: 'leaveType', label: '类型', width: '80', slot: 'leaveType' },
  { prop: 'startDate', label: '开始', width: '120' },
  { prop: 'endDate', label: '结束', width: '120' },
  { prop: 'durationDays', label: '天数', width: '70' },
  { prop: 'reason', label: '原因', minWidth: '160' },
  { prop: 'createdAt', label: '申请时间', width: '170' },
]

const { data, loading, pagination, fetch, handleSizeChange, handlePageChange } =
  useTable(getPendingLeaves)

async function handleApprove(id, employeeName, approved) {
  try {
    const action = approved ? '同意' : '拒绝'
    const { value: comment } = await ElMessageBox.prompt(
      `请输入${action}「${employeeName}」的请假意见`,
      `${action}请假申请`,
      { inputType: 'textarea', inputPlaceholder: '可选' },
    ).catch(() => null)
    if (comment === null && approved) return

    await approveLeave(id, { approved, comment: comment || undefined })
    ElMessage.success(`${action}成功`)
    fetch()
  } catch { /* cancel or error */ }
}
</script>

<template>
  <ProTable
    title="请假审批"
    :columns="columns" :data="data" :loading="loading"
    :pagination="pagination"
    :show-search="false" :show-add="false"
    :show-edit="false" :show-delete="false"
    @size-change="handleSizeChange"
    @page-change="handlePageChange"
  >
    <template #leaveType="{ row }">
      {{ leaveTypeMap[row.leaveType] || row.leaveType }}
    </template>
    <template #actions="{ row }">
      <el-button type="success" size="small" v-permission="'leave:approve'" @click="handleApprove(row.id, row.employeeName, true)">同意</el-button>
      <el-button type="danger" size="small" v-permission="'leave:approve'" @click="handleApprove(row.id, row.employeeName, false)">拒绝</el-button>
    </template>
  </ProTable>
</template>
