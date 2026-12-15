import { describe, expect, it } from 'vitest'
import { assistantPlanView, assistantReplyKind } from './assistantReply'

const PLAN = {
  planId: 'plan-1',
  goal: '帮我请 3 天年假，2027-08-02 到 2027-08-04',
  status: 'proposed',
  steps: [
    {
      no: 1,
      actionType: 'leave.apply',
      status: 'proposed',
      summary: '申请 2027-08-02 到 2027-08-04 的 3 天年假',
    },
  ],
}

describe('AI 助手路由结果映射', () => {
  it('ask → ask，plan → plan，clarify → clarify', () => {
    expect(assistantReplyKind({ kind: 'ask' })).toBe('ask')
    expect(assistantReplyKind({ kind: 'plan', planId: 'plan-1', plan: PLAN })).toBe('plan')
    expect(assistantReplyKind({ kind: 'clarify', text: '没听懂要做什么' })).toBe('clarify')
  })

  it('未知/空结果或 plan 缺 planId 时回退 ask，不产生点不开的方案卡', () => {
    expect(assistantReplyKind(null)).toBe('ask')
    expect(assistantReplyKind({ kind: 'plan' })).toBe('ask')
    expect(assistantReplyKind({ kind: 'weird' })).toBe('ask')
  })
})

describe('方案卡片摘要', () => {
  it('保留 goal、步数和方案状态文案', () => {
    const view = assistantPlanView(PLAN)
    expect(view.goal).toBe(PLAN.goal)
    expect(view.description).toBe('共 1 步')
    expect(view.statusText).toBe('待授权')
    expect(view.statusTag).toBe('warning')
    expect(view.steps).toHaveLength(1)
  })

  it('每步显示 summary / actionType / 状态中文与标签色', () => {
    const [step] = assistantPlanView(PLAN).steps
    expect(step).toMatchObject({
      no: 1,
      summary: '申请 2027-08-02 到 2027-08-04 的 3 天年假',
      actionType: 'leave.apply',
      status: 'proposed',
      statusText: '待执行',
      statusTag: 'info',
    })
  })

  it('空方案不崩，goal 回退到用户原话，步骤数为 0', () => {
    const view = assistantPlanView(null, '帮我请假')
    expect(view.goal).toBe('帮我请假')
    expect(view.description).toBe('共 0 步')
    expect(view.statusText).toBe('-')
    expect(view.steps).toEqual([])
  })
})
