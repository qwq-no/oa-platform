<script setup>
import { ref, reactive } from 'vue'
import { ElMessage } from 'element-plus'
import { applyLeave } from '@/api/business/leave'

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
