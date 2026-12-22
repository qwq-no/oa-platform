import request from '@/api/request'

/**
 * Agent 执行层（`72` 后端）的前端入口，网关前缀 `/api`。
 * 全部不缓存、不做乐观更新：每次动作后由调用方重新 `GET /plan/{id}`。
 */

/** 一句话入口：`ask` 走问答、`plan` 生成方案、`clarify` 仅追问；短超时，失败由调用方回退问答。 */
export function routeAssistant({ text }) {
  return request({ url: '/ai/act/assistant/route', method: 'post', data: { text }, timeout: 15000 })
}

/** 员工数据查询（非流式）；`refused=true` 仍是后端正常结果，由调用方按 data.refused 展示。 */
export function queryAssistantData({ text }) {
  return request({ url: '/ai/act/assistant/data-query', method: 'post', data: { text }, timeout: 30000 })
}

/** 生成方案，**不执行**；`data` = `{ goal }` 或 `{ actionType, params }`。审批类 0 次模型调用。 */
export function createActPlan(data) {
  return request({ url: '/ai/act/plan', method: 'post', data })
}

/** 方案 + 每步状态；**不回显 authorizeToken**（撤回/续跑前要重新 authorize）。 */
export function getActPlan(planId) {
  return request({ url: `/ai/act/plan/${planId}`, method: 'get' })
}

/** 对话式改方案（走模型，1 次小调用）；本批界面没放入口，接口先备着。 */
export function reviseActPlan(planId, text) {
  return request({ url: `/ai/act/plan/${planId}/revise`, method: 'post', data: { text } })
}

/** 页面直改：`steps[].stepNo / params / rationale`；**不要传 `action`**（后端不允许改动作类型）。 */
export function patchActSteps(planId, steps) {
  return request({ url: `/ai/act/plan/${planId}/steps`, method: 'patch', data: { steps } })
}

/**
 * 授权：`requireConfirm` 时 `confirmText` 必须正好是「确认」。
 * 幂等——重复调用返回同一 token；已过期则重签并重置 5 分钟。
 */
export function authorizeActPlan(planId, confirmText) {
  return request({ url: `/ai/act/plan/${planId}/authorize`, method: 'post', data: { confirmText } })
}

/** 逐条执行剩余步骤；`fromStep` 可续跑（失败停住后修正再跑）。 */
export function executeActPlan(planId, authorizeToken, fromStep) {
  return request({
    url: `/ai/act/plan/${planId}/execute`,
    method: 'post',
    data: { authorizeToken, fromStep },
  })
}

/** 撤回单动作：`leave.apply` → 已撤回；`approval.batch` 后端回 `code=0`「审批动作不可撤回」。 */
export function compensateActAction(actionId) {
  return request({ url: `/ai/act/action/${actionId}/compensate`, method: 'post' })
}
