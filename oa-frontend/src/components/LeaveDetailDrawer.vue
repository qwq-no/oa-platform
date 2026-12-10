<script setup>
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { getLeaveDetail } from '@/api/business/leave'
import LeaveChainTimeline from './LeaveChainTimeline.vue'
import { leaveTypeText, progressText, statusTagType, statusText } from '@/utils/leaveStatus'

/**
 * 请假详情抽屉：上半是列表字段，下半是审批链时间轴。
 * 「我的请假」和「请假审批」共用同一个，避免两处各写一份轨迹渲染。
 */
const props = defineProps({
  modelValue: { type: Boolean, default: false },
  leaveId: { type: String, default: '' },
  /** 列表行，详情接口返回前先拿它垫着，避免抽屉先空白一帧 */
  row: { type: Object, default: null },
})

const emit = defineEmits(['update:modelValue'])

const mq = window.matchMedia('(max-width: 767px)')
const isNarrow = ref(mq.matches)
function onNarrowChange(e) {
  isNarrow.value = e.matches
}
onMounted(() => mq.addEventListener('change', onNarrowChange))
onUnmounted(() => mq.removeEventListener('change', onNarrowChange))

const drawerSize = computed(() => (isNarrow.value ? '92%' : '560px'))

const detail = ref(null)
const loading = ref(false)

const merged = computed(() => ({ ...(props.row || {}), ...(detail.value || {}) }))
const chain = computed(() => (Array.isArray(merged.value.chain) ? merged.value.chain : []))
const currentLevel = computed(() => Number(merged.value.currentLevel) || 1)

async function load() {
  detail.value = null
  if (!props.leaveId) return
  loading.value = true
  try {
    const res = await getLeaveDetail(props.leaveId)
    detail.value = res?.data || null
  } catch {
    /* 拦截器已提示；上半仍可用 row 渲染，时间轴落到空态 */
  } finally {
    loading.value = false
  }
}

watch(
  () => [props.modelValue, props.leaveId],
  ([visible]) => { if (visible) load() },
  { immediate: true },
)
</script>

<template>
  <el-drawer
    :model-value="modelValue"
    :size="drawerSize"
    :title="`请假详情${merged.employeeName ? ' · ' + merged.employeeName : ''}`"
    class="leave-detail-drawer"
    @update:model-value="(v) => emit('update:modelValue', v)"
  >
    <div v-loading="loading" class="leave-detail">
      <el-descriptions :column="1" border size="small">
        <el-descriptions-item v-if="merged.employeeName" label="申请人">
          {{ merged.employeeName }}
        </el-descriptions-item>
        <el-descriptions-item v-if="merged.departmentName" label="部门">
          {{ merged.departmentName }}
        </el-descriptions-item>
        <el-descriptions-item label="类型">{{ leaveTypeText(merged.leaveType) }}</el-descriptions-item>
        <el-descriptions-item label="开始日期">{{ merged.startDate || '-' }}</el-descriptions-item>
        <el-descriptions-item label="结束日期">{{ merged.endDate || '-' }}</el-descriptions-item>
        <el-descriptions-item label="天数">{{ merged.durationDays ?? '-' }}</el-descriptions-item>
        <el-descriptions-item label="状态">
          <el-tag :type="statusTagType(merged.status)" size="small">{{ statusText(merged.status) }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="审批进度">{{ progressText(merged) }}</el-descriptions-item>
        <el-descriptions-item label="审批人">{{ merged.approverName || '-' }}</el-descriptions-item>
        <el-descriptions-item label="审批意见">{{ merged.approveComment || '-' }}</el-descriptions-item>
        <el-descriptions-item label="申请时间">{{ merged.createdAt || '-' }}</el-descriptions-item>
        <el-descriptions-item label="原因">{{ merged.reason || '-' }}</el-descriptions-item>
      </el-descriptions>

      <div class="chain-title">审批链</div>
      <LeaveChainTimeline :chain="chain" :current-level="currentLevel" />
    </div>
  </el-drawer>
</template>

<style scoped>
.leave-detail {
  padding-bottom: 16px;
}
.chain-title {
  margin: 20px 0 12px;
  font-size: 14px;
  font-weight: 600;
  color: var(--el-text-color-primary, #303133);
}
@media (max-width: 767px) {
  .leave-detail :deep(.el-descriptions__label) {
    width: 84px;
    font-size: 13px;
  }
  .leave-detail :deep(.el-descriptions__content) {
    font-size: 13px;
    word-break: break-word;
  }
}
</style>
