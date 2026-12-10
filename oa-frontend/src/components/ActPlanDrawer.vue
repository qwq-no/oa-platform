<script setup>
import { computed, reactive, ref, watch, onUnmounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  authorizeActPlan, compensateActAction, executeActPlan, getActPlan, patchActSteps,
} from '@/api/business/agent'
import {
  buildStepPatches, canEditStep, countdownText, defaultComment, executedSummary,
  isPlanExpired, needsHumanLabel, needsHumanStepNo, planDeadline, planStatusTagType,
  planStatusText, sourceOpenByDefault, stepDecision, stepEditError, stepStatusTagType,
  stepStatusText, stopText,
} from '@/utils/actPlan'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  planId: { type: String, default: '' },
})
const emit = defineEmits(['update:modelValue', 'changed'])

const router = useRouter()

// 375 下占 92% 宽（项目既有抽屉约定），桌面 560px
const mq = window.matchMedia('(max-width: 767px)')
const isNarrow = ref(mq.matches)
function onNarrowChange(e) { isNarrow.value = e.matches }
mq.addEventListener('change', onNarrowChange)
onUnmounted(() => mq.removeEventListener('change', onNarrowChange))
const drawerSize = computed(() => (isNarrow.value ? '92%' : '560px'))

const plan = ref(null)
const loading = ref(false)
const busy = ref(false)
const confirmText = ref('')
const now = ref(Date.now())
// execute 的返回是 `{planId,status,executed,stoppedAt,needsHuman}`，不含 steps；
// `stoppedAt` 只在那次返回里，GET 方案时没有，所以留一份给结果区
const lastRun = ref(null)
const expanded = reactive({})
const edits = reactive({})

let ticker = null
function startTicker() {
  stopTicker()
  now.value = Date.now()
  ticker = setInterval(() => { now.value = Date.now() }, 1000)
}
function stopTicker() {
  if (ticker) clearInterval(ticker)
  ticker = null
}
onUnmounted(stopTicker)

const steps = computed(() => plan.value?.steps || [])
const deadline = computed(() => planDeadline(plan.value))
const expired = computed(() => isPlanExpired(plan.value, now.value))
const counting = computed(() => !!plan.value && ['proposed', 'authorized'].includes(plan.value.status))
const countdown = computed(() => countdownText(deadline.value, now.value))
const needsConfirm = computed(() => !!plan.value?.requireConfirm)
const status = computed(() => plan.value?.status || '')
const canEdit = computed(() => status.value === 'proposed' && !expired.value)
const resultSummary = computed(() => executedSummary(plan.value))
const stop = computed(() => stopText(lastRun.value) || stopText(plan.value))
const needsHuman = computed(() => (plan.value?.needsHuman || []).map((item, i) => ({
  no: needsHumanStepNo(item) || i + 1,
  text: needsHumanLabel(item, plan.value?.steps),
})))

/** 原文展开状态：默认按「驳回/转人工展开、通过折叠」，用户点过以后以本地状态为准。 */
function isOpen(step) {
  const key = step.no
  return key in expanded ? expanded[key] : sourceOpenByDefault(step)
}
function toggle(step) {
  expanded[step.no] = !isOpen(step)
}

/** 每步的编辑草稿：原因默认填后端 `rationale`（原样），判定默认取 `preview.decision`。 */
function editOf(step) {
  if (!edits[step.no]) {
    const d = stepDecision(step)
    edits[step.no] = {
      decision: d === 'approve' || d === 'reject' ? d : '',
      comment: defaultComment(step),
    }
  }
  return edits[step.no]
}

function resetEdits() {
  Object.keys(edits).forEach((k) => { delete edits[k] })
  Object.keys(expanded).forEach((k) => { delete expanded[k] })
  confirmText.value = ''
  lastRun.value = null
}

async function load() {
  if (!props.planId) return
  loading.value = true
  try {
    const res = await getActPlan(props.planId)
    plan.value = res?.data || null
  } catch {
    /* 拦截器已提示 */
  } finally {
    loading.value = false
  }
}

watch(
  () => [props.modelValue, props.planId],
  ([visible]) => {
    if (!visible) { stopTicker(); return }
    resetEdits()
    startTicker()
    load()
  },
  { immediate: true },
)

/** 授权 + 执行（「确认并执行」/「继续执行」同一个出口）；不做乐观更新，跑完重新 GET。 */
async function handleRun() {
  if (!plan.value || expired.value) return
  if (needsConfirm.value && confirmText.value.trim() !== '确认') {
    // 与后端一致：含「通过」的方案必须手输确认二字，前端不替用户放行
    ElMessage.warning('请先输入「确认」二字')
    return
  }
  busy.value = true
  try {
    const auth = await authorizeActPlan(props.planId, needsConfirm.value ? '确认' : '')
    const token = auth?.data?.authorizeToken
    if (!token) {
      ElMessage.warning('未拿到授权令牌，请重新授权')
      return
    }
    const res = await executeActPlan(props.planId, token)
    lastRun.value = res?.data || null
    await load()
    emit('changed')
    ElMessage.success('已执行，见下方结果')
  } catch {
    /* 失败原因由拦截器弹出（含 stoppedAt 场景） */
  } finally {
    busy.value = false
  }
}

