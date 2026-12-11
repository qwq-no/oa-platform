<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { applyMakeup, cancelMakeup, getMyMakeup } from '@/api/business/attendance'
import { useTable } from '@/composables/useTable'
import ProTable from '@/components/ProTable.vue'
import {
  canCancelMakeup, makeupApproverText, makeupStatusTag, makeupStatusText, makeupTypeText,
} from '@/utils/makeupStatus'

const columns = [
  { prop: 'checkDate', label: '补卡日期', width: '120' },
  { prop: 'checkType', label: '类型', width: '90', slot: 'checkType' },
  { prop: 'reason', label: '原因', minWidth: '180' },
  { prop: 'status', label: '状态', width: '100', slot: 'status' },
  { prop: 'approverName', label: '审批人', width: '100', slot: 'approverName' },
  { prop: 'approveComment', label: '审批意见', minWidth: '140', slot: 'approveComment' },
  { prop: 'createdAt', label: '申请时间', width: '170' },
]

const statusOptions = [
  { label: '待审批', value: 'pending' },
  { label: '已通过', value: 'approved' },
  { label: '已驳回', value: 'rejected' },
  { label: '已撤回', value: 'cancelled' },
]

const statusFilter = ref('')

const { data, loading, pagination, fetch: _fetch } =
  useTable(getMyMakeup, { skipAutoFetch: true })

async function fetchRecords() {
  await _fetch(statusFilter.value ? { status: statusFilter.value } : {})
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

/** 撤回只有 `pending` 能点；原因可留空（后端 `PUT /cancel` 只校验状态） */
async function handleCancel(row) {
  try {
    await ElMessageBox.confirm(
      `撤回 ${row.checkDate} ${makeupTypeText(row.checkType)} 的补卡申请？撤回后需要重新提交。`,
      '撤回补卡',
      { type: 'warning', confirmButtonText: '撤回', cancelButtonText: '再想想' },
    )
  } catch {
    return
  }
  try {
    await cancelMakeup(row.id, {})
    ElMessage.success('已撤回')
    fetchRecords()
  } catch {
    /* 拦截器已弹出后端 msg（如「该申请已处理」），不再弹第二次 */
  }
}

/* ---------- 申请补卡 ---------- */

const dialogVisible = ref(false)
const submitting = ref(false)
const formRef = ref(null)
const form = reactive({ checkDate: '', checkType: 'check_in', reason: '' })

const rules = {
  checkDate: [{ required: true, message: '请选择补卡日期', trigger: 'change' }],
  checkType: [{ required: true, message: '请选择卡类型', trigger: 'change' }],
  reason: [
    { required: true, message: '请填写补卡原因', trigger: 'blur' },
    { max: 200, message: '原因最多 200 字', trigger: 'blur' },
  ],
}

/** 只能选过去与今天：后端也校验「不晚于今天」，这里先挡一次省一次往返 */
function disabledDate(date) {
  const today = new Date()
  today.setHours(23, 59, 59, 999)
  return date.getTime() > today.getTime()
}

function openDialog() {
  Object.assign(form, { checkDate: '', checkType: 'check_in', reason: '' })
  formRef.value?.clearValidate()
  dialogVisible.value = true
}

async function submit() {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  submitting.value = true
  try {
    await applyMakeup({ ...form })
    ElMessage.success('补卡申请已提交，等待直属上级审批')
    dialogVisible.value = false
    pagination.page = 1
    fetchRecords()
  } catch {
    /* 拦截器已把后端文案原样弹出（重复提交 / 已打上班卡 / 次数上限等） */
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <ProTable
    title="我的补卡"
    :columns="columns" :data="data" :loading="loading"
    :pagination="pagination"
    :show-search="false" :show-add="false"
    :show-edit="false" :show-delete="false"
    :actions-width="100"
    class="makeup-apply"
    @size-change="handleSizeChange"
    @page-change="handlePageChange"
  >
    <template #card-header-extra>
      <el-button type="primary" v-permission="'attendance:makeup'" @click="openDialog">
        申请补卡
      </el-button>
    </template>
    <template #filter-bar>
      <el-select
        v-model="statusFilter" clearable placeholder="全部状态"
        style="width: 140px"
        @change="handleStatusChange"
      >
        <el-option v-for="opt in statusOptions" :key="opt.value" :label="opt.label" :value="opt.value" />
      </el-select>
    </template>
    <template #checkType="{ row }">{{ makeupTypeText(row.checkType) }}</template>
    <template #status="{ row }">
      <el-tag :type="makeupStatusTag(row.status)" size="small">{{ makeupStatusText(row.status) }}</el-tag>
    </template>
    <template #approverName="{ row }">{{ makeupApproverText(row) }}</template>
    <template #approveComment="{ row }">{{ row.approveComment || '-' }}</template>
    <template #actions="{ row }">
      <el-button
        v-if="canCancelMakeup(row)"
        type="warning" link
        @click.stop="handleCancel(row)"
      >
        撤回
      </el-button>
      <span v-else class="no-action">-</span>
    </template>
  </ProTable>

  <el-dialog v-model="dialogVisible" title="申请补卡" width="min(92vw, 480px)">
    <el-form ref="formRef" :model="form" :rules="rules" label-width="84px">
      <el-form-item label="补卡日期" prop="checkDate">
        <el-date-picker
          v-model="form.checkDate" type="date" placeholder="只能选过去与今天"
          style="width: 100%" value-format="YYYY-MM-DD" :disabled-date="disabledDate"
        />
      </el-form-item>
      <el-form-item label="卡类型" prop="checkType">
        <el-radio-group v-model="form.checkType">
          <el-radio value="check_in">上班卡</el-radio>
          <el-radio value="check_out">下班卡</el-radio>
        </el-radio-group>
      </el-form-item>
      <el-form-item label="原因" prop="reason">
        <el-input
          v-model="form.reason" type="textarea" :rows="3" maxlength="200"
          show-word-limit placeholder="比如：当天忘记打卡"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="dialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="submit">提交</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.no-action { color: #c0c4cc; }
</style>
