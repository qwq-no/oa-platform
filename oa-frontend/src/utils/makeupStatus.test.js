import { describe, expect, it } from 'vitest'
import {
  approveCommentError, canCancelMakeup, makeupApproverText, makeupStatusTag,
  makeupStatusText, makeupTypeText,
} from './makeupStatus'

const pending = { status: 'pending', approverName: null }
const approved = { status: 'approved', approverName: '李子轩' }

describe('补卡状态 / 类型文案', () => {
  it('四态各有中文，撤回不会落进「已驳回」', () => {
    expect(makeupStatusText('pending')).toBe('待审批')
    expect(makeupStatusText('approved')).toBe('已通过')
    expect(makeupStatusText('rejected')).toBe('已驳回')
    expect(makeupStatusText('cancelled')).toBe('已撤回')
  })

  it('标签色：待审批黄 / 通过绿 / 驳回红 / 撤回灰', () => {
    expect(makeupStatusTag('pending')).toBe('warning')
    expect(makeupStatusTag('approved')).toBe('success')
    expect(makeupStatusTag('rejected')).toBe('danger')
    expect(makeupStatusTag('cancelled')).toBe('info')
    expect(makeupStatusTag('unknown')).toBe('info')
  })

  it('卡类型与后端 checkType 同口径，未知值原样透出', () => {
    expect(makeupTypeText('check_in')).toBe('上班卡')
    expect(makeupTypeText('check_out')).toBe('下班卡')
    expect(makeupTypeText('x')).toBe('x')
    expect(makeupTypeText(null)).toBe('-')
  })
})

describe('补卡行操作口径', () => {
  it('只有待审批可撤回', () => {
    expect(canCancelMakeup(pending)).toBe(true)
    expect(canCancelMakeup(approved)).toBe(false)
    expect(canCancelMakeup(null)).toBe(false)
  })

  it('审批人：待审批显示「待审批」，已办理显示姓名，缺数据给 -', () => {
    expect(makeupApproverText(pending)).toBe('待审批')
    expect(makeupApproverText(approved)).toBe('李子轩')
    expect(makeupApproverText({ status: 'rejected', approverName: null })).toBe('-')
    expect(makeupApproverText(null)).toBe('-')
  })
})

describe('审批意见校验（拒绝必填）', () => {
  it('拒绝时没写原因要拦', () => {
    expect(approveCommentError(false, '')).toBe('拒绝必须填写原因')
    expect(approveCommentError(false, '   ')).toBe('拒绝必须填写原因')
    expect(approveCommentError(false, null)).toBe('拒绝必须填写原因')
  })

  it('拒绝写了原因放行', () => {
    expect(approveCommentError(false, '当天确实没打卡')).toBe('')
  })

  it('同意可以不写', () => {
    expect(approveCommentError(true, '')).toBe('')
    expect(approveCommentError(true, undefined)).toBe('')
  })
})
