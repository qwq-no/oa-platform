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
  if (data?.kind === 'plan' && data.planId) return 'plan'
  if (data?.kind === 'clarify') return 'clarify'
  return 'ask'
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
