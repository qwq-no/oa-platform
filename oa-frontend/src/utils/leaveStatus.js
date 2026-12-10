/**
 * 请假状态 / 类型 / 审批进度的纯展示口径。
 *
 * 抽成常量表的原因：`cancelled` 以前落进 MyLeaves 的 else 分支显示成「已拒绝」，
 * 两处页面各抄一份映射时没人发现。文案只在这里改一次，配套 `leaveStatus.test.js`。
 */

export const LEAVE_TYPE_TEXT = {
  annual: '年假',
  sick: '病假',
  personal: '事假',
  marriage: '婚假',
  maternity: '产假',
  bereavement: '丧假',
  other: '其他',
}

/** 五态：pending / approved / rejected / cancelled / closed */
export const LEAVE_STATUS_TEXT = {
  pending: '待审批',
  approved: '已通过',
  rejected: '已拒绝',
  cancelled: '已撤回',
  closed: '已关闭',
}

/** el-tag 的 type；cancelled / closed 都是灰色 */
export const LEAVE_STATUS_TAG = {
  pending: 'warning',
  approved: 'success',
  rejected: 'danger',
  cancelled: 'info',
  closed: 'info',
}

export function leaveTypeText(type) {
  return LEAVE_TYPE_TEXT[type] || type || '-'
}

export function statusText(status) {
  return LEAVE_STATUS_TEXT[status] || status || '-'
}

export function statusTagType(status) {
  return LEAVE_STATUS_TAG[status] || 'info'
}

/** 审批链里的五态：waiting / pending / approved / rejected / cancelled */
export const CHAIN_DECISION_TEXT = {
  waiting: '未开始',
  pending: '审批中',
  approved: '已通过',
  rejected: '已拒绝',
  cancelled: '已跳过',
}

export const CHAIN_DECISION_TAG = {
  waiting: 'info',
  pending: 'primary',
  approved: 'success',
  rejected: 'danger',
  cancelled: 'info',
}

export function decisionText(decision) {
  return CHAIN_DECISION_TEXT[decision] || decision || '-'
}

export function decisionTagType(decision) {
  return CHAIN_DECISION_TAG[decision] || 'info'
}

function chainOf(row) {
  return Array.isArray(row?.chain) ? row.chain : []
}

/** 历史单：`chain_json IS NULL` 回来的就是 `chain=[]` + `totalLevels=1` + `currentLabel=null` */
export function isHistoricalLeave(row) {
  return chainOf(row).length === 0
}

/**
 * 列表「审批进度」列：
 * - 待审批且多级 → `第 1/2 级 · 部门负责人`
 * - 待审批且单级（新单 1 级）→ `部门负责人`
 * - 已办结且多级 → `2 级已完结`
 * - 历史单 → `-`
 */
export function progressText(row) {
  if (!row) return '-'
  const total = Number(row.totalLevels) || 1
  const level = Number(row.currentLevel) || 1
  const label = row.currentLabel || ''
  if (row.status === 'pending') {
    if (!label) return '-'
    return total > 1 ? `第 ${level}/${total} 级 · ${label}` : label
  }
  if (isHistoricalLeave(row) || total <= 1) return '-'
  return `${total} 级已完结`
}

/**
 * 审批弹窗里那句「本次为第 x/y 级…」。
 * 下一级的 label 从 `chain` 里取（`60` 已按级快照，前端不自己算人）。
 */
export function approvalHint(row) {
  const total = Number(row?.totalLevels) || 1
  const level = Number(row?.currentLevel) || 1
  if (total <= 1) {
    return `本次为第 ${level}/${total} 级，批完后该单即为已通过。`
  }
  if (level < total) {
    const next = chainOf(row).find((step) => Number(step.level) === level + 1)
    const nextLabel = next?.label || `第 ${level + 1} 级`
    return `本次为第 ${level}/${total} 级，批完后流转至「${nextLabel}」。`
  }
  return `本次为第 ${level}/${total} 级，批完后该单即为已通过。`
}

/**
 * 「审批人」列 / 详情里的审批人。
 * `pending` 时后端本来就不填 `approverName`（还没人批），属预期，显示「待审批」；
 * 其它状态为空才是数据缺失，给 `-`。不在前端拼审批人姓名（`70` 边界）。
 */
export function approverText(row) {
  if (!row) return '-'
  if (row.approverName) return row.approverName
  return row.status === 'pending' ? '待审批' : '-'
}
