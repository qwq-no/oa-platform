/**
 * B50：知识库问答页。
 *
 * **不依赖真实模型**：`window.fetch` 在页面里被换掉，`/api/kb/ask` 返回一个由测试逐帧 `enqueue`
 * 的 `ReadableStream`（`route.fulfill` 只能一次性给整包，测不出「逐字追加」）。
 * 其余请求（登录、菜单、`/kb/chunk/{id}`）照旧走真后端。
 * 七条断言逐条打印 `[PASS]/[FAIL]`（门禁 UI 轴按行计数）。
 */
import { test } from '@playwright/test'
import { mkdir } from 'node:fs/promises'
import { join } from 'node:path'
import { login, authState } from '../fixtures/auth.js'
import { outDir } from '../paths.js'

const TRACE = [
  { chunkId: 954, bm25Score: 8.953, rank: 1, kept: true, reason: '超标部分不予报销，特批例外' },
  { chunkId: 1009, bm25Score: 9.578, rank: 2, kept: true, reason: '住宿超标无事前特批会被退单' },
  { chunkId: 957, bm25Score: 7.4, rank: 3, kept: false, reason: '讲报销流程时限，不答超标' },
]

const VERDICT = [
  { chunkId: 954, relevant: true, score: 0.95, reason: '超标部分不予报销，特批例外' },
  { chunkId: 957, relevant: false, score: 0.2, reason: '讲报销流程时限，不答超标' },
]

const SOURCES = [
  { chunkId: 954, docId: 7, docTitle: '差旅费管理办法', headingPath: '差旅费管理办法 §3 住宿标准', score: 8.953 },
  { chunkId: 1009, docId: 12, docTitle: '费用报销管理办法', headingPath: '费用报销管理办法 §6 退单情形', score: 9.578 },
]

test.use({ viewport: { width: 375, height: 667 }, hasTouch: true, isMobile: true, deviceScaleFactor: 2 })

