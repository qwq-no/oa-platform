/**
 * 补卡（`62` 后端 / `81` 页面）的状态、卡类型与审批意见口径。
 *
 * 抽成常量表的原因与 `leaveStatus.js` 相同：列表、审批弹窗、撤回确认三处都要用同一套文案，
 * 各抄一份时很容易把 `cancelled` 落进 else 分支。文案只在这里改一次，配套 `makeupStatus.test.js`。
 */

/** 四态：pending / approved / rejected / cancelled */
export const MAKEUP_STATUS_TEXT = {
  pending: '待审批',
  approved: '已通过',
  rejected: '已驳回',
  cancelled: '已撤回',
}

export const MAKEUP_STATUS_TAG = {
  pending: 'warning',
  approved: 'success',
  rejected: 'danger',
  cancelled: 'info',
}

/** `checkType` 与 `attendance_time_config.type` 同口径 */
export const MAKEUP_TYPE_TEXT = {
  check_in: '上班卡',
  check_out: '下班卡',
}

export function makeupStatusText(status) {
  return MAKEUP_STATUS_TEXT[status] || status || '-'
}

export function makeupStatusTag(status) {
  return MAKEUP_STATUS_TAG[status] || 'info'
}

export function makeupTypeText(type) {
  return MAKEUP_TYPE_TEXT[type] || type || '-'
}

/** 后端只允许撤回 `pending` 的单（`62` §四：`PUT /attendance/makeup/{id}/cancel` 仅 pending） */
export function canCancelMakeup(row) {
  return row?.status === 'pending'
}

/**
 * 审批人列：`pending` 时后端本来就不填 `approverName`（还没人办），显示「待审批」；
 * 其它状态为空才是数据缺失，给 `-`。不在前端拼人名（与 `70` 请假口径一致）。
 */
export function makeupApproverText(row) {
  if (!row) return '-'
  if (row.approverName) return row.approverName
  return row.status === 'pending' ? '待审批' : '-'
}

/**
 * 审批意见校验：**拒绝必填原因、同意可留空**。
 * 返回错误文案或空串，直接喂给 `ElMessageBox.prompt` 的 `inputValidator`，也可单测。
 */
export function approveCommentError(approved, comment) {
  if (!approved) return comment && String(comment).trim() ? '' : '拒绝必须填写原因'
  return ''
}
