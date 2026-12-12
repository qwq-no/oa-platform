<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { cancelLeave, getLeaveBalance, getMyLeaves } from '@/api/business/leave'
import { createActPlan } from '@/api/business/agent'
import { useTable } from '@/composables/useTable'
import ProTable from '@/components/ProTable.vue'
import LeaveDetailDrawer from '@/components/LeaveDetailDrawer.vue'
import ActPlanDrawer from '@/components/ActPlanDrawer.vue'
import {
  approverText, leaveTypeText, progressText, statusTagType, statusText,
} from '@/utils/leaveStatus'
import { balanceYears, formatBalance } from '@/utils/leaveBalance'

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

/**
 * 年假余额卡片（`84`）：额度只认后端 `remainingDays`，前端不自己减。
 * 该年没建账时 `data=null`，卡片说「该年暂无额度账」，**不显示 0**。
 */
const yearOptions = balanceYears()
const balanceYear = ref(yearOptions[0].value)
const balanceRaw = ref(null)
const balanceLoading = ref(true)
const balanceError = ref(false)
const balanceInfo = computed(() => formatBalance(balanceRaw.value, balanceYear.value))

async function fetchBalance() {
  balanceLoading.value = true
  balanceError.value = false
  try {
    const res = await getLeaveBalance(balanceYear.value)
    balanceRaw.value = res?.data ?? null
  } catch {
    // 余额拉失败不阻塞列表：卡片位置给「点击重试」
    balanceError.value = true
    balanceRaw.value = null
  } finally {
    balanceLoading.value = false
  }
}

onMounted(fetchBalance)

/**
 * 入口 B（`73`）：小表单 → 生成 `leave.apply` 方案 → 同一个抽屉里授权/执行/撤回。
 * 这里只生成方案，**不直接建单**：建单必须经过抽屉里的授权 + 执行。
 */
const aiVisible = ref(false)
const aiLoading = ref(false)
const aiFormRef = ref(null)
const aiForm = reactive({ leaveType: 'annual', startDate: '', endDate: '', reason: '' })

const aiRules = {
  leaveType: [{ required: true, message: '请选择类型', trigger: 'change' }],
  startDate: [{ required: true, message: '请选择开始日期', trigger: 'change' }],
  endDate: [{ required: true, message: '请选择结束日期', trigger: 'change' }],
  reason: [{ required: true, message: '请填写理由', trigger: 'blur' }],
}

// 后端 `leave.apply` 只接这四种（`72` §5.5），下拉不要给更多
const aiLeaveTypes = [
  { value: 'annual', label: '年假' },
  { value: 'sick', label: '病假' },
  { value: 'personal', label: '事假' },
  { value: 'marriage', label: '婚假' },
]

const planVisible = ref(false)
const planId = ref('')

function openAiForm() {
  Object.assign(aiForm, { leaveType: 'annual', startDate: '', endDate: '', reason: '' })
  aiVisible.value = true
}

async function submitAiPlan() {
  const valid = await aiFormRef.value?.validate().catch(() => false)
  if (!valid) return
  aiLoading.value = true
  try {
    const res = await createActPlan({ actionType: 'leave.apply', params: { ...aiForm } })
    const id = res?.data?.planId
    if (!id) { ElMessage.warning('没拿到方案，请重试'); return }
    planId.value = id
    aiVisible.value = false
    planVisible.value = true
  } catch {
    /* 拦截器已提示（日期/天数/材料校验） */
  } finally {
    aiLoading.value = false
  }
}
</script>

