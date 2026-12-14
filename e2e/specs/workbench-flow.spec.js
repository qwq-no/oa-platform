/**
 * B32：文档处理页瘦身——盖章只走「模板 + 印章方案」，申请/审批/印章素材/盖章位置全删。
 *
 * 零真实写入：`/document/files`（上传）、`/document/extract`、`/document/generate` 全部由
 * `page.route` 桩掉；`/document/seal-schemes` 用可变桩（先 1 套 → 自动选中；再改成 0 套 →
 * 只剩「不盖章」且请求 schemeId=null）。模板列表走真后端（只读）。
 *
 * B38：四个按钮并成「生成」一个（`/document/generate`），②③ 的点击与断言随之改到新流程；
 * ①「删干净」保持原样。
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

  // 夹具模板（TPL-E2E / TPL-RIDGE-E2E）会在门禁里按 code 重建，id 可能比演示模板大、且未必有布局字段，
  // 不能默认「列表第一张」就是有字段的那张（B87 事故后加固）。显式挑一张有绑定字段的。
  let chosen = templates[0]
  for (const t of templates) {
    const r = await request.fetch(`${API}/document/templates/${t.id}/layout-fields`, { headers: authHeader })
    if (!r.ok()) continue
    const d = (await r.json())?.data || []
    if (d.length) { chosen = t; break }
  }
  console.log(`工作台模板: ${chosen.id} ${chosen.name}`)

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
  const genBodies = []

  const genResult = (stampSkipped) => ({
    fileId: 8,
    fileName: 'B38-stub.pdf',
    steps: [
      { name: 'RENDER', ok: true, skipped: false },
      { name: 'PDF', ok: true, skipped: false },
      { name: 'STAMP', ok: true, skipped: stampSkipped },
      { name: 'SIGN', ok: true, skipped: false },
      { name: 'VERIFY', ok: true, skipped: false },
    ],
    verify: { valid: true, signer: '张三', certFingerprint: 'A1B2C3D4E5F60718FFEE', message: '验签通过' },
  })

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
  await page.route('**/document/generate**', (route) => {
    const raw = route.request().postData() || ''
    genBodies.push(raw)
    let body = {}
    try {
      body = JSON.parse(raw)
    } catch {
      // 留空
    }
    console.log(`  generate 载荷: ${raw}`)
    return route.fulfill({ json: { code: 1, msg: 'ok', data: genResult(!body.schemeId) } })
  })

  const pickTemplate = async () => {
    await page.locator('.el-select').first().click()
    const drop = page.locator('.el-select-dropdown:visible .el-select-dropdown__item')
    // 用 code 精确区分：「E2E 模板」与「骑缝 E2E 模板」是子串关系，按 name 会命中错的那张
    const opt = drop.filter({ hasText: chosen.code })
    await opt.first().waitFor({ timeout: 10_000 }).catch(() => {})
    if (await opt.count()) await opt.first().click()
    else await drop.first().click()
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

    // ② 1 套方案 → 自动选中；点「生成」一次走完，断言请求体带 schemeId=9001
    await pickTemplate()
    const schemeText = ((await page.locator('.scheme-select').textContent().catch(() => '')) || '').trim()
    await page.locator('.doc-workbench input[type="file"]').first()
      .setInputFiles(resolve(repoRoot, 'test/fixtures/sample-contract.docx'))
    await page.waitForTimeout(400)
    await page.getByRole('button', { name: '开始识别' }).click()
    await page.getByText('3. 校对', { exact: false }).waitFor({ timeout: 20_000 })
    await page.getByRole('button', { name: '生成', exact: true }).click()
    await page.locator('.result').waitFor({ timeout: 20_000 })
    await page.waitForTimeout(400)
    await shot('B32-stamp-by-scheme.png')
    await check('单方案自动选中且生成请求带 schemeId', async () => {
      let body = {}
      try {
        body = JSON.parse(genBodies[0] || '{}')
      } catch {
        // 留空
      }
      const ok = schemeText.includes('E2E 方案') && body.schemeId === 9001 && body.sign === true
      return { ok, detail: `下拉="${schemeText}" 请求体=${genBodies[0] || '（没有发出）'}` }
    })

    // ③ 0 套方案 → 下拉只剩「不盖章」，页面不再提示「当前模板还没有印章方案」，生成请求 schemeId=null
    schemeStub = []
    genBodies.length = 0
    await page.reload()
    await page.locator('.el-select').first().waitFor({ timeout: 20_000 })
    await pickTemplate()
    const noSchemeText = ((await page.locator('.scheme-select').textContent().catch(() => '')) || '').trim()
    // 手工模式填一个值即可生成（上传模式要先识别，这里不重复走识别）
    await page.locator('.mode-group').getByText('手工填写', { exact: true }).click()
    await page.locator('.manual-table .el-table__body tbody tr').first().waitFor({ timeout: 20_000 })
    await page.locator('.manual-table .el-table__body tbody tr').first().locator('input').fill('HT-9')
    await page.getByRole('button', { name: '生成', exact: true }).click().catch(() => {})
    await page.waitForTimeout(1000)
    await shot('B32-no-scheme.png')
    await check('无方案时只剩「不盖章」且不提示去设置', async () => {
      const stale = await page.getByText('当前模板还没有印章方案', { exact: false }).count()
      let body = {}
      try {
        body = JSON.parse(genBodies[0] || '{}')
      } catch {
        // 留空
      }
      const stampStep = ((await page.locator('.step[data-step="STAMP"] .step-state').textContent().catch(() => '')) || '').trim()
      const ok = noSchemeText.includes('不盖章') && stale === 0 && body.schemeId === null && stampStep === '已跳过'
      return {
        ok,
        detail: `下拉="${noSchemeText}" 旧文案=${stale} 请求体=${genBodies[0] || '（没有发出）'} 盖章步骤="${stampStep}"`,
      }
    })

    const realErrors = errors.filter((e) => e && !/favicon|ResizeObserver/i.test(e))
    if (realErrors.length) console.log(`  JS 异常: ${realErrors.join(' | ')}`)
  } finally {
    // 全桩，没有需要清理的数据
  }

  const failed = results.filter((r) => !r.ok)
  if (failed.length) throw new Error(`${failed.length} 条断言失败: ${failed.map((f) => f.name).join(' / ')}`)
})

