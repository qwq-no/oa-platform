import { describe, expect, it } from 'vitest'
import {
  assistantPlanView, assistantQueryErrorText, assistantQueryView, assistantReplyKind,
} from './assistantReply'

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

  it('query → query（不被误判为 ask）', () => {
    expect(assistantReplyKind({ kind: 'query', refused: false, rowCount: 1 })).toBe('query')
    expect(assistantReplyKind({ kind: 'query', refused: true })).toBe('query')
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

describe('数据查询卡片视图', () => {
  const ALLOWED = {
    refused: false,
    entity: 'employee',
    entityLabel: '员工',
    answer: '本次查询范围：本部门及子部门；你的数据权限：全公司；共 9 名员工',
    scopeLabel: '全公司',
    resultScopeLabel: '本部门及子部门',
    rowCount: 9,
    truncated: false,
  }

  it('允许态：原样保留 answer，带范围/权限/条数与完成状态', () => {
    const view = assistantQueryView(ALLOWED)
    expect(view).toMatchObject({
      refused: false,
      entity: 'employee',
      entityLabel: '员工',
      metric: '',
      dateFrom: '',
      dateTo: '',
      isMetric: false,
      hasStatsRange: false,
      title: '员工数据查询',
      rowUnit: '名',
      answer: ALLOWED.answer,
      scopeLabel: '全公司',
      resultScopeLabel: '本部门及子部门',
      rowCount: 9,
      truncated: false,
      statusText: '查询完成',
      statusTag: 'success',
    })
  })

  it('拒绝态：范围受限 + 本人权限，resultScope 空值不显示', () => {
    const view = assistantQueryView({
      refused: true,
      answer: '你当前的数据范围是“本人”，无法查询本部门在职员工。',
      scopeLabel: '本人',
      resultScope: null,
      resultScopeLabel: null,
      rowCount: null,
      truncated: false,
    })
    expect(view).toMatchObject({
      refused: true,
      answer: '你当前的数据范围是“本人”，无法查询本部门在职员工。',
      scopeLabel: '本人',
      resultScopeLabel: '',
      entity: '',
      entityLabel: '',
      metric: '',
      dateFrom: '',
      dateTo: '',
      isMetric: false,
      hasStatsRange: false,
      title: '数据查询',
      rowUnit: '条',
      rowCount: 0,
      statusText: '范围受限',
      statusTag: 'warning',
    })
  })

  it('空数据：字段全部兜底，不崩', () => {
    expect(assistantQueryView(null)).toEqual({
      refused: false,
      answer: '',
      entity: '',
      entityLabel: '',
      metric: '',
      dateFrom: '',
      dateTo: '',
      isMetric: false,
      hasStatsRange: false,
      title: '数据查询',
      rowUnit: '条',
      scopeLabel: '',
      resultScopeLabel: '',
      rowCount: 0,
      truncated: false,
      statusText: '查询完成',
      statusTag: 'success',
    })
  })

  it('truncated=true 时保留截断标记', () => {
    const view = assistantQueryView({ ...ALLOWED, rowCount: 100, truncated: true })
    expect(view.truncated).toBe(true)
    expect(view.rowCount).toBe(100)
  })

  it.each([
    ['employee', '员工', '员工数据查询', '名'],
    ['attendance_record', '考勤记录', '考勤记录查询', '条'],
    ['leave_request', '请假记录', '请假记录查询', '条'],
    ['leave_balance', '假期额度', '假期额度查询', '条'],
  ])('%s 显示「%s」对应的标题与条数单位', (entity, entityLabel, title, rowUnit) => {
    const view = assistantQueryView({ ...ALLOWED, entity, entityLabel })
    expect(view).toMatchObject({ entity, entityLabel, title, rowUnit })
  })

  it.each([
    [null, null],
    ['unknown_entity', '未知实体'],
    ['toString', '原型键实体'],
  ])('缺失/未知实体 %s 回退「数据查询」并使用条', (entity, entityLabel) => {
    const view = assistantQueryView({ ...ALLOWED, entity, entityLabel })
    expect(view).toMatchObject({
      entity: entity || '',
      entityLabel: entityLabel || '',
      title: '数据查询',
      rowUnit: '条',
    })
  })

  it('拒绝态仍按实体显示标题和单位', () => {
    const view = assistantQueryView({
      refused: true,
      entity: 'leave_request',
      entityLabel: '请假记录',
      answer: '你当前的数据范围是“本人”，无法查询本部门请假记录。',
      scopeLabel: '本人',
      rowCount: null,
    })
    expect(view).toMatchObject({
      refused: true,
      entity: 'leave_request',
      entityLabel: '请假记录',
      title: '请假记录查询',
      rowUnit: '条',
      statusText: '范围受限',
    })
  })

  it.each([
    ['attendance_rate', '2026-12-22', '2026-12-22'],
    ['late_count', '2026-12-01', '2026-12-31'],
  ])('考勤统计 %s：标题「考勤统计」并带统计区间', (metric, dateFrom, dateTo) => {
    const view = assistantQueryView({
      refused: false,
      entity: 'attendance_stats',
      entityLabel: '考勤统计',
      metric,
      dateFrom,
      dateTo,
      answer: `本次查询范围：本部门及子部门；你的数据权限：全公司；统计区间：${dateFrom} 至 ${dateTo}。`,
      scopeLabel: '全公司',
      resultScopeLabel: '本部门及子部门',
      rowCount: 0,
      truncated: false,
    })
    expect(view).toMatchObject({
      entity: 'attendance_stats',
      entityLabel: '考勤统计',
      metric,
      dateFrom,
      dateTo,
      isMetric: true,
      hasStatsRange: true,
      title: '考勤统计',
      rowUnit: '条',
      rowCount: 0,
      statusText: '查询完成',
    })
  })

  it('考勤统计拒绝态：标题与 metric 保留，日期为空时不显示统计区间', () => {
    const view = assistantQueryView({
      refused: true,
      entity: 'attendance_stats',
      entityLabel: '考勤统计',
      metric: 'late_count',
      dateFrom: null,
      dateTo: null,
      answer: '你当前的数据范围是“本人”，无法查询全公司数据。',
      scopeLabel: '本人',
      resultScopeLabel: null,
      rowCount: 0,
    })
    expect(view).toMatchObject({
      refused: true,
      entity: 'attendance_stats',
      entityLabel: '考勤统计',
      metric: 'late_count',
      dateFrom: '',
      dateTo: '',
      isMetric: true,
      hasStatsRange: false,
      title: '考勤统计',
      statusText: '范围受限',
    })
  })

  it('未知指标/降级：实体与统计字段全空时回退「数据查询」，无统计区间', () => {
    const view = assistantQueryView({
      refused: false,
      entity: null,
      entityLabel: null,
      metric: null,
      dateFrom: null,
      dateTo: null,
      answer: '暂时无法理解这个统计指标。',
      scopeLabel: '',
      resultScopeLabel: null,
      rowCount: 0,
    })
    expect(view).toMatchObject({
      entity: '',
      entityLabel: '',
      metric: '',
      dateFrom: '',
      dateTo: '',
      isMetric: false,
      hasStatsRange: false,
      title: '数据查询',
      rowCount: 0,
    })
  })

  it.each([
    ['2026-12-22', ''],
    ['', '2026-12-31'],
  ])('考勤统计缺少任一日期（%s/%s）时不进入统计区间', (dateFrom, dateTo) => {
    const view = assistantQueryView({
      refused: false,
      entity: 'attendance_stats',
      entityLabel: '考勤统计',
      metric: 'attendance_rate',
      dateFrom,
      dateTo,
      rowCount: 0,
    })
    expect(view).toMatchObject({
      isMetric: true,
      hasStatsRange: false,
      title: '考勤统计',
    })
  })
})

describe('员工数据查询错误提示', () => {
  it('超时显示中文超时提示', () => {
    expect(assistantQueryErrorText({
      code: 'ECONNABORTED', message: 'timeout of 30000ms exceeded',
    })).toBe('查询超时，请稍后重试')
  })

  it('网络错误显示中文网络提示', () => {
    expect(assistantQueryErrorText(new Error('Network Error')))
      .toBe('查询失败：网络异常，请稍后重试')
  })

  it('业务失败保留后端 msg，并加中文前缀', () => {
    expect(assistantQueryErrorText(new Error('无权查询员工数据')))
      .toBe('查询失败：无权查询员工数据')
  })

  it('HTTP 错误无 msg 时显示状态码与中文提示', () => {
    expect(assistantQueryErrorText({
      message: 'Request failed with status code 502',
      response: { status: 502, data: {} },
    })).toBe('查询失败（HTTP 502），请稍后重试')
  })
})
