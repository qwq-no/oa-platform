/**
 * B53：问答页聊天式改造（空态居中 → 对话态上内容下输入框）。
 *
 * **不调真模型**：`page.route` 拦 `POST /api/kb/ask`，用整包 SSE 文本 `fulfill`
 * （`route.fulfill` 只能一次性给完，所以「逐字追加」不在本批断言范围；`50` 的
 * `addInitScript` 流桩已覆盖半帧与跨 chunk）。停止要「请求挂着」才测得出，因此
 * 最后一条断言单独用页面内的 `ReadableStream` 桩（`route` 无法悬停一个响应）。
 *
 * 每条断言逐行打印 `[PASS]/[FAIL]`（门禁 UI 轴按行计数）。
 */
import { test } from '@playwright/test'
import { mkdir } from 'node:fs/promises'
import { join } from 'node:path'
import { login, authState } from '../fixtures/auth.js'
import { outDir } from '../paths.js'

const EV = (o) => `data:${JSON.stringify(o)}\n\n`

const TRACE = [
  { chunkId: 954, bm25Score: 8.95, rank: 1, kept: true, reason: '超标部分不予报销，特批例外' },
  { chunkId: 1009, bm25Score: 9.58, rank: 2, kept: true, reason: '住宿超标无事前特批会被退单' },
  { chunkId: 957, bm25Score: 7.4, rank: 3, kept: false, reason: '讲报销流程时限，不答超标' },
]

const VERDICT = [
  { chunkId: 954, relevant: true, score: 0.95, reason: '超标部分不予报销，特批例外' },
  { chunkId: 957, relevant: false, score: 0.2, reason: '讲报销流程时限，不答超标' },
]

const SOURCES = [
  { chunkId: 954, docId: 7, docTitle: '差旅费管理办法', headingPath: '差旅费管理办法 §3 住宿标准', score: 8.95 },
  { chunkId: 1009, docId: 12, docTitle: '费用报销管理办法', headingPath: '费用报销管理办法 §6 退单情形', score: 9.58 },
]

/** 第一轮：正常作答 */
const TURN1 = [
  EV({ type: 'stage', stage: 'retrieve', status: 'done', ms: 120 }),
  EV({ type: 'trace', items: TRACE }),
  EV({ type: 'verdict', items: VERDICT }),
  EV({ type: 'reasoning', delta: '先看差旅费的住宿标准，再看报销退单情形，两处都能支撑结论。' }),
  EV({ type: 'answer', delta: '超标部分不能全额报销[1]。' }),
  EV({ type: 'answer', delta: '需要部门负责人事前特批，事后补批会被退单[2]。' }),
  EV({ type: 'sources', items: SOURCES }),
  EV({ type: 'done', citations: [954, 1009], refused: false, degraded: false, usage: { promptTokens: 617, completionTokens: 428, reasoningTokens: 305 }, elapsedMs: 4400 }),
]

/** 第二轮：带改写（`52` 的 done.rewrittenQuestion） */
const TURN2 = [
  EV({ type: 'verdict', items: [VERDICT[0]] }),
  EV({ type: 'answer', delta: '需要部门负责人审批[1]。' }),
  EV({ type: 'sources', items: [SOURCES[0]] }),
  EV({ type: 'done', citations: [954], refused: false, degraded: false, rewrittenQuestion: '住宿超标需要谁审批', summary: '问的是差旅住宿超标报销与审批人。', usage: { promptTokens: 700, completionTokens: 120, reasoningTokens: 0 }, elapsedMs: 2300 }),
]

/** 第三轮：拒答（不显示空答案） */
const TURN3 = [
  EV({ type: 'stage', stage: 'retrieve', status: 'done', ms: 90 }),
  EV({ type: 'done', citations: [], refused: true, refuseReason: 'NO_MATERIAL', degraded: false, usage: { promptTokens: 500, completionTokens: 0, reasoningTokens: 0 }, elapsedMs: 1400 }),
]

test.use({ viewport: { width: 1440, height: 900 } })

