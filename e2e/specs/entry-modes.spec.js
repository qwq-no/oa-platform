/**
 * B35：文档处理三模式——上传单证 / 手工填写 / 粘贴文本。
 *
 * 零真实写入：`layout-fields`（GET）、`parse-text`（POST）、`generate`（POST）、
 * `seal-schemes`（GET）全部由 `page.route` 桩掉；模板列表走真后端（只读）。
 * B38 起生成改为一次性 `POST /document/generate`（③ 断言随之改到新契约）。
 * 断言 4 条，格式与既有 spec 一致（gate 数 `[PASS]` 行）。
 */
import { test } from '@playwright/test'
import { mkdir } from 'node:fs/promises'
import { join } from 'node:path'
import { API, login, authState } from '../fixtures/auth.js'
import { outDir } from '../paths.js'

// 4 行字段：3 行有 fieldKey（表格只收这 3 行），1 行没有 → 用来钉住"只列有键的字段"
const LAYOUT_FIELDS = [
  { id: 1, fieldKey: 'contractNo', label: '合同编号', bindType: 'BOX', page: 1, xPct: 10, yPct: 10, wPct: 20, hPct: 4 },
  { id: 2, fieldKey: 'partyA', label: '甲方', bindType: 'BOX', page: 1, xPct: 10, yPct: 20, wPct: 20, hPct: 4 },
  { id: 3, fieldKey: 'amount', label: '金额', bindType: 'BOX', page: 1, xPct: 10, yPct: 30, wPct: 20, hPct: 4 },
  { id: 4, fieldKey: '', label: '没有键的常量行', bindType: 'BOX', page: 1, xPct: 10, yPct: 40, wPct: 20, hPct: 4 },
]

const PARSE_RESULT = {
  items: [
    { fieldKey: 'contractNo', label: '合同编号', value: 'HT-2026-001', source: 'RULE', confidence: 100, evidence: '合同编号：HT-2026-001', inferred: false },
    { fieldKey: 'partyA', label: '甲方', value: '某某科技有限公司', source: 'AI', confidence: 92, evidence: '甲方', inferred: false },
    { fieldKey: 'amount', label: '金额', value: '123456.00', source: 'AI', confidence: 61, evidence: '', inferred: true },
  ],
  unmatched: ['签订日期', '经办人'],
  inferred: ['amount'],
}

