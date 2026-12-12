<script setup>
import { ref, reactive, computed, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { applyLeave, getLeaveBalance } from '@/api/business/leave'
import { formatBalance, leaveDays, overBalance, yearOf } from '@/utils/leaveBalance'

const dialogLoading = ref(false)
const formRef = ref(null)

const leaveForm = reactive({
  leaveType: 'annual', startDate: '', endDate: '', reason: '',
})

const leaveRules = {
  leaveType: [{ required: true, message: '请选择类型', trigger: 'change' }],
  startDate: [{ required: true, message: '请选择开始日期', trigger: 'change' }],
  endDate: [{ required: true, message: '请选择结束日期', trigger: 'change' }],
  reason: [{ required: true, message: '请填写理由', trigger: 'blur' }],
}

const leaveTypeMap = {
  annual: '年假', sick: '病假', personal: '事假', marriage: '婚假',
  maternity: '产假', bereavement: '丧假', other: '其他',
}

/**
 * 年假余额提示（`84`）：只提示、不拦提交，后端仍然权威（`84` §三）。
 * 天数按起止日期含首尾预览，仅用于和 `remainingDays` 比大小，不参与额度计算。
 */
const isAnnual = computed(() => leaveForm.leaveType === 'annual')
const days = computed(() => leaveDays(leaveForm.startDate, leaveForm.endDate))
const balanceYear = computed(() => yearOf(leaveForm.startDate))
const balanceRaw = ref(null)
const balanceLoading = ref(false)
const balanceError = ref(false)
const balanceInfo = computed(() => formatBalance(balanceRaw.value, balanceYear.value))
const over = computed(() => isAnnual.value && overBalance(days.value, balanceRaw.value, balanceYear.value))

async function fetchBalance() {
  if (!isAnnual.value) {
    balanceRaw.value = null
    balanceError.value = false
    balanceLoading.value = false
    return
  }
  balanceLoading.value = true
  balanceError.value = false
  try {
    const res = await getLeaveBalance(balanceYear.value)
    balanceRaw.value = res?.data ?? null
  } catch {
    balanceError.value = true
    balanceRaw.value = null
  } finally {
    balanceLoading.value = false
  }
}

// 切假别、换年份都要重新取（同一年内改日期不重复打接口）
watch([isAnnual, balanceYear], fetchBalance, { immediate: true })

async function handleSubmit() {
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return

  dialogLoading.value = true
  try {
    await applyLeave(leaveForm)
    ElMessage.success('申请已提交')
    Object.assign(leaveForm, { leaveType: 'annual', startDate: '', endDate: '', reason: '' })
  } catch { /* handled */ } finally { dialogLoading.value = false }
}
</script>

<template>
  <div>
    <el-card header="申请请假">
      <el-form ref="formRef" :model="leaveForm" :rules="leaveRules" label-width="80px" style="max-width: 500px">
        <el-form-item label="类型" prop="leaveType">
          <el-select v-model="leaveForm.leaveType" style="width: 100%">
            <el-option v-for="(label, key) in leaveTypeMap" :key="key" :label="label" :value="key" />
          </el-select>
        </el-form-item>
        <el-form-item label="开始日期" prop="startDate">
          <el-date-picker v-model="leaveForm.startDate" type="date" style="width: 100%" value-format="YYYY-MM-DD" />
        </el-form-item>
        <el-form-item label="结束日期" prop="endDate">
          <el-date-picker v-model="leaveForm.endDate" type="date" style="width: 100%" value-format="YYYY-MM-DD" />
        </el-form-item>
        <el-form-item label="天数">
          <span class="days-text">{{ days > 0 ? `共 ${days} 天` : '-' }}</span>
        </el-form-item>
        <el-form-item v-if="isAnnual" label="年假余额">
          <div class="balance-block">
            <div class="balance-line">
              <span v-if="balanceLoading" class="balance-muted">余额加载中…</span>
              <span v-else-if="balanceError" class="balance-muted">余额加载失败，不影响提交</span>
              <span v-else-if="balanceInfo.empty" class="balance-muted">{{ balanceInfo.text }}（入职满一年后自动生成）</span>
              <span v-else>本年剩余 {{ balanceInfo.remaining }} 天</span>
            </div>
            <div v-if="over" class="over-tip">已超出剩余额度，提交会被拒绝</div>
          </div>
        </el-form-item>
        <el-form-item label="理由" prop="reason">
          <el-input v-model="leaveForm.reason" type="textarea" :rows="3" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="dialogLoading" @click="handleSubmit">提交申请</el-button>
        </el-form-item>
      </el-form>
    </el-card>
  </div>
</template>

<style scoped>
.days-text { font-size: 13px; color: #606266; }
.balance-block { display: flex; flex-direction: column; gap: 4px; }
.balance-line { font-size: 13px; color: #606266; line-height: 1.5; }
.balance-muted { font-size: 12px; color: #909399; }
.over-tip { font-size: 12px; color: #e6a23c; line-height: 1.5; }
</style>