<template>
  <div class="my-leaves">
    <el-card class="balance-card" shadow="never">
      <div class="balance-head">
        <span class="balance-title">年假余额</span>
        <el-select
          v-model="balanceYear"
          class="balance-year"
          size="small"
          aria-label="年假余额年份"
          @change="fetchBalance"
        >
          <el-option v-for="opt in yearOptions" :key="opt.value" :label="opt.label" :value="opt.value" />
        </el-select>
      </div>
      <div class="balance-body">
        <span v-if="balanceLoading" class="balance-muted">余额加载中…</span>
        <el-button v-else-if="balanceError" link type="primary" @click="fetchBalance">
          余额加载失败，点击重试
        </el-button>
        <template v-else-if="balanceInfo.empty">
          <span class="balance-empty">{{ balanceInfo.text }}</span>
          <span class="balance-note">入职满一年后自动生成</span>
        </template>
        <template v-else>
          <span class="balance-value">剩余 <span class="balance-num">{{ balanceInfo.remaining }}</span> 天</span>
          <span class="balance-sub">{{ balanceInfo.text }}</span>
        </template>
      </div>
    </el-card>

    <ProTable
      title="我的请假"
      :columns="columns" :data="data" :loading="loading"
      :pagination="pagination"
      :show-search="false" :show-add="false"
      :show-edit="false" :show-delete="false"
      :actions-width="190"
      class="my-leaves-table"
      @size-change="handleSizeChange"
      @page-change="handlePageChange"
      @row-click="openDetail"
    >
      <template #card-header-extra>
        <el-button type="primary" plain @click="openAiForm">让 AI 提交请假</el-button>
      </template>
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
  </div>

  <LeaveDetailDrawer v-model="drawerVisible" :leave-id="drawerRow?.id || ''" :row="drawerRow" />

  <el-dialog v-model="aiVisible" title="让 AI 提交请假" width="min(92vw, 480px)">
    <div class="ai-tip">AI 只出方案，不直接建单；下一步在方案里授权后才会执行。</div>
    <el-form ref="aiFormRef" :model="aiForm" :rules="aiRules" label-width="76px">
      <el-form-item label="类型" prop="leaveType">
        <el-select v-model="aiForm.leaveType" style="width: 100%">
          <el-option v-for="opt in aiLeaveTypes" :key="opt.value" :label="opt.label" :value="opt.value" />
        </el-select>
      </el-form-item>
      <el-form-item label="开始日期" prop="startDate">
        <el-date-picker v-model="aiForm.startDate" type="date" style="width: 100%" value-format="YYYY-MM-DD" />
      </el-form-item>
      <el-form-item label="结束日期" prop="endDate">
        <el-date-picker v-model="aiForm.endDate" type="date" style="width: 100%" value-format="YYYY-MM-DD" />
      </el-form-item>
      <el-form-item label="理由" prop="reason">
        <el-input v-model="aiForm.reason" type="textarea" :rows="3" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="aiVisible = false">取消</el-button>
      <el-button type="primary" :loading="aiLoading" @click="submitAiPlan">生成方案</el-button>
    </template>
  </el-dialog>

  <ActPlanDrawer v-model="planVisible" :plan-id="planId" @changed="fetchRecords" />
</template>

<style scoped>
.ai-tip { margin-bottom: 12px; font-size: 12px; color: #909399; line-height: 1.5; }

/* 年假余额卡片（`84`）：375px 下单列、不溢出 */
.balance-card { margin-bottom: 16px; }
.balance-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.balance-title { font-size: 13px; color: #909399; }
.balance-year { width: 150px; }
.balance-body {
  display: flex; align-items: baseline; flex-wrap: wrap;
  gap: 12px; margin-top: 6px; min-width: 0;
}
.balance-value { font-size: 14px; color: #606266; }
.balance-num { font-size: 30px; font-weight: 600; color: #303133; line-height: 1.2; }
.balance-sub, .balance-note, .balance-muted { font-size: 12px; color: #909399; }
.balance-empty { font-size: 15px; color: #606266; }

@media (max-width: 767px) {
  .balance-head { flex-wrap: wrap; }
  .balance-year { width: 100%; }
  .balance-body { gap: 6px; }
  .balance-num { font-size: 26px; }
}
</style>
