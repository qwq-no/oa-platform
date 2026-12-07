/**
 * B31：字段表序号列 + 点击行定位预览 + 未定位标记。
 *
 * 全程零数据库写入：`layout-fields`（GET/PUT）与 `page-count`（GET）都由 `page.route` 桩掉，
 * 桩数据 2 条有坐标（第 2 行在第 2 页、第 3 行在首页）+ 1 条无坐标（第 1 行，结构绑定）。
 * 断言 4 条，格式与 `ai-key-tip.spec.js` 一致（gate 数 `[PASS]` 行）。
 */
import { test } from '@playwright/test'
import { mkdir } from 'node:fs/promises'
import { join } from 'node:path'
import { API, login, authState } from '../fixtures/auth.js'
import { outDir } from '../paths.js'

const STUB_ROWS = [
  {
    // 无坐标：退化成结构绑定（CELL），预览里没有框，表格里标「未定位」
    id: 9101, page: 1, label: '未定位行', fieldKey: 'noBoxKey', bindType: 'CELL',
    contentTemplate: '${noBoxKey}', bold: 1, lineRows: 1,
    xPct: null, yPct: null, wPct: null, hPct: null,
  },
  {
    id: 9102, page: 2, label: '第二页行', fieldKey: 'page2Key', bindType: 'BOX',
    contentTemplate: '${page2Key}', bold: 1, lineRows: 1,
    xPct: 10, yPct: 12, wPct: 30, hPct: 5,
  },
  {
    id: 9103, page: 1, label: '首页行', fieldKey: 'page1Key', bindType: 'BOX',
    contentTemplate: '${page1Key}', bold: 1, lineRows: 1,
    xPct: 40, yPct: 60, wPct: 30, hPct: 5,
  },
]

test('字段表与预览联动：序号 / 点击定位 / 未定位标记（4 断言）', async ({ page, request }) => {
  test.setTimeout(120_000)
  await mkdir(outDir, { recursive: true })

  const auth = await login(request)
  const authHeader = { Authorization: `Bearer ${auth.accessToken}` }
  const templates = (await (await request.fetch(`${API}/document/templates`, { headers: authHeader })).json()).data || []
  if (!templates.length) throw new Error('没有模板，无法测字段定位')
  // 任务书指定的模板；找不到就退到第一个（桩数据与模板内容无关）
  const chosen = templates.find((t) => (t.name || '').includes('开题报告')) || templates[0]
  console.log(`模板: ${chosen.name}`)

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

  // 路由必须在 goto 之前装：页面选中模板时会拉 layout-fields + page-count
  await page.route('**/layout-fields**', async (route) => {
    const req = route.request()
    const method = req.method()
    const url = req.url().split('?')[0]
    if (method === 'POST' && url.endsWith('/layout-fields/detect')) {
      return route.fulfill({ json: { code: 1, msg: 'ok', data: [] } })
    }
    if (method === 'PUT' && url.endsWith('/layout-fields')) {
      // 本 spec 不点保存；万一有意外写入也只落在桩上
      console.log(`  意外 PUT: ${req.postData() || ''}`)
      return route.fulfill({ json: { code: 1, msg: 'ok', data: [] } })
    }
    return route.fulfill({ json: { code: 1, msg: 'ok', data: STUB_ROWS } })
  })
  // 总页数桩成 2：翻页条才会出现，第 2 行的「跳页」才有意义
  await page.route('**/page-count**', (route) =>
    route.fulfill({ json: { code: 1, msg: 'ok', data: 2 } }),
  )

  try {
    await authState(page, auth)
    await page.goto('/document/settings')
    await page.locator('.tpl-item').first().waitFor()
    await page.locator('.tpl-item').filter({ hasText: chosen.name }).first().click()
    // 等预览图 + 锚点画出来（桩行数固定 3）
    await page.locator('.anchor-box').first().waitFor({ timeout: 20_000 })
    await page.waitForTimeout(600)

    const pane = page.locator('.el-tab-pane:visible')
    const tableRows = pane.locator('.el-table__body tbody tr')
    const idxTexts = async () =>
      (await pane.locator('.el-table__body tbody tr td:first-child .cell').allTextContents()).map((s) => s.trim())
    const badgeTexts = async () =>
      (await pane.locator('.anchor-box .anchor-no').allTextContents()).map((s) => s.trim())
    const pagerText = async () => ((await pane.locator('.pp-pager-text').textContent()) || '').trim()

    // ① 序号列从 1 起，与预览 badge 同号（本页只有第 3 行有坐标 → badge 只有 3）
    await shot('B31-index-badge.png')
    await check('序号列 1..N 连续且与预览 badge 同号', async () => {
      const idx = await idxTexts()
      const badges = await badgeTexts()
      const ok = idx.join(',') === '1,2,3' && badges.join(',') === '3'
      return { ok, detail: `序号=[${idx}] 本页badge=[${badges}] 期望序号=1,2,3 期望badge=3` }
    })

    // ② 未定位行在表格里有灰字 + 行类 + 预览上方计数（第 1 行无坐标）
    await check('未定位行有灰字 / 行类 / 计数提示', async () => {
      const unlocated = pane.locator('.pos-unlocated')
      const marked = await pane.locator('tr.row-unlocated').count()
      const tip = ((await pane.locator('.locate-tip').textContent()) || '').trim()
      const txt = ((await unlocated.first().textContent()) || '').trim()
      const ok = txt === '未定位' && marked === 1 && tip.includes('1 个字段未定位') && tip.includes('第 1 行')
      return { ok, detail: `灰字="${txt}" 行类=${marked} 提示="${tip}"` }
    })

    // ③ 点第 2 行（page:2）→ 跳到第 2 页，且该行框高亮（badge = 2）
    await tableRows.nth(1).click()
    await page.waitForTimeout(1500)
    await shot('B31-jump-page2.png')
    await check('点第 2 行跳到第 2/2 页并高亮该行', async () => {
      const pager = await pagerText()
      const active = ((await pane.locator('.anchor-box.active .anchor-no').textContent()) || '').trim()
      const ok = pager === '第 2/2 页' && active === '2'
      return { ok, detail: `翻页条="${pager}" 高亮badge="${active}"` }
    })

    // 回到第 1 页：点页码旁的「上一页」（跳页没修好时它仍是禁用的，别卡在点击上）
    const prevBtn = pane.getByRole('button', { name: '上一页', exact: true })
    if (await prevBtn.isEnabled()) await prevBtn.click()
    await page.waitForTimeout(1200)
    const pageBefore = await pagerText()
    await tableRows.first().click()
    await page.waitForTimeout(800)
    await shot('B31-unlocated.png')
    await check('点无坐标行：不切页 + 提示无法定位 + 仍选中', async () => {
      const pager = await pagerText()
      const msg = ((await page.locator('.el-message').last().textContent()) || '').trim()
      const selected = await pane.locator('tr.row-active').count()
      const ok = pageBefore === '第 1/2 页' && pager === pageBefore && msg.includes('无法在预览中定位') && selected === 1
      return { ok, detail: `点前="${pageBefore}" 点后="${pager}" 提示="${msg}" 选中行=${selected}` }
    })

    const realErrors = errors.filter((e) => e && !/favicon|ResizeObserver/i.test(e))
    if (realErrors.length) console.log(`  JS 异常: ${realErrors.join(' | ')}`)
  } finally {
    // 桩路由不写库，这里没有需要清理的数据
  }

  const failed = results.filter((r) => !r.ok)
  if (failed.length) throw new Error(`${failed.length} 条断言失败: ${failed.map((f) => f.name).join(' / ')}`)
})
