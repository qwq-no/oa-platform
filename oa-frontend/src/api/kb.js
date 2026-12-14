import { readSSE } from '@/api/sse'
import request from '@/api/request'

/**
 * 知识库问答接口（B50）。
 *
 * 为什么不用 `@/api/request`（axios）：
 * - `/kb/ask` 是 `text/event-stream` 长连接，axios 的 `timeout: 15000` 会在中途砍断；
 * - 我们要拿 `ReadableStream` 逐帧读（逐字显示），axios 只能等整个响应体。
 * 所以这两个函数都直接走 `fetch`，自己带 token、自己判 status。
 * `/kb/chunk/{id}` 同理（响应很小，但用 fetch 可以避免 404 时 axios 拦截器弹全局提示）。
 */

const TOKEN_KEY = 'accessToken'

function authHeaders() {
  const token = localStorage.getItem(TOKEN_KEY)
  return token ? { Authorization: `Bearer ${token}` } : {}
}

/**
 * 提问并消费 SSE 流。
 *
 * @param {object} opts
 * @param {string} opts.question 问题
 * @param {boolean} opts.deepThink 深度思考（默认开，关闭时后端不推 reasoning）
 * @param {Array<{q: string, a: string}>} [opts.history] 多轮上下文（B53；空数组时不发这个字段）
 * @param {string} [opts.summary] 摘要（B53；由上一轮 `done.summary` 回传）
 * @param {AbortSignal} [opts.signal] 「停止」按钮用
 * @param {(event: any) => void} opts.onEvent 每帧回调（stage/trace/verdict/reasoning/answer/sources/done/error）
 */
export async function askKbStream({ question, deepThink = true, history, summary, signal, onEvent }) {
  const payload = { question, deepThink, stream: true }
  // 首轮不带 history：`52` 用「有没有历史」决定是否改写查询
  if (Array.isArray(history) && history.length) payload.history = history
  if (summary) payload.summary = summary
  const response = await fetch('/api/kb/ask', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', ...authHeaders() },
    body: JSON.stringify(payload),
    signal,
  })
  if (!response.ok) {
    // 401 等交给页面统一提示；这里只带状态码，别把 HTML 错误页塞进答案框
    throw new Error(`HTTP ${response.status}`)
  }
  if (!response.body) throw new Error('当前浏览器不支持流式响应')
  await readSSE(response, onEvent)
}

/**
 * 取单个切块原文（来源卡片展开用）。
 * B49 的 `GET /kb/chunk/{id}` 未落地时返回 404，页面会退化成「只显示标题/章节」。
 */
export async function fetchKbChunk(chunkId) {
  const response = await fetch(`/api/kb/chunk/${chunkId}`, { headers: authHeaders() })
  if (!response.ok) throw new Error(`HTTP ${response.status}`)
  const json = await response.json()
  return json?.data ?? json
}

// ---------------------------------------------------------------------------
// 知识库管理（B88）：列表 / 上传 / 删除 / 重建索引
//
// 这四个走 axios 而不是上面的 fetch：都是普通 JSON 请求/响应，没有流，
// 交给 `@/api/request` 才能共用 token、401 刷新和统一错误提示。
// ---------------------------------------------------------------------------

/** 分页列表：`data` = `{ records, total, current, size }`。 */
export function listKbDocs(params) {
  return request({ url: '/kb/docs', method: 'get', params })
}

/**
 * 上传一篇 Markdown 并同步导入（含向量化）。
 *
 * 由调用方拼好 `FormData`（`file` + 可选 `docKey`）：**不要手动设 Content-Type**，
 * 交给浏览器自己带 boundary，手写 `multipart/form-data` 会缺 boundary 导致后端解析失败。
 *
 * `timeout` 必须放大：同步导入要切块 + 逐块补向量，长文档 10s 起步，
 * 而 axios 实例默认 15s——用默认值会「其实后端成功了，前端报超时」。
 */
export function uploadKbDoc(formData) {
  return request.post('/kb/docs', formData, { timeout: 120000 })
}

/** 删除一篇：软删库行 + 删磁盘 .md + 重建索引。 */
export function deleteKbDoc(id) {
  return request({ url: `/kb/docs/${id}`, method: 'delete', timeout: 120000 })
}

/** 手动重建索引：`data` = `{ indexedChunks, vectorCount }`。 */
export function rebuildKbIndex() {
  return request({ url: '/kb/index/rebuild', method: 'post', timeout: 120000 })
}
