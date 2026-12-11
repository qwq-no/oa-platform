<script setup>
import { ElMessage, ElMessageBox } from 'element-plus'
import { approveMakeup, getPendingMakeup } from '@/api/business/attendance'
import { useTable } from '@/composables/useTable'
import ProTable from '@/components/ProTable.vue'
import { approveCommentError, makeupTypeText } from '@/utils/makeupStatus'

const columns = [
  { prop: 'employeeName', label: '申请人', width: '100', slot: 'employeeName' },
  { prop: 'departmentName', label: '部门', width: '120', slot: 'departmentName' },
  { prop: 'checkDate', label: '补卡日期', width: '120' },
  { prop: 'checkType', label: '类型', width: '90', slot: 'checkType' },
  { prop: 'reason', label: '原因', minWidth: '180' },
  { prop: 'createdAt', label: '申请时间', width: '170' },
]

const { data, loading, pagination, fetch, handleSizeChange, handlePageChange } =
  useTable(getPendingMakeup)

/**
 * 同意 / 拒绝：`ElMessageBox.prompt` 收集意见。
 * **拒绝必须写原因**（`approveCommentError` 同时被单测覆盖），同意可留空；
 * 校验只做一次提示，后端仍是权威（前端隐藏/校验都不是安全边界）。
 */
async function handleApprove(row, approved) {
  const action = approved ? '同意' : '拒绝'
  const who = row.employeeName || '该员工'
  let comment = ''
  try {
    const res = await ElMessageBox.prompt(
      `确定${action}「${who}」${row.checkDate} 的${makeupTypeText(row.checkType)}补卡申请吗？`,
      `${action}补卡申请`,
      {
        inputType: 'textarea',
        inputPlaceholder: approved ? '审批意见（可选）' : '拒绝原因（必填）',
        inputValidator: (value) => approveCommentError(approved, value) || true,
        confirmButtonText: action,
        cancelButtonText: '取消',
      },
    )
    comment = (res.value || '').trim()
  } catch {
    return // 用户取消
  }

  try {
    await approveMakeup(row.id, { approved, comment: comment || undefined })
    ElMessage.success(`${action}成功`)
    // 不做乐观更新：以后端状态为准，重新拉列表（批完这条就从待办消失）
    fetch()
  } catch {
    /* 拦截器已弹出后端 msg（如「只能审批直属下属的补卡」） */
  }
}
</script>

<template>
  <ProTable
    title="补卡审批"
    :columns="columns" :data="data" :loading="loading"
    :pagination="pagination"
    :show-search="false" :show-add="false"
    :show-edit="false" :show-delete="false"
    :actions-width="160"
    class="makeup-approval"
    @size-change="handleSizeChange"
    @page-change="handlePageChange"
  >
    <template #table-header>
      <div v-if="!loading && !data.length" class="empty-tip">
        暂无待审批的补卡
      </div>
    </template>
    <template #employeeName="{ row }">{{ row.employeeName || '-' }}</template>
    <template #departmentName="{ row }">{{ row.departmentName || '-' }}</template>
    <template #checkType="{ row }">{{ makeupTypeText(row.checkType) }}</template>
    <template #actions="{ row }">
      <el-button
        type="success" link
        v-permission="'attendance:makeup:approve'"
        @click.stop="handleApprove(row, true)"
      >
        同意
      </el-button>
      <el-button
        type="danger" link
        v-permission="'attendance:makeup:approve'"
        @click.stop="handleApprove(row, false)"
      >
        拒绝
      </el-button>
    </template>
  </ProTable>
</template>

<style scoped>
.empty-tip { margin-bottom: 12px; font-size: 13px; color: #909399; }
</style>