test('知识库问答：证据链四区 / 逐字追加 / 拒答 / 开关 / 停止 / 半帧 / 桌面（7 断言）', async ({ page, request }) => {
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

  // 只接管 /api/kb/ask：返回可逐帧写入的流；同时记录请求体与 abort 信号
  await page.addInitScript(() => {
    const orig = window.fetch.bind(window)
    window.__kb = { req: null, aborted: false, push: null, close: null }
    window.fetch = async (input, init = {}) => {
      const url = typeof input === 'string' ? input : input?.url || ''
      if (!url.includes('/api/kb/ask')) return orig(input, init)
      window.__kb.req = JSON.parse(init.body || '{}')
      window.__kb.aborted = false
      init.signal?.addEventListener('abort', () => { window.__kb.aborted = true })
      const enc = new TextEncoder()
      const stream = new ReadableStream({
        start(c) {
          window.__kb.push = (obj) => c.enqueue(enc.encode('data:' + JSON.stringify(obj) + '\n\n'))
          window.__kb.close = () => c.close()
        },
      })
      return new Response(stream, { status: 200, headers: { 'Content-Type': 'text/event-stream' } })
    }
  })

  const push = (obj) => page.evaluate((o) => window.__kb.push(o), obj)
  const closeStream = () => page.evaluate(() => window.__kb.close())
  const reqBody = () => page.evaluate(() => window.__kb.req)
  const answerLen = () => page.evaluate(() => (document.querySelector('.answer-body')?.textContent || '').length)
  const pageMetrics = () => page.evaluate(() => {
    const d = document.scrollingElement
    return { sw: d.scrollWidth, cw: d.clientWidth }
  })

  /** 开始一次提问，等到 mock 的 push 可用 */
  const startAsk = async (q) => {
    await page.locator('.question-input textarea').fill(q)
    await page.getByRole('button', { name: '提问' }).click()
    await page.waitForFunction(() => typeof window.__kb?.push === 'function', null, { timeout: 10_000 })
    await page.waitForTimeout(150)
  }

  const auth = await login(request)
  await authState(page, auth)
  await page.goto('/kb/ask')
  await page.locator('.kb-card').waitFor({ timeout: 20_000 })
  await page.waitForTimeout(400)

  await check('375×667：菜单入口在、空状态 3 个示例、无横向溢出', async () => {
    const menuText = (await page.locator('.el-menu').first().textContent()) || ''
    const menuOk = menuText.replace(/\s+/g, '').includes('知识库问答')
    const examples = await page.locator('.example').count()
    const m = await pageMetrics()
    await shot('B50-375-empty.png')
    return {
      ok: menuOk && examples === 3 && m.sw <= m.cw,
      detail: `菜单=${menuOk} 示例=${examples} 页面=${m.sw}/${m.cw}`,
    }
  })

  await check('375×667：SSE 逐帧 → 检索/判定/思考/答案/来源全渲染，正文逐字追加', async () => {
    await startAsk('出差住宿超标能报吗')
    await push({ type: 'stage', stage: 'retrieve', status: 'start' })
    await push({ type: 'stage', stage: 'retrieve', status: 'done', ms: 3 })
    await push({ type: 'stage', stage: 'judge', status: 'start' })
    await push({ type: 'verdict', items: VERDICT })
    await push({ type: 'trace', items: TRACE })
    await push({ type: 'stage', stage: 'judge', status: 'done', ms: 820 })
    await push({ type: 'stage', stage: 'generate', status: 'start' })
    await push({ type: 'reasoning', delta: '用户问的是住宿超标能不能报。' })
    await push({ type: 'reasoning', delta: '先看住宿标准，再看报销例外。' })
    await push({ type: 'answer', delta: '标准内可以报销，' })
    await page.waitForTimeout(350)
    const midLen = await answerLen()
    await shot('B50-375-streaming.png')
    await push({ type: 'answer', delta: '超标部分原则上不予报销[1]；' })
    await push({ type: 'answer', delta: '经事前特批的除外[2]。' })
    await push({ type: 'sources', items: SOURCES })
    await push({ type: 'stage', stage: 'generate', status: 'done', ms: 2100 })
    await push({ type: 'stage', stage: 'verify', status: 'start' })
    await push({ type: 'stage', stage: 'verify', status: 'done', ms: 2 })
    await push({
      type: 'done',
      citations: [954, 1009],
      refused: false,
      refuseReason: null,
      degraded: false,
      usage: { promptTokens: 617, completionTokens: 428, reasoningTokens: 96 },
      elapsedMs: 2900,
    })
    await closeStream()
    await page.waitForTimeout(400)
    // 判定块默认折叠：先展开再数行，否则拿到 0 行是断言写错、不是页面没渲染
    await page.locator('.block-head').nth(1).click()
    await page.waitForTimeout(250)
    const finalLen = await answerLen()
    const traceHead = (await page.locator('.block-head').first().textContent()) || ''
    const verdictHead = (await page.locator('.block-head').nth(1).textContent()) || ''
    const traceRows = await page.locator('.trace-list').first().locator('.trace-item').count()
    const verdictRows = await page.locator('.trace-list').nth(1).locator('.trace-item').count()
    const reasoningText = (await page.locator('.reasoning-body').textContent()) || ''
    const answerText = (await page.locator('.answer-body').textContent()) || ''
    const sourceCards = await page.locator('.source-card').count()
    const citeCount = await page.locator('.answer-body .cite').count()
    const footer = (await page.locator('.footer').textContent()) || ''
    await shot('B50-375-result.png')
    return {
      ok:
        traceRows === 3 &&
        verdictRows === 2 &&
        traceHead.includes('3 条候选') &&
        traceHead.includes('1 条被丢弃') &&
        verdictHead.includes('保留 1') &&
        reasoningText.includes('住宿标准') &&
        answerText.includes('超标部分原则上不予报销') &&
        citeCount === 2 &&
        sourceCards === 2 &&
        midLen > 0 &&
        finalLen > midLen &&
        footer.includes('2.9s') &&
        footer.includes('617') &&
        footer.includes('428'),
      detail: `检索行=${traceRows} 判定行=${verdictRows} 中途长度=${midLen} 最终=${finalLen} 角标=${citeCount} 来源=${sourceCards} footer="${footer.replace(/\s+/g, ' ')}"`,
    }
  })

  await check('375×667：done.refused → 显示拒答原因，且没有答案框', async () => {
    await startAsk('公司食堂几点开门')
    await push({ type: 'trace', items: [] })
    await push({ type: 'verdict', items: [] })
    await push({
      type: 'done',
      citations: [],
      refused: true,
      refuseReason: 'NO_MATERIAL',
      degraded: false,
      usage: { promptTokens: 120, completionTokens: 0, reasoningTokens: 0 },
      elapsedMs: 900,
    })
    await closeStream()
    await page.waitForTimeout(400)
    const alertText = (await page.locator('.refuse').textContent()) || ''
    const answerBox = await page.locator('.answer').count()
    await shot('B50-375-refused.png')
    return {
      ok: alertText.includes('未找到明确依据') && alertText.includes('没有找到') && answerBox === 0,
      detail: `拒答文案="${alertText.replace(/\s+/g, ' ').slice(0, 60)}" 答案框=${answerBox}`,
    }
  })

  await check('375×667：关掉深度思考 → 请求体 deepThink=false 且思考区不渲染', async () => {
    await page.locator('.think-toggle .el-switch').click()
    await page.waitForTimeout(200)
    await startAsk('忘记打卡怎么补卡')
    const body = await reqBody()
    await push({ type: 'reasoning', delta: '这段不应该被显示' })
    await push({ type: 'answer', delta: '补卡要走考勤申诉。' })
    await push({ type: 'sources', items: [SOURCES[0]] })
    await push({
      type: 'done',
      citations: [954],
      refused: false,
      refuseReason: null,
      degraded: false,
      usage: { promptTokens: 100, completionTokens: 20, reasoningTokens: 0 },
      elapsedMs: 800,
    })
    await closeStream()
    await page.waitForTimeout(400)
    const reasoningBlocks = await page.locator('.reasoning').count()
    await shot('B50-375-nothink.png')
    return {
      ok: body?.deepThink === false && reasoningBlocks === 0,
      detail: `请求体 deepThink=${body?.deepThink} 思考区=${reasoningBlocks}`,
    }
  })

  await check('375×667：点「停止」→ AbortController 生效、保留已显示内容、不再追加', async () => {
    await page.locator('.think-toggle .el-switch').click() // 上一条已关掉，这里再打开
    await page.waitForTimeout(150)
    await startAsk('出差住宿超标能报吗')
    await push({ type: 'answer', delta: '标准内可以报销，' })
    await page.waitForTimeout(300)
    const before = await answerLen()
    await page.getByRole('button', { name: '停止' }).click()
    await page.waitForTimeout(300)
    const aborted = await page.evaluate(() => window.__kb.aborted)
    const stoppedTag = await page.locator('.stopped-tag').count()
    await push({ type: 'answer', delta: '这句不该出现' })
    await page.waitForTimeout(300)
    const after = await answerLen()
    const text = (await page.locator('.answer-body').textContent()) || ''
    await shot('B50-375-stopped.png')
    return {
      ok: aborted === true && stoppedTag === 1 && after === before && !text.includes('这句不该出现'),
      detail: `aborted=${aborted} 已停止标=${stoppedTag} 停止前=${before} 停止后=${after}`,
    }
  })

  await check('parseSSE：跨 chunk 半帧拼接 / 坏帧跳过（页面内直接 import 模块）', async () => {
    const r = await page.evaluate(async () => {
      const { parseSSE } = await import('/src/api/sse.js')
      const head = 'data:{"type":"answer","delta":"你'
      const a = parseSSE(head)
      const b = parseSSE(a.rest + '好"}\n\ndata:{"type":"done"}\n\n')
      const bad = parseSSE('data:{坏}\n\ndata:{"type":"done"}\n\n')
      return {
        head,
        aEvents: a.events.length,
        aRest: a.rest,
        bEvents: b.events,
        bRest: b.rest,
        badEvents: bad.events,
      }
    })
    return {
      ok:
        r.aEvents === 0 &&
        r.aRest === r.head &&
        r.bEvents.length === 2 &&
        r.bEvents[0].delta === '你好' &&
        r.bEvents[1].type === 'done' &&
        r.bRest === '' &&
        r.badEvents.length === 1,
      detail: `${JSON.stringify({ ...r, head: undefined })} 半帧长度=${r.aRest.length}`,
    }
  })

  await check('1440×900 回归：无横向溢出、来源抽屉 640 宽（375 下为 92%）', async () => {
    await page.setViewportSize({ width: 1440, height: 900 })
    await page.waitForTimeout(500)
    await startAsk('出差住宿超标能报吗')
    await push({ type: 'answer', delta: '标准内可以报销[1]。' })
    await push({ type: 'sources', items: SOURCES })
    await push({
      type: 'done',
      citations: [954],
      refused: false,
      refuseReason: null,
      degraded: false,
      usage: { promptTokens: 520, completionTokens: 90, reasoningTokens: 0 },
      elapsedMs: 1800,
    })
    await closeStream()
    await page.waitForTimeout(400)
    await page.locator('.source-card').first().click()
    await page.waitForTimeout(600)
    const drawerBox = await page.locator('.el-drawer').first().boundingBox()
    const m = await pageMetrics()
    await shot('B50-1440-drawer.png')
    return {
      ok: m.cw >= 1400 && m.sw <= m.cw && drawerBox && Math.round(drawerBox.width) === 640,
      detail: `页面=${m.sw}/${m.cw} 抽屉宽=${drawerBox ? Math.round(drawerBox.width) : 'null'}`,
    }
  })

  if (errors.length) {
    console.log(`  [FAIL] 运行期 JS 错误 ${errors.length} 条: ${errors[0]}`)
    results.push({ name: 'no pageerror', ok: false })
  }

  const failed = results.filter((r) => !r.ok)
  if (failed.length) throw new Error(`${failed.length} 条断言失败：${failed.map((f) => f.name).join(' | ')}`)
})
