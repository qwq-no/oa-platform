<script setup>
import { ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getPendingLeaves, approveLeave } from '@/api/business/leave'
import { createActPlan } from '@/api/business/agent'
import { useTable } from '@/composables/useTable'
import ProTable from '@/components/ProTable.vue'
import LeaveDetailDrawer from '@/components/LeaveDetailDrawer.vue'
import ActPlanDrawer from '@/components/ActPlanDrawer.vue'
import { approvalHint, leaveTypeText } from '@/utils/leaveStatus'

const columns = [
  { prop: 'employeeName', label: '申请人', width: '100', slot: 'employeeName' },
  { prop: 'departmentName', label: '部门', width: '120', slot: 'departmentName' },
  { prop: 'leaveType', label: '类型', width: '80', slot: 'leaveType' },
  { prop: 'startDate', label: '开始', width: '120' },
  { prop: 'endDate', label: '结束', width: '120' },
  { prop: 'durationDays', label: '天数', width: '70' },
  { prop: 'currentLabel', label: '当前级', width: '150', slot: 'currentLevel' },
  { prop: 'reason', label: '原因', minWidth: '160' },
  { prop: 'createdAt', label: '申请时间', width: '170' },
]

const drawerVisible = ref(false)
const drawerRow = ref(null)

function openDetail(row) {
  drawerRow.value = row
  drawerVisible.value = true
}

const { data, loading, pagination, fetch, handleSizeChange, handlePageChange } =
  useTable(getPendingLeaves)

async function handleApprove(row, approved) {
  try {
    const action = approved ? '同意' : '拒绝'
    const who = row.employeeName || '-'
    const { value: comment } = await ElMessageBox.prompt(
      `${approvalHint(row)}请输入${action}「${who}」的请假意见`,
      `${action}请假申请`,
      { inputType: 'textarea', inputPlaceholder: '可选' },
    ).catch(() => null)
    if (comment === null && approved) return

    await approveLeave(row.id, { approved, comment: comment || undefined })
    ElMessage.success(`${action}成功`)
    fetch()
  } catch { /* cancel or error */ }
}

// 入口 A（`73`）：把「我的待办」交给 Agent 出方案，抽屉里改/授权/执行
const planVisible = ref(false)
const planId = ref('')
const planLoading = ref(false)

async function createBatchPlan() {
  planLoading.value = true
  try {
    const res = await createActPlan({ actionType: 'approval.batch', params: {} })
    const id = res?.data?.planId
    if (!id) { ElMessage.warning('没拿到方案，请重试'); return }
    planId.value = id
    planVisible.value = true
  } catch {
    /* 拦截器已提示（待办 > 20 等） */
  } finally {
    planLoading.value = false
  }
}
</script>

<template>
  <ProTable
    title="请假审批"
    :columns="columns" :data="data" :loading="loading"
    :pagination="pagination"
    :show-search="false" :show-add="false"
    :show-edit="false" :show-delete="false"
    :actions-width="240"
    class="leave-approval"
    @size-change="handleSizeChange"
    @page-change="handlePageChange"
    @row-click="openDetail"
  >
    <template #card-header-extra>
      <el-button type="primary" plain :loading="planLoading" @click="createBatchPlan">
        AI 帮我处理待办
      </el-button>
    </template>
    <template #leaveType="{ row }">{{ leaveTypeText(row.leaveType) }}</template>
    <template #employeeName="{ row }">{{ row.employeeName || '-' }}</template>
    <template #departmentName="{ row }">{{ row.departmentName || '-' }}</template>
    <template #currentLevel="{ row }">{{ row.currentLabel || '直属上级' }}</template>
    <template #actions="{ row }">
      <el-button type="primary" link @click.stop="openDetail(row)">详情</el-button>
      <el-button type="success" size="small" v-permission="'leave:approve'" @click.stop="handleApprove(row, true)">同意</el-button>
      <el-button type="danger" size="small" v-permission="'leave:approve'" @click.stop="handleApprove(row, false)">拒绝</el-button>
    </template>
  </ProTable>

  <LeaveDetailDrawer v-model="drawerVisible" :leave-id="drawerRow?.id || ''" :row="drawerRow" />
  <ActPlanDrawer v-model="planVisible" :plan-id="planId" @changed="fetch()" />
</template>
