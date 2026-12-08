/**
 * B44：文档处理（工作台）窄屏适配。
 *
 * 零真实写入：`/document/files`、`/document/extract`、`parse-text` 全部 `page.route` 桩掉；
 * 模板列表走真后端（只读）。不点「生成」，不落文件、不写库（B30 教训）。
 * 七条断言逐条打印 `[PASS]/[FAIL]`（门禁 UI 轴按行计数）。
 */
import { test } from '@playwright/test'
import { mkdir } from 'node:fs/promises'
import { join } from 'node:path'
import { login, authState } from '../fixtures/auth.js'
import { outDir } from '../paths.js'

const EXTRACT_TASK = {
  taskId: 7001,
  textHash: 'ABCDEF0123456789',
  items: [
    { fieldKey: 'contractNo', label: '合同编号', quote: 'HT-2026-001', status: 'MATCHED', confidence: 0.93, t: 1, r: 1, c: 1 },
    { fieldKey: 'partyA', label: '甲方', quote: '某某科技有限公司', status: 'MATCHED', confidence: 0.88, t: 1, r: 2, c: 1 },
    { fieldKey: 'amount', label: '金额', quote: '', status: 'UNMATCHED', confidence: null, t: -1, r: 4 },
  ],
  unrecognized: ['amount'],
}

const PARSE_RESULT = {
  items: [
    { fieldKey: 'contractNo', label: '合同编号', value: 'HT-2026-001', source: 'RULE', confidence: 100, evidence: '合同编号：HT-2026-001', inferred: false },
    { fieldKey: 'partyA', label: '甲方', value: '某某科技有限公司', source: 'AI', confidence: 92, evidence: '甲方', inferred: false },
    { fieldKey: 'amount', label: '金额', value: '123456.00', source: 'AI', confidence: 61, evidence: '', inferred: true },
  ],
  unmatched: ['签订日期'],
  inferred: ['amount'],
}

test.use({ viewport: { width: 375, height: 667 }, hasTouch: true, isMobile: true, deviceScaleFactor: 2 })

