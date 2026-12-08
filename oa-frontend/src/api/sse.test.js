import { describe, it, expect } from 'vitest'
import { parseSSE } from './sse'

/**
 * B50：SSE 解析的纯函数测试。
 * 重点钉「半帧」——浏览器一次 read() 拿到的 chunk 边界不受我们控制，
 * 汉字/JSON 都可能被切成两半，这是流式问答最容易假死的地方。
 */
describe('parseSSE', () => {
  it('完整单帧：取出事件，rest 为空', () => {
    const { events, rest } = parseSSE('data:{"type":"answer","delta":"你好"}\n\n')
    expect(events).toEqual([{ type: 'answer', delta: '你好' }])
    expect(rest).toBe('')
  })

  it('半帧：不产出事件，残留原样返回', () => {
    const { events, rest } = parseSSE('data:{"type":"answer","delta":"你')
    expect(events).toEqual([])
    expect(rest).toBe('data:{"type":"answer","delta":"你')
  })

  it('两段拼起来才完整：第二段补齐后正常解析', () => {
    const first = parseSSE('data:{"type":"answer","delta":"你')
    const second = parseSSE(first.rest + '好"}\n\n')
    expect(second.events).toEqual([{ type: 'answer', delta: '你好' }])
    expect(second.rest).toBe('')
  })

  it('一次多帧 + 尾部半帧：只解析完整帧', () => {
    const { events, rest } = parseSSE(
      'data:{"type":"reasoning","delta":"想"}\n\ndata:{"type":"answer","delta":"答"}\n\ndata:{"type":"done"',
    )
    expect(events.map((e) => e.type)).toEqual(['reasoning', 'answer'])
    expect(rest).toBe('data:{"type":"done"')
  })

  it('坏帧跳过，后面的帧不受影响', () => {
    const { events } = parseSSE('data:{不是JSON}\n\ndata:{"type":"done"}\n\n')
    expect(events).toEqual([{ type: 'done' }])
  })

  it('兼容 \\r\\n\\r\\n 分隔', () => {
    const { events, rest } = parseSSE('data:{"type":"stage","stage":"judge"}\r\n\r\n')
    expect(events).toEqual([{ type: 'stage', stage: 'judge' }])
    expect(rest).toBe('')
  })

  it('空 data 帧与心跳注释不产生事件', () => {
    const { events } = parseSSE(':keep-alive\n\ndata:\n\ndata:{"type":"done"}\n\n')
    expect(events).toEqual([{ type: 'done' }])
  })
})
