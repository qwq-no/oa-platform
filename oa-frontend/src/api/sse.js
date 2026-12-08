/**
 * SSE 解析（B50）：后端 `/api/kb/ask` 每帧形如 `data:{json}\n\n`。
 *
 * 为什么不用 EventSource：EventSource 只能 GET、不能带 Authorization，而后端是 POST + JWT。
 * 所以用 fetch + ReadableStream 手读，这里只做两件纯函数级的事：
 * 1. `parseSSE(buffer)` —— 从累计缓冲里尽量取完整帧，返回 `{ events, rest }`；
 * 2. `readSSE(response, onEvent)` —— 边读边解析，处理跨 chunk 的半帧。
 */

/** 找下一个帧分隔符；返回 { idx, sep }，找不到 idx=-1。兼容 \r\n\r\n */
function findBreak(text) {
  const lf = text.indexOf('\n\n')
  const crlf = text.indexOf('\r\n\r\n')
  if (crlf >= 0 && (lf < 0 || crlf < lf)) return { idx: crlf, sep: 4 }
  if (lf >= 0) return { idx: lf, sep: 2 }
  return { idx: -1, sep: 0 }
}

/**
 * 从缓冲里取出所有完整帧，剩下的半帧原样返回（下次拼接）。
 * 帧以空行分隔；一个帧里可能有多行 `data:`，按 SSE 规范用 `\n` 连接。
 *
 * @param {string} buffer 累计文本
 * @returns {{ events: any[], rest: string }} events 为已 JSON.parse 的对象，坏帧丢弃
 */
export function parseSSE(buffer) {
  const events = []
  let rest = buffer
  for (;;) {
    const { idx, sep } = findBreak(rest)
    if (idx < 0) break
    const frame = rest.slice(0, idx)
    rest = rest.slice(idx + sep)
    const data = frame
      .split('\n')
      .filter((line) => line.startsWith('data:'))
      .map((line) => line.slice(5).trim())
      .join('\n')
    if (!data) continue
    try {
      events.push(JSON.parse(data))
    } catch {
      // 坏帧不抛：SSE 是长连接，宁可丢一帧也不能把整轮问答打断
    }
  }
  return { events, rest }
}

/**
 * 读取一个 fetch 响应体，把每帧解析出来交给 onEvent。
 * 半帧靠 `rest` 累积：本次读到的尾部不完整内容留到下一次 decode 后一起解析。
 *
 * @param {Response} response fetch 的响应（status 必须已校验）
 * @param {(event: any) => void} onEvent 每帧回调
 */
export async function readSSE(response, onEvent) {
  const reader = response.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''
  for (;;) {
    const { value, done } = await reader.read()
    if (done) break
    // stream:true —— 多字节汉字被切断时不产生替换字符
    buffer += decoder.decode(value, { stream: true })
    const { events, rest } = parseSSE(buffer)
    buffer = rest
    for (const e of events) onEvent(e)
  }
  // 收尾：某些实现最后一帧可能没有空行
  buffer += decoder.decode()
  const { events } = parseSSE(buffer + '\n\n')
  for (const e of events) onEvent(e)
}