test('文档处理窄屏：栅格堆叠 / 表格只留字段+值 / 生成区纵向 / 320 / 1440（7 断言）', async ({ page, request }) => {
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
    await page.screenshot({ path: join(outDir, name), fullPage: false })
    console.log(`  截图: ${join(outDir, name)}`)
  }

  const errors = []
  page.on('pageerror', (e) => errors.push(e.message))

  // 桩：上传 / 抽取 / 粘贴解析（都不落库）
  await page.route('**/document/files', (route) =>
    route.fulfill({ json: { code: 1, msg: 'ok', data: { id: 9001 } } }),
  )
  await page.route('**/document/extract?**', (route) =>
    route.fulfill({ json: { code: 1, msg: 'ok', data: EXTRACT_TASK } }),
  )
  await page.route('**/parse-text**', (route) =>
    route.fulfill({ json: { code: 1, msg: 'ok', data: PARSE_RESULT } }),
  )

  const auth = await login(request)

  /** 页面级横滚 / 表格可见列数 / 表格内联 max-height / 状态圆点 */
  const metrics = (tableSel) => page.evaluate((sel) => {
    const d = document.scrollingElement
    const table = document.querySelector(sel)
    const th = table ? [...table.querySelectorAll('thead th')].filter((x) => !x.classList.contains('gutter')) : []
    const body = table?.querySelector('tbody tr')
    const td = body ? [...body.querySelectorAll('td')].filter((x) => !x.classList.contains('gutter')) : []
    const styled = table
      ? [...table.querySelectorAll('*')].flatMap((e) => [
          ...((e.getAttribute('style') || '').matchAll(/max-height:\s*([^;]+)/g)),
        ]).map((x) => x[1].trim())
      : []
    const maxHeights = [...new Set(styled)]
    const wrap = table?.querySelector('.el-scrollbar__wrap')
    return {
      page: { sw: d.scrollWidth, cw: d.clientWidth },
      thCount: th.length,
      tdCount: td.length,
      maxHeights,
      dots: table ? table.querySelectorAll('.st-dot').length : 0,
      innerScroll: wrap ? { sw: wrap.scrollWidth, cw: wrap.clientWidth } : null,
    }
  }, tableSel)

  const box = async (sel) => page.locator(sel).first().boundingBox()

  await authState(page, auth)
  await page.goto('/document/workbench')
  await page.locator('.mode-group').waitFor({ timeout: 20_000 })

  // 选模板（上传模式下的模板下拉；方案下拉在字段区外，不会混淆）
  await page.locator('.mode-row .el-select').click()
  await page.locator('.el-select-dropdown:visible .el-select-dropdown__item').first().click()
  await page.waitForTimeout(800)

  await check('375×667：无横向溢出，模式切换三等分且同排', async () => {
    const m = await metrics('.mode-row')
    const btns = await page.locator('.mode-group .el-radio-button').all()
    const boxes = []
    for (const b of btns) boxes.push(await b.boundingBox())
    const tops = boxes.map((b) => Math.round(b.y))
    const widths = boxes.map((b) => Math.round(b.width))
    const sameRow = new Set(tops).size === 1
    const even = widths.every((w) => Math.abs(w - widths[0]) <= 2) && Math.min(...widths) >= 90
    await shot('B44-375-mode.png')
    return {
      ok: m.page.sw <= m.page.cw && boxes.length === 3 && sameRow && even,
      detail: `页面=${m.page.sw}/${m.page.cw} y=[${tops}] 宽=[${widths}]`,
    }
  })

  await check('375×667：上传框与模板选择上下堆叠（不再各占一半）', async () => {
    const up = await box('.mode-row .el-upload')
    const sel = await box('.mode-row .el-select')
    await shot('B44-375-stack.png')
    return {
      ok: sel.y >= up.y + up.height - 4 && sel.width >= 300,
      detail: `上传框y=${up.y.toFixed(0)}(h${up.height.toFixed(0)}) 模板y=${sel.y.toFixed(0)} 模板宽=${sel.width.toFixed(0)}`,
    }
  })

  await check('375×667：识别后校对表只留 2 列，状态用圆点保留、无页面横滚', async () => {
    await page.locator('.mode-row input[type=file]').setInputFiles({
      name: 'b44.docx',
      mimeType: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
      buffer: Buffer.from('b44 stub'),
    })
    await page.getByRole('button', { name: '开始识别' }).click()
    await page.locator('.doc-workbench tbody tr').first().waitFor({ timeout: 20_000 })
    await page.waitForTimeout(500)
    const m = await metrics('.doc-workbench .el-table')
    await shot('B44-375-review-table.png')
    return {
      ok: m.thCount === 2 && m.tdCount === 2 && m.dots === 3 && m.page.sw <= m.page.cw && m.maxHeights.length === 0,
      detail: `可见列=${m.thCount}/${m.tdCount} 圆点=${m.dots} 页面=${m.page.sw}/${m.page.cw} max-height=[${m.maxHeights}] 内滚=${JSON.stringify(m.innerScroll)}`,
    }
  })

  await check('375×667：生成区纵向（标签在上），按钮占满内容宽 ≥44 高', async () => {
    const row = await box('.opt-row.seal-row')
    const label = await box('.opt-row.seal-row .opt-label')
    const sel = await box('.scheme-select')
    const btn = await box('.btn-generate')
    await page.locator('.opt-row.seal-row').scrollIntoViewIfNeeded()
    await page.waitForTimeout(300)
    await shot('B44-375-generate.png')
    return {
      ok:
        sel.y >= label.y + label.height - 4 &&
        btn.y >= sel.y + sel.height - 4 &&
        btn.width >= row.width - 1 &&
        btn.height >= 44,
      detail: `标签y=${label.y.toFixed(0)} 方案y=${sel.y.toFixed(0)}(h${sel.height.toFixed(0)}) 按钮y=${btn.y.toFixed(0)} ${btn.width.toFixed(0)}×${btn.height.toFixed(0)} 行宽=${row.width.toFixed(0)}`,
    }
  })

  await check('375×667：粘贴模式表格只留 2 列，来源用圆点保留', async () => {
    await page.locator('.mode-group').getByText('粘贴文本', { exact: true }).click()
    await page.locator('.paste-box textarea').fill('合同编号：HT-2026-001\n甲方：某某科技有限公司\n金额：123456.00')
    await page.getByRole('button', { name: '识别', exact: true }).click()
    await page.locator('.paste-table tbody tr').first().waitFor({ timeout: 20_000 })
    await page.waitForTimeout(400)
    const m = await metrics('.paste-table')
    await shot('B44-375-paste-table.png')
    return {
      ok: m.thCount === 2 && m.dots === 3 && m.page.sw <= m.page.cw && m.maxHeights.length === 0,
      detail: `可见列=${m.thCount} 圆点=${m.dots} 页面=${m.page.sw}/${m.page.cw} max-height=[${m.maxHeights}]`,
    }
  })

  await check('320×568：能加载、无横滚、模式仍三等分', async () => {
    await page.setViewportSize({ width: 320, height: 568 })
    await page.waitForTimeout(600)
    const m = await metrics('.paste-table')
    const btns = await page.locator('.mode-group .el-radio-button').all()
    const tops = []
    for (const b of btns) tops.push(Math.round((await b.boundingBox()).y))
    await shot('B44-320-paste.png')
    return {
      ok: m.page.sw <= m.page.cw && m.thCount === 2 && new Set(tops).size === 1,
      detail: `页面=${m.page.sw}/${m.page.cw} 可见列=${m.thCount} y=[${tops}]`,
    }
  })

  await check('1440×900 回归：粘贴表 4 列 / 校对表 5 列 / max-height 恢复 / 生成区横向', async () => {
    await page.setViewportSize({ width: 1440, height: 900 })
    await page.waitForTimeout(800)
    const paste = await metrics('.paste-table')
    const label = await box('.opt-row.seal-row .opt-label')
    const sel = await box('.scheme-select')
    const sideBySide = Math.abs(sel.y - label.y) < label.height && sel.x > label.x + label.width - 4
    await shot('B44-1440-paste.png')

    // 回上传模式再测一次：栅格恢复两列、校对表 5 列、max-height 340
    await page.locator('.mode-group').getByText('上传单证', { exact: true }).click()
    await page.waitForTimeout(500)
    await page.locator('.mode-row input[type=file]').setInputFiles({
      name: 'b44.docx',
      mimeType: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
      buffer: Buffer.from('b44 stub'),
    })
    await page.getByRole('button', { name: '开始识别' }).click()
    await page.locator('.doc-workbench tbody tr').first().waitFor({ timeout: 20_000 })
    await page.waitForTimeout(500)
    const up = await metrics('.doc-workbench .el-table')
    const upBox = await box('.mode-row .el-upload')
    const tsel = await box('.mode-row .el-select')
    const sameRow = Math.abs(tsel.y - upBox.y) < upBox.height
    await shot('B44-1440-upload.png')
    return {
      ok:
        paste.thCount === 4 &&
        parseFloat(paste.maxHeights[0] || '0') > 300 &&
        up.thCount === 5 &&
        parseFloat(up.maxHeights[0] || '0') > 280 &&
        up.dots === 0 &&
        up.page.sw <= up.page.cw &&
        sideBySide &&
        sameRow,
      detail: `粘贴表列=${paste.thCount}(${paste.maxHeights}) 校对表列=${up.thCount}(${up.maxHeights}) 圆点=${up.dots} 页面=${up.page.sw}/${up.page.cw} 生成区并排=${sideBySide} 上传/模板同排=${sameRow}`,
    }
  })

  if (errors.length) {
    console.log(`  [FAIL] 运行期 JS 错误 ${errors.length} 条: ${errors[0]}`)
    results.push({ name: 'no pageerror', ok: false })
  }

  const failed = results.filter((r) => !r.ok)
  if (failed.length) throw new Error(`${failed.length} 条断言失败：${failed.map((f) => f.name).join(' | ')}`)
})