/** 页面直改：PATCH 只传 stepNo / params / rationale，用后端返回的 revision 刷新版本号。 */
async function saveStep(step) {
  const edit = editOf(step)
  const err = stepEditError(edit.decision, edit.comment)
  if (err) { ElMessage.warning(err); return }
  busy.value = true
  try {
    // PATCH 的 steps 是整份方案：只传一步会把其它步裁掉（`72` 报告 §5.1 的写法与实现不符）
    await patchActSteps(props.planId, buildStepPatches(plan.value.steps, step.no, edit.decision, edit.comment))
    delete edits[step.no]
    await load()
    ElMessage.success(`已修改，当前为第 ${plan.value?.revision} 版`)
    emit('changed')
  } catch {
    /* 拦截器已提示 */
  } finally {
    busy.value = false
  }
}

/** 撤回：只对 `leave.apply` 的已执行步展示；后端对审批动作会直接拒绝。 */
async function compensate(step) {
  try {
    await ElMessageBox.confirm('撤回后该请假单会变为「已撤回」，无法恢复。', '撤回这一步', {
      type: 'warning',
    })
  } catch {
    return
  }
  busy.value = true
  try {
    await compensateActAction(step.actionId)
    await load()
    emit('changed')
    ElMessage.success('已撤回')
  } catch {
    /* 拦截器已提示 */
  } finally {
    busy.value = false
  }
}

function goApproval() {
  emit('update:modelValue', false)
  router.push('/leave/approval')
}
</script>

<template>
  <el-drawer
    :model-value="modelValue"
    :size="drawerSize"
    title="AI 执行方案"
    class="act-plan-drawer"
    @update:model-value="(v) => emit('update:modelValue', v)"
  >
    <div v-loading="loading" class="act-plan">
      <template v-if="plan">
        <div class="act-head">
          <div class="act-goal">{{ plan.goal }}</div>
          <div class="act-head-meta">
            <el-tag :type="planStatusTagType(plan.status)" size="small">{{ planStatusText(plan.status) }}</el-tag>
            <span class="act-rev">第 {{ plan.revision }} 版</span>
            <span v-if="counting" class="act-countdown" :class="{ 'is-over': expired }">
              {{ expired ? '倒计时已到点' : `剩余 ${countdown}` }}
            </span>
          </div>
          <div v-if="plan.extra?.reasonPolicy" class="act-policy">{{ plan.extra.reasonPolicy }}</div>
        </div>

        <div class="act-steps">
          <div v-for="step in steps" :key="step.no" class="act-step">
            <div class="act-step-head">
              <span class="act-step-no">第 {{ step.no }} 步</span>
              <span class="act-step-summary">{{ step.summary }}</span>
              <el-tag
                :type="stepStatusTagType(step.status)"
                size="small"
                :effect="step.status === 'needs_human' ? 'dark' : 'light'"
                class="act-step-tag"
              >{{ stepStatusText(step.status) }}</el-tag>
            </div>

            <div class="act-rationale">原因：{{ step.rationale }}</div>

            <div class="act-source">
              <el-button link type="primary" size="small" @click="toggle(step)">
                {{ isOpen(step) ? '收起原文' : '查看原文' }}
              </el-button>
              <div v-show="isOpen(step)" class="act-source-body">
                <div class="act-label">请假理由（原文）</div>
                <div class="act-reason">{{ step.source?.reason || '-' }}</div>
                <ul v-if="(step.source?.facts || []).length" class="act-facts">
                  <li v-for="(fact, i) in step.source.facts" :key="i">{{ fact }}</li>
                </ul>
              </div>
            </div>

            <!-- needs_human 的 error 是「转人工的原因」，不是失败；只在真失败时标红 -->
            <div v-if="step.status === 'failed' && step.error" class="act-error">失败原因：{{ step.error }}</div>

            <div v-if="canEdit && canEditStep(step)" class="act-edit">
              <el-radio-group v-model="editOf(step).decision" size="small" class="act-radio">
                <el-radio-button value="approve">通过</el-radio-button>
                <el-radio-button value="reject">驳回</el-radio-button>
              </el-radio-group>
              <el-input
                v-model="editOf(step).comment"
                type="textarea"
                :rows="2"
                size="small"
                placeholder="原因（会写进审批意见）"
              />
              <div class="act-edit-foot">
                <span v-if="step.status === 'needs_human'" class="act-hint">当前是转人工，选通过/驳回即由你决定</span>
                <span v-else-if="editOf(step).decision !== stepDecision(step)" class="act-hint">改判后由你担责</span>
                <el-button
                  size="small"
                  type="primary"
                  plain
                  :disabled="busy || !!stepEditError(editOf(step).decision, editOf(step).comment)"
                  @click="saveStep(step)"
                >保存这一步</el-button>
              </div>
            </div>

            <div v-if="step.status === 'executed' && step.actionType === 'leave.apply'" class="act-step-foot">
              <el-button size="small" type="warning" :disabled="busy" @click="compensate(step)">撤回</el-button>
            </div>
          </div>
        </div>

        <div v-if="!loading && (status === 'done' || status === 'running' || lastRun)" class="act-result">
          <div class="act-result-title">执行结果 · {{ resultSummary }}</div>
          <div v-if="stop" class="act-stop">{{ stop }}</div>
          <ul v-if="needsHuman.length" class="act-needs-human">
            <li v-for="item in needsHuman" :key="item.no">
              第 {{ item.no }} 步转人工，未处理：{{ item.text }}
            </li>
          </ul>
          <el-button v-if="needsHuman.length" link type="primary" size="small" @click="goApproval">
            去审批页处理
          </el-button>
        </div>

        <div v-if="expired && counting && !loading" class="act-expired">
          方案已过期，请重新生成
        </div>

        <div class="act-actions">
          <template v-if="status === 'proposed'">
            <el-input
              v-if="needsConfirm"
              v-model="confirmText"
              size="small"
              class="act-confirm-input"
              placeholder="请输入「确认」二字"
            />
            <el-button
              type="primary"
              :loading="busy"
              :disabled="expired"
              @click="handleRun"
            >{{ needsConfirm ? '确认并执行' : '授权并执行' }}</el-button>
          </template>
          <el-button
            v-else-if="status === 'authorized'"
            type="primary"
            :loading="busy"
            :disabled="expired"
            @click="handleRun"
          >继续执行</el-button>
          <el-button @click="emit('update:modelValue', false)">关闭</el-button>
        </div>
      </template>
    </div>
  </el-drawer>
