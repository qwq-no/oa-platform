import { describe, expect, it } from 'vitest'
import { notificationBiz } from './notificationBiz'

const approval = { bizType: 'leave_approval', bizId: 88 }
const result = { bizType: 'leave_result', bizId: 88 }

describe('通知详情关联业务分支（B110）', () => {
  it('leave_approval：有权限且仍待审批 → 可审批 + 跳转审批页', () => {
    const biz = notificationBiz(approval, {
      canApprove: true,
      leave: { status: 'pending' },
    })
    expect(biz).toEqual({
      kind: 'leave_approval',
      bizId: 88,
      showApproval: true,
      showApprovalLink: true,
      showMyLeave: false,
    })
  })

  it('leave_approval：没有 leave:approve 权限 → 不显示审批按钮，但仍有跳转链接', () => {
    const biz = notificationBiz(approval, {
      canApprove: false,
      leave: { status: 'pending' },
    })
    expect(biz.showApproval).toBe(false)
    expect(biz.showApprovalLink).toBe(true)
  })

  it('leave_approval：摘要未到 / 已处理 / 非 pending → 不显示审批按钮', () => {
    for (const leave of [null, undefined, { status: 'approved' }, { status: 'rejected' }]) {
      const biz = notificationBiz(approval, { canApprove: true, leave })
      expect(biz.showApproval).toBe(false)
      expect(biz.showApprovalLink).toBe(true)
    }
  })

  it('leave_result：只显示「查看我的请假」', () => {
    const biz = notificationBiz(result, {
      canApprove: true,
      leave: { status: 'pending' },
    })
    expect(biz).toEqual({
      kind: 'leave_result',
      bizId: 88,
      showApproval: false,
      showApprovalLink: false,
      showMyLeave: true,
    })
  })

  it('缺 bizId、null、未知 bizType：保持老详情，不显示任何业务区', () => {
    const emptyIds = [
      { bizType: 'leave_approval' },
      { bizType: 'leave_approval', bizId: null },
      { bizType: 'leave_approval', bizId: '' },
      { bizType: 'leave_result' },
      { bizType: 'leave_result', bizId: null },
      { bizType: 'something_else', bizId: 88 },
      { bizId: 88 },
      null,
      undefined,
    ]
    for (const item of emptyIds) {
      const biz = notificationBiz(item, {
        canApprove: true,
        leave: { status: 'pending' },
      })
      expect(biz).toEqual({
        kind: 'none',
        bizId: null,
        showApproval: false,
        showApprovalLink: false,
        showMyLeave: false,
      })
    }
  })

  it('bizId 原样保留，支持数字和字符串', () => {
    expect(notificationBiz({ bizType: 'leave_approval', bizId: '88' }).bizId).toBe('88')
  })
})
