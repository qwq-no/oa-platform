import { readSSE } from '@/api/sse'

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
 * @param {AbortSignal} [opts.signal] 「停止」按钮用
 * @param {(event: any) => void} opts.onEvent 每帧回调（stage/trace/verdict/reasoning/answer/sources/done/error）
 */
export async function askKbStream({ question, deepThink = true, signal, onEvent }) {
  const response = await fetch('/api/kb/ask', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', ...authHeaders() },
    body: JSON.stringify({ question, deepThink, stream: true }),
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
