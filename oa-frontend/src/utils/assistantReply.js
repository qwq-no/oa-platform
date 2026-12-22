import {
  planStatusTagType, planStatusText, stepStatusTagType, stepStatusText,
} from './actPlan'

/**
 * `106`：AI 助手路由结果 → 对话里怎么展示。
 *
 * 路由判 `plan` 但缺 `planId`（异常/字段不全）时按 `ask` 处理，宁可退化成问答，
 * 也不让用户看到一个点不开的方案卡片。
 */
export function assistantReplyKind(data) {
  if (data?.kind === 'query') return 'query'
  if (data?.kind === 'plan' && data.planId) return 'plan'
  if (data?.kind === 'clarify') return 'clarify'
  return 'ask'
}

const QUERY_ENTITY_TITLES = new Map([
  ['employee', '员工数据查询'],
  ['attendance_record', '考勤记录查询'],
  ['leave_request', '请假记录查询'],
  ['leave_balance', '假期额度查询'],
  ['attendance_stats', '考勤统计'],
])

/**
 * 数据查询结果 → 卡片展示字段。
 * 允许/拒绝都是后端正常结果；只统一兜底，不改写 answer、不本地计算查询结果。
 */
export function assistantQueryView(data) {
  const refused = data?.refused === true
  const entity = typeof data?.entity === 'string' ? data.entity : ''
  const entityLabel = typeof data?.entityLabel === 'string' ? data.entityLabel : ''
  const metric = typeof data?.metric === 'string' ? data.metric : ''
  const dateFrom = typeof data?.dateFrom === 'string' ? data.dateFrom : ''
  const dateTo = typeof data?.dateTo === 'string' ? data.dateTo : ''
  const isMetric = !!metric
  const hasStatsRange = isMetric && !!dateFrom && !!dateTo
  const rowCount = Number(data?.rowCount)
  const title = QUERY_ENTITY_TITLES.get(entity) || '数据查询'
  return {
    refused,
    answer: typeof data?.answer === 'string' ? data.answer : '',
    entity,
    entityLabel,
    metric,
    dateFrom,
    dateTo,
    isMetric,
    hasStatsRange,
    title,
    rowUnit: entity === 'employee' ? '名' : '条',
    scopeLabel: data?.scopeLabel == null ? '' : String(data.scopeLabel),
    resultScopeLabel: data?.resultScopeLabel == null ? '' : String(data.resultScopeLabel),
    rowCount: Number.isFinite(rowCount) ? rowCount : 0,
    truncated: data?.truncated === true,
    statusText: refused ? '范围受限' : '查询完成',
    statusTag: refused ? 'warning' : 'success',
  }
}

/** 数据查询接口失败/超时时，卡片内显示的中文提示。 */
export function assistantQueryErrorText(error) {
  const msg = String(error?.message || '').trim()
  const backendMsg = String(error?.response?.data?.msg || '').trim()
  if (error?.code === 'ECONNABORTED' || /timeout/i.test(msg)) return '查询超时，请稍后重试'
  if (backendMsg) return `查询失败：${backendMsg}`
  if (error?.response?.status) return `查询失败（HTTP ${error.response.status}），请稍后重试`
  if (!msg || /network error/i.test(msg)) return '查询失败：网络异常，请稍后重试'
  return `查询失败：${msg}`
}

/** 方案卡片摘要：只翻译状态、原样保留 goal/summary，不替后端改写动作与理由。 */
export function assistantPlanView(plan, fallbackGoal = '') {
  const steps = Array.isArray(plan?.steps) ? plan.steps : []
  return {
    goal: plan?.goal || fallbackGoal,
    description: `共 ${steps.length} 步`,
    status: plan?.status || '',
    statusText: planStatusText(plan?.status),
    statusTag: planStatusTagType(plan?.status),
    steps: steps.map((step, index) => ({
      no: step.no ?? index + 1,
      summary: step.summary || '',
      actionType: step.actionType || '',
      status: step.status || '',
      statusText: stepStatusText(step.status),
      statusTag: stepStatusTagType(step.status),
    })),
  }
}
