/**
 * B24：AI 建议键的红色小标（`aiSuggested`）。
 *
 * 全程零数据库写入：`layout-fields/detect`（POST）与 `layout-fields`（PUT）都由 `page.route` 桩掉，
 * 且**按 request.method() 分流**——同一个前缀下 POST 是识别、PUT 是保存，混了就会把桩数据真写进模板库。
 * 断言 3 条，格式与 `seal-scheme.spec.js` 一致（gate 数 `[PASS]` 行）。
 */
import { test } from '@playwright/test'
import { mkdir } from 'node:fs/promises'
import { join } from 'node:path'
import { API, login, authState } from '../fixtures/auth.js'
import { outDir } from '../paths.js'

const DETECT_ROWS = [
  {
    id: 9001, page: 1, label: 'AI 建议行', fieldKey: 'testKey', bindType: 'BOX',
    aiSuggested: true, contentTemplate: '${testKey}', bold: 1,
    xPct: 10, yPct: 20, wPct: 20, hPct: 5,
  },
  {
    id: 9002, page: 1, label: '人工行', fieldKey: 'manualKey', bindType: 'BOX',
    aiSuggested: false, contentTemplate: '${manualKey}', bold: 1,
    xPct: 40, yPct: 20, wPct: 20, hPct: 5,
  },
]

test('AI 建议键：红色小标 / 手改即取消 / 保存后消失（3 断言）', async ({ page, request }) => {
  test.setTimeout(120_000)
  await mkdir(outDir, { recursive: true })

  const auth = await login(request)
  const authHeader = { Authorization: `Bearer ${auth.accessToken}` }
  const templates = (await (await request.fetch(`${API}/document/templates`, { headers: authHeader })).json()).data || []
  if (!templates.length) throw new Error('没有模板，无法测 AI 建议键提示')
  // 必须选一个「已经绑定了字段」的模板：保存后 loadAll 若拿到 0 行会再跑一次 silent detect，
  // 桩数据又会被填回来，第三断言就测不到「保存后消失」。
  let chosen = templates[0]
  for (const t of templates) {
    const r = await request.fetch(`${API}/document/templates/${t.id}/layout-fields`, { headers: authHeader })
    if (!r.ok()) continue
    const d = (await r.json())?.data || []
    if (d.length) {
      chosen = t
      break
    }
  }
  console.log(`模板: ${chosen.name}（已有绑定字段）`)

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

  // 路由必须在 goto 之前装：页面选中模板时会静默跑一次识别
  await page.route('**/layout-fields**', async (route) => {
    const req = route.request()
    const method = req.method()
    const url = req.url().split('?')[0]
    if (method === 'POST' && url.endsWith('/layout-fields/detect')) {
      return route.fulfill({ json: { code: 1, msg: 'ok', data: DETECT_ROWS } })
    }
    if (method === 'PUT' && url.endsWith('/layout-fields')) {
      console.log(`  PUT 载荷: ${req.postData() || ''}`)
      return route.fulfill({ json: { code: 1, msg: 'ok', data: [] } })
    }
    // GET 等其余请求照常走真后端（只读）
    return route.continue()
  })

  try {
    await authState(page, auth)
    await page.goto('/document/settings')
    await page.locator('.tpl-item').first().waitFor()
    // 精确匹配卡片名：`hasText: 'E2E 模板'` 会先命中「骑缝 E2E 模板」（夹具模板，可能没有布局字段）
    await page.locator('.tpl-item').filter({ has: page.getByText(chosen.name, { exact: true }) }).first().click()
    await page.waitForTimeout(1200)

    const pane = page.locator('.el-tab-pane:visible')
    await pane.getByRole('button', { name: '自动识别', exact: true }).click()
    // 别用固定 sleep：全量跑时识别/渲染会慢半拍，等小标真的出现再断言
    await pane.locator('.ai-tip').first().waitFor({ timeout: 10_000 }).catch(() => {})
    await page.waitForTimeout(300)

    const tipCount = () => pane.locator('.ai-tip').count()
    const firstRow = pane.locator('.el-table__body tbody tr').first()

    // ① 只有 aiSuggested 的那一行带标；设置页没有 .hint
    let tips = await tipCount()
    const hints = await page.locator('.hint').count()
    await shot('B24-ai-tip.png')
    await check('AI 建议行有 1 个红色小标、页面无 .hint', async () => ({
      ok: tips === 1 && hints === 0, detail: `tips=${tips} hints=${hints}`,
    }))

    // ② 手改该行字段键 → @input 立即把 aiSuggested 置 false
    await firstRow.locator('input').first().fill('changedKey')
    await page.waitForTimeout(400)
    tips = await tipCount()
    await check('手改字段键后小标消失', async () => ({ ok: tips === 0, detail: `tips=${tips}` }))

    // ③ 重新识别 → 标回来；保存 → 全部消失（保存成功才清）
    await pane.getByRole('button', { name: '自动识别', exact: true }).click()
    await pane.locator('.ai-tip').first().waitFor({ timeout: 10_000 }).catch(() => {})
    await page.waitForTimeout(300)
    const tipsBeforeSave = await tipCount()
    await pane.getByRole('button', { name: '保存', exact: true }).click()
    await page.waitForTimeout(1500)
    tips = await tipCount()
    await shot('B24-ai-tip-saved.png')
    await check('保存后小标全部消失', async () => ({
      ok: tipsBeforeSave === 1 && tips === 0, detail: `before=${tipsBeforeSave} after=${tips}`,
    }))

    const realErrors = errors.filter((e) => e && !/favicon|ResizeObserver/i.test(e))
    if (realErrors.length) console.log(`  JS 异常: ${realErrors.join(' | ')}`)
  } finally {
    // 桩路由不写库，这里没有需要清理的数据
  }

  const failed = results.filter((r) => !r.ok)
  if (failed.length) throw new Error(`${failed.length} 条断言失败: ${failed.map((f) => f.name).join(' / ')}`)
})
