/**
 * B32：文档处理页瘦身——盖章只走「模板 + 印章方案」，申请/审批/印章素材/盖章位置全删。
 *
 * 零真实写入：`/document/files`（上传）、`/document/extract`、`/document/layout/render`、
 * `/document/stamp-scheme` 全部由 `page.route` 桩掉；`/document/seal-schemes` 用可变桩
 * （先 1 套 → 自动选中；再改成 0 套 → 按钮禁用 + 提示）。模板列表走真后端（只读）。
 */
import { test } from '@playwright/test'
import { mkdir } from 'node:fs/promises'
import { join, resolve } from 'node:path'
import { API, login, authState } from '../fixtures/auth.js'
import { outDir, repoRoot } from '../paths.js'

const ONE_SCHEME = [
  { id: 9001, name: 'E2E 方案', templateId: 1, items: [{ sealId: 1, page: 1, xPct: 60, yPct: 80 }] },
]

const EXTRACT_RESULT = {
  taskId: 7,
  textHash: 'abcdef1234567890',
  items: [{ label: '合同编号', fieldKey: 'contractNo', quote: 'HT-1', status: 'MATCHED', confidence: 0.93, t: 0, r: 0, c: 1 }],
  unrecognized: [],
}

test('工作台瘦身：删干净 / 方案默认选中并盖章 / 无方案禁用（3 断言）', async ({ page, request }) => {
  test.setTimeout(150_000)
  await mkdir(outDir, { recursive: true })

  const auth = await login(request)
  const authHeader = { Authorization: `Bearer ${auth.accessToken}` }
  const templates = (await (await request.fetch(`${API}/document/templates`, { headers: authHeader })).json()).data || []
  if (!templates.length) throw new Error('没有模板，无法测工作台')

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

  // 可变的方案桩：③ 之前改成 [] 再 reload
  let schemeStub = ONE_SCHEME
  const stampCalls = []

  // 路由必须在 goto 之前装
  await page.route('**/seal-schemes**', (route) =>
    route.fulfill({ json: { code: 1, msg: 'ok', data: schemeStub } }),
  )
  await page.route('**/document/files', (route) => {
    if (route.request().method() !== 'POST') return route.continue()
    return route.fulfill({ json: { code: 1, msg: 'ok', data: { id: 5, fileName: 'sample-contract.docx' } } })
  })
  await page.route('**/document/extract**', (route) => {
    if (route.request().method() !== 'POST') return route.continue()
    return route.fulfill({ json: { code: 1, msg: 'ok', data: EXTRACT_RESULT } })
  })
  await page.route('**/layout/render**', (route) => {
    if (route.request().method() !== 'POST') return route.continue()
    console.log(`  render 载荷: ${route.request().url()}`)
    return route.fulfill({ json: { code: 1, msg: 'ok', data: { id: 6, fileName: 'B32-stub.pdf', sizeBytes: 1234 } } })
  })
  await page.route('**/stamp-scheme**', (route) => {
    stampCalls.push(route.request().url())
    return route.fulfill({
      json: { code: 1, msg: 'ok', data: { file: { id: 8, fileName: 'B32-stamped.pdf', sizeBytes: 2345 }, fileName: 'B32-stamped.pdf' } },
    })
  })

  const pickTemplate = async () => {
    await page.locator('.el-select').first().click()
    await page.locator('.el-select-dropdown:visible .el-select-dropdown__item').first().click()
    await page.waitForTimeout(600)
  }

  try {
    await authState(page, auth)
    await page.goto('/document/workbench')
    await page.locator('.el-select').first().waitFor({ timeout: 20_000 })

    // ① 删干净：被下线的四块 UI 文本与控件数量为 0
    const gone = ['上传 PNG', '盖章位置', '用印申请', '待我审批']
    const textCounts = {}
    for (const t of gone) textCounts[t] = await page.getByText(t, { exact: false }).count()
    const leftover = {
      上传模板按钮: await page.getByRole('button', { name: '上传模板' }).count(),
      新模板名称输入: await page.locator('input[placeholder="新模板名称"]').count(),
      盖章画布: await page.locator('.seal-canvas').count(),
      印章素材下拉: await page.getByText('印章素材', { exact: false }).count(),
      申请弹窗: await page.locator('.el-dialog').count(),
    }
    await shot('B32-slim.png')
    await check('申请/审批/素材/位置已删干净', async () => {
      const badText = Object.entries(textCounts).filter(([, n]) => n > 0)
      const badCtl = Object.entries(leftover).filter(([, n]) => n > 0)
      return {
        ok: !badText.length && !badCtl.length,
        detail: `残留文案=${JSON.stringify(Object.fromEntries(badText))} 残留控件=${JSON.stringify(Object.fromEntries(badCtl))}`,
      }
    })

    // ② 1 套方案 → 自动选中；走通「转 PDF → 直接盖章」，断言 URL 带 schemeId
    await pickTemplate()
    const schemeText = ((await page.locator('.scheme-select').textContent().catch(() => '')) || '').trim()
    await page.locator('.doc-workbench input[type="file"]').first()
      .setInputFiles(resolve(repoRoot, 'test/fixtures/sample-contract.docx'))
    await page.waitForTimeout(400)
    await page.getByRole('button', { name: '开始识别' }).click()
    await page.getByText('3. 校对', { exact: false }).waitFor({ timeout: 20_000 })
    await page.getByRole('button', { name: '1. 转 PDF' }).click()
    await page.getByText('PDF 文件 ID 6', { exact: false }).waitFor({ timeout: 20_000 })
    const stampBtn = page.getByRole('button', { name: '2. 直接盖章' })
    const stampEnabled = await stampBtn.isEnabled().catch(() => false)
    if (await stampBtn.count()) await stampBtn.click({ timeout: 5000 }).catch(() => {})
    await page.waitForTimeout(1200)
    await shot('B32-stamp-by-scheme.png')
    await check('单方案自动选中且盖章请求带 schemeId', async () => {
      const url = stampCalls[0] || ''
      const ok = schemeText.includes('E2E 方案') && stampEnabled && url.includes('schemeId=9001')
      return { ok, detail: `下拉="${schemeText}" 按钮可用=${stampEnabled} 请求=${url || '（没有发出）'}` }
    })

    // ③ 0 套方案 → 按钮禁用 + 「请先去 文档设置」提示
    schemeStub = []
    await page.reload()
    await page.locator('.el-select').first().waitFor({ timeout: 20_000 })
    await pickTemplate()
    await shot('B32-no-scheme.png')
    await check('无方案时禁用盖章并提示去文档设置', async () => {
      const tip = ((await page.locator('.seal-hint').textContent().catch(() => '')) || '').trim()
      const disabled = await page.getByRole('button', { name: '2. 直接盖章' }).isDisabled().catch(() => false)
      const ok = disabled && tip.includes('请先去 文档设置') && tip.includes('印章位置')
      return { ok, detail: `提示="${tip}" 按钮禁用=${disabled}` }
    })

    const realErrors = errors.filter((e) => e && !/favicon|ResizeObserver/i.test(e))
    if (realErrors.length) console.log(`  JS 异常: ${realErrors.join(' | ')}`)
  } finally {
    // 全桩，没有需要清理的数据
  }

  const failed = results.filter((r) => !r.ok)
  if (failed.length) throw new Error(`${failed.length} 条断言失败: ${failed.map((f) => f.name).join(' / ')}`)
})