test('三模式录入：模式切换 / 手工填表 / 粘贴识别 / 按值生成（4 断言）', async ({ page, request }) => {
  test.setTimeout(150_000)
  await mkdir(outDir, { recursive: true })

  const auth = await login(request)
  const authHeader = { Authorization: `Bearer ${auth.accessToken}` }
  const templates = (await (await request.fetch(`${API}/document/templates`, { headers: authHeader })).json()).data || []
  if (!templates.length) throw new Error('没有模板，无法测三模式录入')
  const chosen = templates.find((t) => (t.name || '').includes('开题报告')) || templates[0]
  console.log(`模板: ${chosen.id} ${chosen.name}`)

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

  const genBodies = []

  // 路由必须在 goto 之前装
  await page.route('**/layout-fields**', (route) => {
    if (route.request().method() !== 'GET') return route.continue()
    return route.fulfill({ json: { code: 1, msg: 'ok', data: LAYOUT_FIELDS } })
  })
  await page.route('**/parse-text**', (route) =>
    route.fulfill({ json: { code: 1, msg: 'ok', data: PARSE_RESULT } }),
  )
  // B38：生成不再分别调 render-values，统一走 /document/generate
  await page.route('**/document/generate**', (route) => {
    genBodies.push(route.request().postData() || '')
    return route.fulfill({
      json: {
        code: 1,
        msg: 'ok',
        data: {
          fileId: 6,
          fileName: 'B35-stub.pdf',
          steps: [
            { name: 'RENDER', ok: true, skipped: false },
            { name: 'PDF', ok: true, skipped: false },
            { name: 'STAMP', ok: true, skipped: true },
            { name: 'SIGN', ok: true, skipped: false },
            { name: 'VERIFY', ok: true, skipped: false },
          ],
          verify: { valid: true, signer: '张三', certFingerprint: 'A1B2C3D4E5F60718FFEE', message: '验签通过' },
        },
      },
    })
  })
  await page.route('**/seal-schemes**', (route) =>
    route.fulfill({ json: { code: 1, msg: 'ok', data: [{ id: 9101, name: 'E2E 方案', items: [{ sealId: 1 }] }] } }),
  )

  const pickTemplate = async () => {
    await page.locator('.el-select').first().click()
    const drop = page.locator('.el-select-dropdown:visible .el-select-dropdown__item')
    // 按名字选：夹具模板（TPL-E2E / TPL-RIDGE-E2E）会重建且 id 可能更大，列表第一项未必是 chosen
    // 用 code 精确区分：「E2E 模板」与「骑缝 E2E 模板」是子串关系，按 name 会命中错的那张
    // 另外必须等模板列表拉回来（页面加载完会用 templates[0] 兜底，抢在它前面点会被覆盖）
    const opt = drop.filter({ hasText: chosen.code })
    await opt.first().waitFor({ timeout: 10_000 }).catch(() => {})
    if (await opt.count()) await opt.first().click()
    else await drop.first().click()
    await page.waitForTimeout(700)
  }

  try {
    await authState(page, auth)
    await page.goto('/document/workbench')
    await page.locator('.mode-group').waitFor({ timeout: 20_000 })

    // ④ 先钉住 5b：右栏那句提示必须已经不在
    await check('右栏不再出现「方案已自动选中」', async () => {
      const n = await page.getByText('方案已自动选中', { exact: false }).count()
      return { ok: n === 0, detail: `出现次数=${n}` }
    })

    // ① 三模式都在；手工模式选模板后表格行数 = 桩里有 fieldKey 的行数
    const modeTexts = ((await page.locator('.mode-group').textContent()) || '').replace(/\s+/g, '')
    await pickTemplate()
    await page.locator('.mode-group').getByText('手工填写', { exact: true }).click()
    await page.locator('.manual-table .el-table__body tbody tr').first().waitFor({ timeout: 20_000 })
    await page.waitForTimeout(400)
    const manualRows = await page.locator('.manual-table .el-table__body tbody tr').count()
    const manualTags = (await page.locator('.manual-table .el-tag').allTextContents()).map((s) => s.trim())
    await shot('B35-manual.png')
    await check('三模式切换 + 手填表行数与来源列', async () => {
      const hasModes = ['上传单证', '手工填写', '粘贴文本'].every((t) => modeTexts.includes(t))
      const ok = hasModes && manualRows === 3 && manualTags.every((t) => t === '手工')
      return {
        ok,
        detail: `模式=[${modeTexts}] 表行数=${manualRows}（桩 4 行，1 行无 fieldKey）来源标=[${manualTags}]`,
      }
    })

    // ② 粘贴文本：3 项 → 3 行、规则/AI/AI 推断 三个小标、未识别计数 = unmatched 长度
    await page.locator('.mode-group').getByText('粘贴文本', { exact: true }).click()
    await page.locator('.paste-box textarea').fill('合同编号：HT-2026-001\n甲方：某某科技有限公司\n金额：123456.00')
    await page.getByRole('button', { name: '识别', exact: true }).click()
    await page.locator('.paste-table .el-table__body tbody tr').first().waitFor({ timeout: 20_000 })
    await page.waitForTimeout(400)
    const pasteRows = await page.locator('.paste-table .el-table__body tbody tr').count()
    const pasteTags = (await page.locator('.paste-table .el-tag').allTextContents()).map((s) => s.trim())
    const unmatchedText = ((await page.locator('.unmatched-count').textContent()) || '').trim()
    await shot('B35-paste.png')
    await check('粘贴识别：3 行 + 三态来源 + 未识别计数', async () => {
      const srcOk = ['规则', 'AI', 'AI 推断'].every((t) => pasteTags.includes(t))
      const ok = pasteRows === 3 && srcOk && unmatchedText.includes(String(PARSE_RESULT.unmatched.length))
      return { ok, detail: `行数=${pasteRows} 来源标=[${pasteTags}] 未识别="${unmatchedText}"` }
    })

    // ③ 改一个值 → 点生成 → 断言 generate 请求体（B38：四个旧按钮并成一个）
    await page.locator('.paste-table .el-table__body tbody tr').first().locator('input').fill('HT-9')
    await page.waitForTimeout(300)
    await page.getByRole('button', { name: '生成', exact: true }).click()
    await page.waitForTimeout(1200)
    await shot('B35-generated.png')
    await check('生成走 /document/generate（templateId / values / schemeId / sign）', async () => {
      const raw = genBodies[0] || ''
      let body = {}
      try {
        body = JSON.parse(raw)
      } catch {
        // 留空，下面按失败报
      }
      // 桩里模板只有 1 套方案（9101）→ 自动选中；多套/没有才是 null
      const ok =
        !!raw &&
        body.templateId === chosen.id &&
        body.format === 'pdf' &&
        body.schemeId === 9101 &&
        body.sign === true &&
        body.values &&
        body.values.contractNo === 'HT-9'
      return { ok, detail: `请求体=${raw || '（没有发出）'}` }
    })

    const realErrors = errors.filter((e) => e && !/favicon|ResizeObserver/i.test(e))
    if (realErrors.length) console.log(`  JS 异常: ${realErrors.join(' | ')}`)
  } finally {
    // 全桩，没有需要清理的数据
  }

  const failed = results.filter((r) => !r.ok)
  if (failed.length) throw new Error(`${failed.length} 条断言失败: ${failed.map((f) => f.name).join(' / ')}`)
})