</template>

<style scoped>
.act-plan { min-height: 120px; }
.act-head { margin-bottom: 14px; }
.act-goal { font-weight: 600; font-size: 15px; line-height: 1.4; word-break: break-word; }
.act-head-meta { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; margin-top: 6px; font-size: 12px; color: #909399; }
.act-rev { color: #606266; }
.act-countdown { color: #e6a23c; }
.act-countdown.is-over { color: #f56c6c; }
.act-policy { margin-top: 6px; font-size: 12px; color: #909399; }
.act-step { border: 1px solid #ebeef5; border-radius: 6px; padding: 10px 12px; margin-bottom: 10px; }
.act-step-head { display: flex; align-items: baseline; gap: 8px; flex-wrap: wrap; }
.act-step-no { font-size: 12px; color: #909399; }
.act-step-summary { font-size: 14px; font-weight: 500; word-break: break-word; }
.act-step-tag { margin-left: auto; }
.act-rationale { margin-top: 6px; font-size: 12px; color: #909399; line-height: 1.5; word-break: break-word; }
.act-source { margin-top: 4px; }
.act-source-body { background: #fafafa; border-radius: 4px; padding: 8px 10px; margin-top: 4px; }
.act-label { font-size: 12px; color: #909399; margin-bottom: 4px; }
.act-reason { font-size: 13px; white-space: pre-wrap; word-break: break-word; color: #303133; }
.act-facts { margin: 6px 0 0; padding-left: 18px; font-size: 12px; color: #606266; word-break: break-word; }
.act-error { margin-top: 6px; font-size: 12px; color: #f56c6c; word-break: break-word; }
.act-edit { margin-top: 8px; display: flex; flex-direction: column; gap: 6px; }
.act-radio { flex-wrap: wrap; }
.act-edit-foot { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.act-hint { font-size: 12px; color: #e6a23c; }
.act-step-foot { margin-top: 8px; }
.act-result { margin: 12px 0; padding: 10px 12px; background: #f4f7fb; border-radius: 6px; font-size: 13px; }
.act-result-title { font-weight: 500; }
.act-stop { margin-top: 6px; color: #f56c6c; }
.act-needs-human { margin: 6px 0 0; padding-left: 18px; color: #e6a23c; font-size: 12px; word-break: break-word; }
.act-expired { margin: 12px 0; padding: 8px 12px; background: #fef0f0; color: #f56c6c; font-size: 13px; border-radius: 4px; }
.act-actions { margin-top: 16px; display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.act-confirm-input { width: 180px; }
@media (max-width: 767px) {
  /* 按钮不做吸底：吸底会盖住步骤卡的编辑框，375 下滚到底点更稳 */
  .act-step { padding: 8px 10px; }
  .act-confirm-input { width: 100%; }
  .act-actions { padding-top: 4px; }
}
</style>
