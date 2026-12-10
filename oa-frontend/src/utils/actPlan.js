/**
 * Agent 方案卡片的纯展示/编辑口径（`73`）。
 *
 * 这里只做「翻译 + 计算」，**不生成也不改写 `rationale`**：
 * 后端给的原因原样展示；用户改判时拼的是「用户改为通过/驳回：<用户填的原因>」，
 * 属于可核对的事实描述，不是模型或前端编的理由。
 */

export const PLAN_STATUS_TEXT = {
  proposed: '待授权',
  authorized: '已授权',
  running: '执行中',
  done: '已执行',
  cancelled: '已取消',
  expired: '已过期',
}

export const PLAN_STATUS_TAG = {
  proposed: 'warning',
  authorized: 'primary',
  running: 'primary',
  done: 'success',
  cancelled: 'info',
  expired: 'info',
}

/** `needs_human` 必须与「驳回」区分：它是「转人工，未处理」，不是失败也不是拒绝。 */
export const STEP_STATUS_TEXT = {
  proposed: '待执行',
  executed: '已执行',
  needs_human: '转人工，未处理',
  failed: '失败',
  skipped: '已跳过',
  compensated: '已撤回',
}

export const STEP_STATUS_TAG = {
  proposed: 'info',
  executed: 'success',
  needs_human: 'danger',
  failed: 'danger',
  skipped: 'info',
  compensated: 'info',
}

export const DECISION_TEXT = { approve: '通过', reject: '驳回' }

export function planStatusText(status) {
  return PLAN_STATUS_TEXT[status] || status || '-'
}

export function planStatusTagType(status) {
  return PLAN_STATUS_TAG[status] || 'info'
}

export function stepStatusText(status) {
  return STEP_STATUS_TEXT[status] || status || '-'
}

export function stepStatusTagType(status) {
  return STEP_STATUS_TAG[status] || 'info'
}

/** 后端时间形如 `2026-12-10 21:40:20`（本地时间），`new Date` 直接解析不稳，先补 `T`。 */
export function parseTime(value) {
  if (!value) return null
  if (value instanceof Date) return Number.isNaN(value.getTime()) ? null : value
  const d = new Date(String(value).replace(' ', 'T'))
  return Number.isNaN(d.getTime()) ? null : d
}

/** 倒计时看哪个时间：已授权看 `authorizeExpiresAt`（5 分钟），否则看 `expiresAt`（30 分钟）。 */
export function planDeadline(plan) {
  if (!plan) return null
  return (plan.status === 'authorized' && plan.authorizeExpiresAt) || plan.expiresAt || null
}

/** 剩余毫秒；到点后返回 0（不返回负数，避免界面出现 `-00:12`）。 */
export function remainingMs(deadline, now = Date.now()) {
  const at = parseTime(deadline)
  if (!at) return 0
  return Math.max(0, at.getTime() - now)
}

/** `mm:ss`；不足 1 分钟显示 `ss 秒`，到点为「已过期」。 */
export function countdownText(deadline, now = Date.now()) {
  const at = parseTime(deadline)
  if (!at) return ''
  const ms = remainingMs(deadline, now)
  if (ms <= 0) return '已过期'
  const total = Math.ceil(ms / 1000)
  if (total < 60) return `${total} 秒`
  const m = Math.floor(total / 60)
  const s = total % 60
  return `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`
}

/**
 * 方案是否不可再操作：后端已判定 `expired`，或（待授权/已授权时）本地倒计时到点。
 * `done` / `cancelled` 不算过期，只是不用再授权。
 */
export function isPlanExpired(plan, now = Date.now()) {
  if (!plan) return false
  if (plan.status === 'expired') return true
  if (!['proposed', 'authorized'].includes(plan.status)) return false
  return remainingMs(planDeadline(plan), now) <= 0
}

/** 倒计时是否已经要显示「已过期」（只在还能操作的状态下提示）。 */
export function isCounting(plan) {
  return !!plan && ['proposed', 'authorized'].includes(plan.status)
}

/** 驳回 / 转人工的步默认展开原文；通过（`approve`）的步默认折叠。 */
export function sourceOpenByDefault(step) {
  if (!step) return false
  const decision = stepDecision(step)
  return decision === 'reject' || decision === 'needs_human'
}

/** 从 `preview.decision` 取当前判定；转人工返回 `needs_human`，取不到返回空串。 */
export function stepDecision(step) {
  if (!step) return ''
  return step.preview?.decision || step.source?.decision || ''
}

/** 只有 `approval.batch` 且还没执行的步可改（后端也会拒改已执行/已授权）。 */
export function canEditStep(step) {
  if (!step) return false
  return step.actionType === 'approval.batch' && ['proposed', 'needs_human'].includes(step.status)
}

/** 默认原因：原样用后端 `rationale`，不截断、不改写。 */
export function defaultComment(step) {
  return step?.rationale || ''
}

/**
 * 组装 `PATCH /steps` 的一步：`leaveId` 来自 `preview`，
 * 判定映射成 `approve` / `reject`，原因填 `comment`。
 */
export function buildStepPatch(step, decision, comment) {
  const text = (comment || '').trim()
  return {
    stepNo: step.no,
    params: {
      items: [{
        leaveId: step.preview?.leaveId || step.source?.leaveId,
        decision,
        comment: text,
      }],
    },
    rationale: `用户改为${DECISION_TEXT[decision] || decision}：${text}`,
  }
}

/** 编辑后校验：必须选通过/驳回，且原因不能为空（原因要落进审批意见）。 */
export function stepEditError(decision, comment) {
  if (!DECISION_TEXT[decision]) return '请选择通过或驳回'
  if (!(comment || '').trim()) return '请填写原因'
  return ''
}

/**
 * `PATCH /steps` 的 `steps` 是**整份方案**（后端按传入列表替换，只传一步会把其余步裁掉）。
 * 没改的步不带 `params`（后端保留原值）；注意不能回传 `{items:[]}`，那会被判「必须给 items」。
 */
export function buildStepPatches(steps, editedStepNo, decision, comment) {
  return (steps || []).map((step) => (step.no === editedStepNo
    ? buildStepPatch(step, decision, comment)
    : { stepNo: step.no, rationale: step.rationale || '' }))
}

/** 执行停住提示：`stoppedAt` 非空说明后面还有步没跑。 */
export function stopText(plan) {
  const n = Number(plan?.stoppedAt)
  if (!n) return ''
  return `第 ${n} 步失败，已停在 ${n}，可修正后继续`
}

/** 结果摘要：「已执行 3 步 / 共 3 步」，执行完给用户一个总账。 */
export function executedSummary(plan) {
  const steps = plan?.steps || []
  if (!steps.length) return ''
  const done = steps.filter((s) => ['executed', 'needs_human', 'compensated'].includes(s.status)).length
  return `已处理 ${done} / ${steps.length} 步`
}

/** `needsHuman[]` 实际是步号数组（如 `[1,2]`），也兼容步对象与纯字符串。 */
export function needsHumanStepNo(item) {
  if (item === null || item === undefined) return ''
  if (typeof item === 'number') return item
  if (typeof item === 'string') return ''
  return item.stepNo || item.no || ''
}

/** 转人工清单的展示文案：只给步号时回查方案里的 `summary`，查不到就写「第 N 步」。 */
export function needsHumanLabel(item, steps = []) {
  if (item === null || item === undefined) return ''
  if (typeof item === 'string') return item
  if (typeof item === 'number') {
    const step = (steps || []).find((s) => Number(s.no) === item)
    return step?.summary || `第 ${item} 步`
  }
  return item.summary || item.leaveId || ''
}
