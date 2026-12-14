<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Check } from '@element-plus/icons-vue'
import { applyMakeup, cancelMakeup, getMakeupCandidates, getMyMakeup } from '@/api/business/attendance'
import { useTable } from '@/composables/useTable'
import ProTable from '@/components/ProTable.vue'
import {
  canCancelMakeup, makeupApproverText, makeupStatusTag, makeupStatusText, makeupTypeText,
} from '@/utils/makeupStatus'
import { candidateDates, groupCandidates, quotaExceeded, quotaText } from '@/utils/makeupCandidate'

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

/* 可补卡清单（`90` 接口）：缺卡规则全用后端 `items`，前端只做分组与展示 */
const candLoading = ref(false)
const candError = ref(false)
const candItems = ref([])
const monthUsed = ref(0)
const monthlyLimit = ref(0)

const groups = computed(() => groupCandidates(candItems.value))
const candDateSet = computed(() => candidateDates(candItems.value))
const quotaLine = computed(() => quotaText(monthUsed.value, monthlyLimit.value))
const quotaOver = computed(() => quotaExceeded(monthUsed.value, monthlyLimit.value))
/** 清单空/加载失败/额度用完时整块禁用（日期、类型、提交） */
const noCandidate = computed(() => !candLoading.value && !candError.value && groups.value.length === 0)
const blocked = computed(() => candLoading.value || candError.value || noCandidate.value)
const pickedKey = computed(() => (form.checkDate ? `${form.checkDate}#${form.checkType}` : ''))

async function loadCandidates() {
  candLoading.value = true
  candError.value = false
  try {
    const res = await getMakeupCandidates()
    candItems.value = res.data?.items || []
    monthUsed.value = Number(res.data?.monthUsed) || 0
    monthlyLimit.value = Number(res.data?.monthlyLimit) || 0
  } catch {
    // 拦截器已弹过提示条；这里只留顶部那行「点击重试」，不挡弹窗
    candItems.value = []
    candError.value = true
  } finally {
    candLoading.value = false
  }
}

/** 点一行 = 同时定下日期与卡类型，避免「日期对了卡类型忘改」 */
function pickRow(row) {
  form.checkDate = row.date
  form.checkType = row.checkType
  formRef.value?.clearValidate(['checkDate', 'checkType'])
}

const rules = {
  checkDate: [{ required: true, message: '请选择补卡日期', trigger: 'change' }],
  checkType: [{ required: true, message: '请选择卡类型', trigger: 'change' }],
  reason: [
    { required: true, message: '请填写补卡原因', trigger: 'blur' },
    { max: 200, message: '原因最多 200 字', trigger: 'blur' },
  ],
}

const pad2 = (n) => String(n).padStart(2, '0')
const isoOf = (date) => `${date.getFullYear()}-${pad2(date.getMonth() + 1)}-${pad2(date.getDate())}`

/**
 * 兜底手选日历：**只放开清单里出现过的日期**（`91` §二-3）。
 * 清单为空时全部禁用 —— 本来就没有可补的卡。
 */
function disabledDate(date) {
  if (!candDateSet.value.size) return true
  return !candDateSet.value.has(isoOf(date))
}

function openDialog() {
  Object.assign(form, { checkDate: '', checkType: 'check_in', reason: '' })
  formRef.value?.clearValidate()
  dialogVisible.value = true
  loadCandidates()
}

/** 手选日期后卡类型不会自动变，所以提交前先核一遍「日期 + 卡类型」是否真在清单里 */
function pickedInList() {
  return groups.value.some((g) => g.date === form.checkDate && g.rows.some((r) => r.checkType === form.checkType))
}

