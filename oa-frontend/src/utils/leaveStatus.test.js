import { describe, expect, it } from 'vitest'
import {
  approvalHint, approverText, decisionText, decisionTagType, isHistoricalLeave,
  leaveTypeText, progressText, statusTagType, statusText,
} from './leaveStatus'

const twoLevel = {
  status: 'pending', currentLevel: 1, totalLevels: 2, currentLabel: '部门负责人',
  chain: [
    { level: 1, label: '部门负责人', decision: 'pending', decidedByName: null },
    { level: 2, label: '上级部门负责人', decision: 'waiting', decidedByName: null },
  ],
}

const oneLevel = {
  status: 'pending', currentLevel: 1, totalLevels: 1, currentLabel: '部门负责人',
  chain: [{ level: 1, label: '部门负责人', decision: 'pending' }],
}

const history = { status: 'pending', currentLevel: 1, totalLevels: 1, currentLabel: null, chain: [] }

describe('请假状态文案（cancelled 回归）', () => {
  it('撤回单显示「已撤回」，不再是「已拒绝」', () => {
    expect(statusText('cancelled')).toBe('已撤回')
  })

  it('撤回 / 关闭都是灰色 info 标签', () => {
    expect(statusTagType('cancelled')).toBe('info')
    expect(statusTagType('closed')).toBe('info')
    expect(statusTagType('approved')).toBe('success')
    expect(statusTagType('rejected')).toBe('danger')
  })

  it('未知状态原样透出，空值给占位符', () => {
    expect(statusText('unknown_x')).toBe('unknown_x')
    expect(statusText(null)).toBe('-')
    expect(statusText('closed')).toBe('已关闭')
  })

  it('假别与链条状态文案', () => {
    expect(leaveTypeText('annual')).toBe('年假')
    expect(leaveTypeText('other')).toBe('其他')
    expect(decisionText('waiting')).toBe('未开始')
    expect(decisionText('cancelled')).toBe('已跳过')
    expect(decisionTagType('pending')).toBe('primary')
  })
})

describe('列表「审批进度」列', () => {
  it('多级待审批 → 第 x/y 级 · 当前级', () => {
    expect(progressText(twoLevel)).toBe('第 1/2 级 · 部门负责人')
  })

  it('单级新单 → 只显示当前级', () => {
    expect(progressText(oneLevel)).toBe('部门负责人')
  })

  it('多级已办结 → 「N 级已完结」', () => {
    expect(progressText({ ...twoLevel, status: 'approved', currentLevel: 2 })).toBe('2 级已完结')
    expect(progressText({ ...twoLevel, status: 'cancelled' })).toBe('2 级已完结')
  })

  it('历史单（chain 为空）→ 占位符，不能崩', () => {
    expect(isHistoricalLeave(history)).toBe(true)
    expect(progressText(history)).toBe('-')
    expect(progressText({ ...history, status: 'approved' })).toBe('-')
    expect(progressText(null)).toBe('-')
  })
})

describe('审批弹窗「本次为第 x/y 级」', () => {
  it('中间级提示流转到下一级', () => {
    expect(approvalHint(twoLevel)).toBe('本次为第 1/2 级，批完后流转至「上级部门负责人」。')
  })

  it('最后一级提示即为已通过', () => {
    expect(approvalHint({ ...twoLevel, currentLevel: 2 })).toBe('本次为第 2/2 级，批完后该单即为已通过。')
  })

  it('单级 / 历史单也给出级次文案', () => {
    expect(approvalHint(oneLevel)).toBe('本次为第 1/1 级，批完后该单即为已通过。')
    expect(approvalHint(history)).toBe('本次为第 1/1 级，批完后该单即为已通过。')
  })

  it('chain 里查不到下一级时用级次兜底', () => {
    expect(approvalHint({ status: 'pending', currentLevel: 1, totalLevels: 3, chain: [] }))
      .toBe('本次为第 1/3 级，批完后流转至「第 2 级」。')
  })
})

describe('审批人列文案（B69 真名 + pending 兜底）', () => {
  it('后端给了真名就用真名', () => {
    expect(approverText({ status: 'approved', approverName: '孙丽华' })).toBe('孙丽华')
  })

  it('待审批且没有审批人 → 「待审批」，不是 `-`', () => {
    expect(approverText({ status: 'pending', approverName: null })).toBe('待审批')
  })

  it('其它状态为空才是 `-`，空行不崩', () => {
    expect(approverText({ status: 'cancelled', approverName: null })).toBe('-')
    expect(approverText(null)).toBe('-')
  })
})