test('问答页聊天式：空态 / 两轮 history / 改写灰字 / 新会话 / 拒答 / 375 / 停止（11 断言）', async ({ page, request }) => {
  test.setTimeout(180_000)
  await mkdir(outDir, { recursive: true })

  const results = []
  const check = async (name, fn) => {
    await test.step(name, async () => {
      let ok = false
      let detail = ''
      try {
        const r = await fn()
        ok = !!r.ok
        detail = r.detail || ''
      } catch (e) {
        detail = e.message
      }
      console.log(`  [${ok ? 'PASS' : 'FAIL'}] ${name}${ok ? '' : '  ' + detail}`)
      results.push({ name, ok })
    })
  }
  const shot = async (name) => {
    await page.screenshot({ path: join(outDir, name) })
    console.log(`  截图: ${join(outDir, name)}`)
  }

  const errors = []
  page.on('pageerror', (e) => errors.push(e.message))

  // 下一次请求要回放的 SSE 帧；每个用例发送前改这一个变量
  let reply = []
  const stub = { reqs: [] }
  // B106：问答发送前先过问/办路由；本 spec 只测问答，用桩固定返回 ask，不调真模型。
  await page.route('**/api/ai/act/assistant/route', (route) => route.fulfill({
    status: 200,
    contentType: 'application/json',
    body: JSON.stringify({ code: 1, msg: '', data: { kind: 'ask' } }),
  }))
  await page.route('**/api/kb/ask', async (route) => {
    stub.reqs.push(route.request().postDataJSON())
    await route.fulfill({
      status: 200,
      headers: { 'Content-Type': 'text/event-stream;charset=utf-8', 'Cache-Control': 'no-cache' },
      body: (reply || []).join(''),
    })
  })

  // 来源抽屉：只桩数据，高亮逻辑在页面里跑
  await page.route('**/api/kb/chunk/*', (route) => route.fulfill({
    status: 200,
    contentType: 'application/json',
    body: JSON.stringify({
      code: 200,
      data: {
        chunkId: 954,
        docId: 7,
        docTitle: '差旅费管理办法',
        headingPath: '差旅费管理办法 §3 住宿标准',
        content: '住宿超标部分不予报销；出差住宿费须在标准限额内凭发票据实报销，超支部分由个人自理。',
      },
    }),
  }))

  const auth = await login(request)
  await authState(page, auth)
  await page.goto('/kb/ask')
  await page.waitForSelector('.empty-box .box-input')

  // 1. 空态：居中、两个 chip、无对话区
  await check('空态：标题/输入框居中、只有两个示例 chip、无对话区', async () => {
    const m = await page.evaluate(() => {
      const box = document.querySelector('.empty-box').getBoundingClientRect()
      // 居中要对着**内容区**（左侧有 220 侧栏），不是对着窗口
      const page = document.querySelector('.kb-ask').getBoundingClientRect()
      return {
        vw: window.innerWidth,
        vh: window.innerHeight,
        boxW: box.width,
        boxCx: box.left + box.width / 2,
        areaCx: page.left + page.width / 2,
        boxTop: box.top,
        chips: [...document.querySelectorAll('.chip')].map((c) => c.textContent.trim()),
        chat: !!document.querySelector('.chat-body'),
        turns: document.querySelectorAll('.turn').length,
        composer: !!document.querySelector('.composer'),
      }
    })
    const ok = m.boxW >= 690 && m.boxW <= 730
      && Math.abs(m.boxCx - m.areaCx) <= 2
      && m.boxTop > m.vh * 0.25 && m.boxTop < m.vh * 0.5
      && m.chips.length === 2 && !m.chat && m.turns === 0 && !m.composer
    return { ok, detail: JSON.stringify(m) }
  })
  await shot('B53-empty-1440.png')

  // 2. 点 chip：直接发送，首轮请求体无 history
  await check('点示例 chip 直接发起请求（请求体无 history，问题=chip 文案）', async () => {
    reply = TURN1
    await page.click('.chip >> nth=0')
    await page.waitForSelector('.turn .answer')
    const b = stub.reqs[0] || {}
    const ok = stub.reqs.length === 1
      && b.question === '出差住宿超标能报吗'
      && !('history' in b)
      && b.deepThink === true
      && b.stream === true
    return { ok, detail: JSON.stringify({ n: stub.reqs.length, body: b }) }
  })

  // 3. 第一次回答后：对话区出现、只展开最新一轮四区
  await check('首答后：对话区 3 区、角标 2、来源 2、统计行（耗时/tok/估价）', async () => {
    const m = await page.evaluate(() => ({
      turns: document.querySelectorAll('.turn').length,
      zones: document.querySelectorAll('.zone-row').length,
      cites: document.querySelectorAll('.cite').length,
      sources: document.querySelectorAll('.src-card').length,
      answer: document.querySelector('.answer')?.textContent || '',
      stats: document.querySelector('.stats')?.textContent || '',
      chat: !!document.querySelector('.chat-body'),
      empty: !!document.querySelector('.empty'),
    }))
    const ok = m.turns === 1 && m.zones === 3 && m.cites === 2 && m.sources === 2
      && m.chat && !m.empty
      && m.answer.includes('事前特批')
      && /耗时 4\.4s · 617\/428 tok · ¥0\.0047（估算）/.test(m.stats)
    return { ok, detail: JSON.stringify(m) }
  })

  // 4. 输入框贴底且在视口内
  await check('对话态：输入框贴底（sticky）且在视口内', async () => {
    const m = await page.evaluate(() => {
      const c = document.querySelector('.composer')
      const r = c.getBoundingClientRect()
      return {
        pos: getComputedStyle(c).position,
        bottom: r.bottom,
        vh: window.innerHeight,
        inView: r.top >= 0 && r.bottom <= window.innerHeight,
      }
    })
    const ok = m.pos === 'sticky' && m.inView && m.bottom <= m.vh - 4
    return { ok, detail: JSON.stringify(m) }
  })
  await shot('B53-chat-1440.png')
  await check('角标 [1] 可点 → 来源卡片高亮；抽屉显示原文并对问题词标黄', async () => {
    const last = page.locator('.turn').last()
    await last.locator('.cite').first().click()
    await page.waitForSelector('.src-card.hl', { timeout: 3000 })
    const hl = await last.locator('.src-card.hl').count()
    await last.locator('.src-card').first().click()
    await page.waitForSelector('.drawer-text', { timeout: 5000 })
    const m = await page.evaluate(() => ({
      marks: [...document.querySelectorAll('.drawer-text mark')].map((x) => x.textContent),
      text: (document.querySelector('.drawer-text')?.textContent || '').slice(0, 40),
      w: document.querySelector('.el-drawer').getBoundingClientRect().width,
      path: document.querySelector('.drawer-path')?.textContent || '',
    }))
    await page.keyboard.press('Escape')
    await page.waitForTimeout(400)
    const ok = hl === 1 && m.marks.length >= 2 && m.marks.some((t) => t.includes('超标'))
      && m.w >= 620 && m.w <= 660
    return { ok, detail: JSON.stringify({ hl, ...m }) }
  })

  // 5. 第二轮：请求体带 history(1)，旧轮折叠成正文
  await check('追问带 history（1 轮，q/a 非空）、旧轮不再显示四区', async () => {
    reply = TURN2
    await page.fill('.composer .box-input', '那要谁批？')
    await page.press('.composer .box-input', 'Enter')
    await page.waitForFunction(() => document.querySelectorAll('.turn').length === 2)
    const m = await page.evaluate(() => {
      const turns = [...document.querySelectorAll('.turn')]
      return {
        turns: turns.length,
        firstZones: turns[0].querySelectorAll('.zone-row').length,
        secondZones: turns[1].querySelectorAll('.zone-row').length,
        firstAnswer: turns[0].querySelector('.answer')?.textContent || '',
        firstSources: turns[0].querySelectorAll('.src-card').length,
        lastZones: turns[1].querySelectorAll('.zone-row').length,
      }
    })
    const b = stub.reqs[1] || {}
    const h = b.history || []
    const ok = stub.reqs.length === 2
      && h.length === 1
      && h[0].q === '出差住宿超标能报吗'
      && typeof h[0].a === 'string' && h[0].a.includes('事前特批')
      && m.turns === 2
      && m.firstZones === 0 && m.firstSources === 0
      && m.firstAnswer.includes('事前特批')
      && m.lastZones >= 1
    return { ok, detail: JSON.stringify({ n: stub.reqs.length, history: h, ...m }) }
  })

  // 6. 改写灰字
  await check('done.rewrittenQuestion ≠ question → 显示「实际检索：…」', async () => {
    const m = await page.evaluate(() => {
      const turns = [...document.querySelectorAll('.turn')]
      const last = turns[turns.length - 1]
      return { rewrite: last.querySelector('.rewrite')?.textContent || '', first: turns[0].querySelector('.rewrite')?.textContent || '' }
    })
    const ok = m.rewrite.includes('实际检索：住宿超标需要谁审批') && m.first === ''
    return { ok, detail: JSON.stringify(m) }
  })
  await shot('B53-rewrite-1440.png')


  // 7. 新会话：清空回空态
  await check('新会话：回到空态、轮次清空、下次请求无 history', async () => {
    await page.click('.new-session')
    await page.waitForSelector('.empty-box .box-input')
    const m = await page.evaluate(() => ({
      turns: document.querySelectorAll('.turn').length,
      chat: !!document.querySelector('.chat-body'),
      empty: !!document.querySelector('.empty'),
    }))
    reply = TURN1
    await page.fill('.empty-box .box-input', '忘记打卡怎么补卡')
    await page.click('.empty-box .send')
    await page.waitForSelector('.turn .answer')
    const b = stub.reqs[2] || {}
    const ok = m.turns === 0 && m.empty && !m.chat && !('history' in b) && b.question === '忘记打卡怎么补卡'
    return { ok, detail: JSON.stringify({ ...m, body: b }) }
  })

  // 8. 拒答：不显示空答案块
  await check('拒答帧：显示「未找到明确依据」+ 人话原因，无空答案块', async () => {
    reply = TURN3
    await page.click('.new-session')
    await page.waitForSelector('.empty-box .box-input')
    await page.fill('.empty-box .box-input', '春节值班有三倍工资吗')
    await page.click('.empty-box .send')
    await page.waitForSelector('.refusal')
    const m = await page.evaluate(() => ({
      title: document.querySelector('.refusal-title')?.textContent || '',
      why: document.querySelector('.refusal-why')?.textContent || '',
      answers: document.querySelectorAll('.answer').length,
      zones: document.querySelectorAll('.zone-row').length,
      stats: document.querySelector('.stats')?.textContent || '',
    }))
    const ok = m.title === '未找到明确依据'
      && m.why.includes('没有能回答这个问题的材料')
      && m.answers === 0 && m.stats.includes('1.4s')
    return { ok, detail: JSON.stringify(m) }
  })
  await shot('B53-refused-1440.png')

  // 9. 375：无横向滚动、输入框在视口内、示例仍两个
  await check('375 档：页面无横向滚动、输入框在视口内', async () => {
    await page.setViewportSize({ width: 375, height: 667 })
    await page.click('.new-session')
    await page.waitForSelector('.empty-box .box-input')
    await page.waitForTimeout(200)
    const empty = await page.evaluate(() => ({
      sw: document.documentElement.scrollWidth,
      cw: document.documentElement.clientWidth,
      chips: document.querySelectorAll('.chip').length,
      boxW: document.querySelector('.empty-box').getBoundingClientRect().width,
    }))
    await shot('B53-empty-375.png')
    reply = TURN1
    await page.fill('.empty-box .box-input', '出差住宿超标能报吗')
    await page.click('.empty-box .send')
    await page.waitForSelector('.turn .answer')
    await page.waitForTimeout(200)
    const chat = await page.evaluate(() => {
      const c = document.querySelector('.composer').getBoundingClientRect()
      return {
        sw: document.documentElement.scrollWidth,
        cw: document.documentElement.clientWidth,
        composerBottom: c.bottom,
        composerW: c.width,
        vh: window.innerHeight,
      }
    })
    await shot('B53-chat-375.png')
    const ok = empty.sw <= empty.cw && chat.sw <= chat.cw
      && empty.chips === 2 && empty.boxW <= 375
      && chat.composerBottom <= chat.vh && chat.composerW <= 375
    return { ok, detail: JSON.stringify({ empty, chat }) }
  })

  // 10. 页脚统计行（估价写死在前端，标注「估算」）
  await check('统计行带「估算」标记与 ¥ 金额', async () => {
    const s = await page.evaluate(() => document.querySelector('.stats')?.textContent || '')
    const ok = /¥0\.\d{4}（估算）/.test(s)
    return { ok, detail: s }
  })

  // 11. 停止：AbortController 生效，停止后到达的帧被丢弃
  await check('停止：aborted=true、按钮回到发送、停止后追加的帧不再渲染', async () => {
    await page.addInitScript(() => {
      const orig = window.fetch
      window.__kb = { aborted: false, pushed: 0 }
      window.fetch = (url, opts = {}) => {
        if (!String(url).includes('/api/kb/ask')) return orig(url, opts)
        const enc = new TextEncoder()
        let ctrl
        const stream = new ReadableStream({
          start(c) { ctrl = c },
          cancel() { window.__kb.aborted = true },
        })
        window.__kb.send = (t) => {
          try { ctrl.enqueue(enc.encode(t)); window.__kb.pushed += 1 } catch { /* 已中止 */ }
        }
        // 关键：桩里的流不会自己响应 AbortController，必须显式 error，
        // 否则 reader.read() 永远挂着，「停止」后按钮回不来（真实链路里是断连接）。
        opts.signal?.addEventListener('abort', () => {
          window.__kb.aborted = true
          try { ctrl.error(new DOMException('Aborted', 'AbortError')) } catch { /* 已关闭 */ }
        })
        return Promise.resolve(new Response(stream, { status: 200, headers: { 'Content-Type': 'text/event-stream' } }))
      }
    })
    await page.unroute('**/api/kb/ask')
    await page.reload()
    await page.waitForSelector('.empty-box .box-input')
    await page.fill('.empty-box .box-input', '出差住宿超标能报吗')
    await page.click('.empty-box .send')
    await page.waitForSelector('.stop')
    await page.evaluate(() => window.__kb.send('data:{"type":"answer","delta":"超标部分"}\n\n'))
    await page.waitForFunction(() => (document.querySelector('.answer')?.textContent || '').includes('超标部分'))
    // 逐字光标 ▍ 也会进 textContent，量长度时先去掉
    const before = await page.evaluate(() => document.querySelector('.answer').textContent.replace('▍', '').length)
    await page.click('.stop')
    await page.waitForSelector('.send')
    const aborted = await page.evaluate(() => window.__kb.aborted)
    await page.evaluate(() => window.__kb.send('data:{"type":"answer","delta":"不该出现"}\n\n'))
    await page.waitForTimeout(300)
    const after = await page.evaluate(() => ({
      len: (document.querySelector('.answer')?.textContent || '').replace('▍', '').length,
      text: document.querySelector('.answer')?.textContent || '',
      stopped: document.querySelector('.stopped')?.textContent || '',
      stopBtn: !!document.querySelector('.stop'),
    }))
    const ok = aborted === true && after.stopped === '已停止' && !after.stopBtn
      && after.len === before && !after.text.includes('不该出现')
    return { ok, detail: JSON.stringify({ aborted, before, ...after }) }
  })

  await check('无页面异常（pageerror 0）', async () => ({ ok: errors.length === 0, detail: errors.join(' | ') }))

  const failed = results.filter((r) => !r.ok)
  if (failed.length) throw new Error(`${failed.length} 条断言失败：${failed.map((f) => f.name).join(' / ')}`)
})