async function submit() {
  if (blocked.value || quotaOver.value) return
  if (!form.checkDate) {
    ElMessage.warning('请先在清单里选一条缺卡')
    return
  }
  if (!pickedInList()) {
    ElMessage.warning('所选日期与卡类型不在可补卡清单里，请从清单选择')
    return
  }
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  submitting.value = true
  try {
    await applyMakeup({ ...form })
    ElMessage.success('补卡申请已提交，等待直属上级审批')
    dialogVisible.value = false
    pagination.page = 1
    fetchRecords()
    // 刚补的那条要从清单里消失、额度 +1，所以重新拉一次（弹窗下次打开也是新的）
    loadCandidates()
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
    <div class="cand-head">
      <span class="cand-quota" :class="{ 'is-over': quotaOver }">{{ quotaLine }}</span>
      <span v-if="quotaOver" class="cand-over-tip">本月补卡次数已用完</span>
    </div>

    <div
      v-if="candError"
      class="cand-error"
      role="button"
      tabindex="0"
      @click="loadCandidates"
      @keydown.enter="loadCandidates"
    >
      清单加载失败，点击重试
    </div>
    <div v-else v-loading="candLoading" class="cand-list">
      <el-empty
        v-if="noCandidate"
        description="近 30 天没有缺卡，无需补卡"
        :image-size="60"
      />
      <div v-for="group in groups" :key="group.date" class="cand-group">
        <div class="cand-date">{{ group.date.slice(5) }} {{ group.weekday }}</div>
        <div class="cand-rows">
          <button
            v-for="row in group.rows"
            :key="`${row.date}#${row.checkType}`"
            type="button"
            class="cand-row"
            :class="{ 'is-active': pickedKey === `${row.date}#${row.checkType}` }"
            :aria-pressed="pickedKey === `${row.date}#${row.checkType}`"
            @click="pickRow(row)"
          >
            <span class="cand-row-main">{{ row.date.slice(5) }} {{ group.weekday }} · {{ row.label || makeupTypeText(row.checkType) }}</span>
            <span v-if="row.timeConfigLabel" class="cand-row-hint">{{ row.timeConfigLabel }}</span>
            <el-icon v-if="pickedKey === `${row.date}#${row.checkType}`" class="cand-row-check"><Check /></el-icon>
          </button>
        </div>
      </div>
    </div>

    <el-form ref="formRef" :model="form" :rules="rules" label-width="84px" class="cand-form">
      <el-form-item label="原因" prop="reason">
        <el-input
          v-model="form.reason" type="textarea" :rows="3" maxlength="200"
          show-word-limit placeholder="比如：当天忘记打卡"
        />
      </el-form-item>
      <el-collapse class="cand-fallback">
        <el-collapse-item title="手选日期（清单里找不到时用）" name="manual">
          <el-form-item label="补卡日期" prop="checkDate">
            <el-date-picker
              v-model="form.checkDate" type="date" placeholder="只能选有缺卡的日期"
              style="width: 100%" value-format="YYYY-MM-DD"
              :disabled="blocked" :disabled-date="disabledDate"
            />
          </el-form-item>
          <el-form-item label="卡类型" prop="checkType">
            <el-radio-group v-model="form.checkType" :disabled="blocked">
              <el-radio value="check_in">上班卡</el-radio>
              <el-radio value="check_out">下班卡</el-radio>
            </el-radio-group>
          </el-form-item>
        </el-collapse-item>
      </el-collapse>
    </el-form>

    <template #footer>
      <el-button @click="dialogVisible = false">取消</el-button>
      <el-button
        type="primary" :loading="submitting"
        :disabled="blocked || quotaOver"
        @click="submit"
      >
        提交
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.no-action { color: #c0c4cc; }

.cand-head {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
  font-size: 13px;
  color: #606266;
}
.cand-quota.is-over { color: #f56c6c; }
.cand-over-tip { color: #f56c6c; }

.cand-error {
  padding: 10px 12px;
  margin-bottom: 10px;
  font-size: 13px;
  color: #f56c6c;
  background: #fef0f0;
  border-radius: 6px;
  cursor: pointer;
}

.cand-list {
  max-height: 260px;
  min-height: 72px;
  overflow-y: auto;
  padding-right: 2px;
}

.cand-group + .cand-group { margin-top: 10px; }
.cand-date {
  font-size: 12px;
  color: #909399;
  padding: 0 2px 4px;
}
.cand-rows { display: flex; flex-direction: column; gap: 6px; }

.cand-row {
  position: relative;
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 8px;
  width: 100%;
  padding: 8px 12px;
  font: inherit;
  text-align: left;
  color: #303133;
  background: #fafafa;
  border: 1px solid #ebeef5;
  border-radius: 8px;
  cursor: pointer;
  transition: border-color .15s, background-color .15s;
}
.cand-row:hover { border-color: #c6e2ff; background: #f5faff; }
.cand-row.is-active {
  color: #1f6fd0;
  background: #ecf5ff;
  border-color: #409eff;
}
.cand-row-main { font-size: 13px; }
.cand-row-hint { font-size: 12px; color: #909399; }
.cand-row-check { position: absolute; right: 8px; top: 8px; color: #409eff; }

.cand-form { margin-top: 12px; }
.cand-fallback { margin-top: 4px; }
.cand-fallback :deep(.el-collapse-item__header) { font-size: 13px; color: #606266; }

@media (max-width: 767px) {
  .cand-list { max-height: 40vh; }
}
</style>
