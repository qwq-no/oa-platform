/**
 * 通知详情里「关联业务」的展示分支（B110）。
 *
 * 通知列表本身只带 bizType / bizId，不带请假单内容：
 * - leave_approval：可展示请假摘要、跳转审批页，有权限且仍待审批时可直接同意/拒绝；
 * - leave_result：只给「查看我的请假」；
 * - 老通知（bizId 为空）或未知类型：保持原详情，不追加任何业务区。
 *
 * 这里只做纯展示判定，不替后端判断审批权限或状态是否可批；
 * 真正的权限/状态仍由后端校验。
 */
export function notificationBiz(notification, { canApprove = false, leave = null } = {}) {
  const bizId = notification?.bizId
  if (!bizId) {
    return {
      kind: 'none',
      bizId: null,
      showApproval: false,
      showApprovalLink: false,
      showMyLeave: false,
    }
  }
  if (notification?.bizType === 'leave_approval') {
    return {
      kind: 'leave_approval',
      bizId,
      showApproval: Boolean(canApprove) && leave?.status === 'pending',
      showApprovalLink: true,
      showMyLeave: false,
    }
  }
  if (notification?.bizType === 'leave_result') {
    return {
      kind: 'leave_result',
      bizId,
      showApproval: false,
      showApprovalLink: false,
      showMyLeave: true,
    }
  }
  return {
    kind: 'none',
    bizId: null,
    showApproval: false,
    showApprovalLink: false,
    showMyLeave: false,
  }
}
