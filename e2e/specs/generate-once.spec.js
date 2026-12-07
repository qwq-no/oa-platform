/**
 * B38：工作台单卡片——一个「生成」按钮走完整套流程（`POST /document/generate`）。
 *
 * 零真实写入：`layout-fields`（GET）、`seal-schemes`（GET）、`generate`（POST）全部由
 * `page.route` 桩掉；模板列表走真后端（只读）。断言 7 条（plan 要求 ≥4，另有 3 条钉住
 * 下载、验签信息与失败步骤），格式与既有 spec 一致（gate 数 `[PASS]` 行）。
 */
import { test } from '@playwright/test'
import { mkdir } from 'node:fs/promises'
import { join } from 'node:path'
import { API, login, authState } from '../fixtures/auth.js'
import { outDir } from '../paths.js'

const LAYOUT_FIELDS = [
  { id: 1, fieldKey: 'contractNo', label: '合同编号', bindType: 'BOX', page: 1, xPct: 10, yPct: 10, wPct: 20, hPct: 4 },
  { id: 2, fieldKey: 'amount', label: '金额', bindType: 'BOX', page: 1, xPct: 10, yPct: 20, wPct: 20, hPct: 4 },
]

// 成功：不盖章（方案为空）→ 盖章那步 skipped，其余四步完成
const OK_RESULT = {
  fileId: 8,
  fileName: 'B38-stub.pdf',
  mime: 'application/pdf',
  downloadUrl: '/document/files/8/download',
  steps: [
    { name: 'RENDER', ok: true, skipped: false },
    { name: 'PDF', ok: true, skipped: false },
    { name: 'STAMP', ok: true, skipped: true },
    { name: 'SIGN', ok: true, skipped: false },
    { name: 'VERIFY', ok: true, skipped: false },
  ],
  verify: {
    valid: true,
    signer: '张三',
    certFingerprint: 'A1B2C3D4E5F60718FFEE001122334455',
    signedAt: null,
    message: '验签通过',
  },
}

// 失败：HTTP 400，body.data.steps 里最后一条就是停下的那步（签名）
const FAIL_RESULT = {
  code: 0,
  msg: '一键生成失败：签名',
  data: {
    steps: [
      { name: 'RENDER', ok: true, skipped: false },
      { name: 'PDF', ok: true, skipped: false },
      { name: 'STAMP', ok: false, skipped: false, msg: '签名服务不可用' },
    ],
  },
}

test('单卡片一步生成：一个按钮 / schemeId=null / 五步状态 / 空态（7 断言）', async ({ page, request }) => {
  test.setTimeout(150_000)
  await mkdir(outDir, { recursive: true })

  const auth = await login(request)
  const authHeader = { Authorization: `Bearer ${auth.accessToken}` }
  const templates = (await (await request.fetch(`${API}/document/templates`, { headers: authHeader })).json()).data || []
  if (!templates.length) throw new Error('没有模板，无法测一步生成')
  const chosen = templates[0]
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
  let failNext = false

  // 路由必须在 goto 之前装
  await page.route('**/layout-fields**', (route) => {
    if (route.request().method() !== 'GET') return route.continue()
    return route.fulfill({ json: { code: 1, msg: 'ok', data: LAYOUT_FIELDS } })
  })
  await page.route('**/seal-schemes**', (route) =>
    route.fulfill({ json: { code: 1, msg: 'ok', data: [] } }),
  )
  await page.route('**/document/generate**', (route) => {
    genBodies.push(route.request().postData() || '')
    if (failNext) return route.fulfill({ status: 400, json: FAIL_RESULT })
    return route.fulfill({ json: { code: 1, msg: 'ok', data: OK_RESULT } })
  })

  const pickTemplate = async () => {
    await page.locator('.el-select').first().click()
    await page.locator('.el-select-dropdown:visible .el-select-dropdown__item').first().click()
    await page.waitForTimeout(700)
  }
  const selText = async (sel) => ((await page.locator(sel).textContent().catch(() => '')) || '').trim()

  try {
    await authState(page, auth)
    await page.goto('/document/workbench')
    await page.locator('.mode-group').waitFor({ timeout: 20_000 })

    // ④ 未选模板：方案下拉禁用、占位「先选模板」、且不再有「当前模板还没有印章方案」
    await check('未选模板时方案下拉禁用 + 占位「先选模板」', async () => {
      // Element Plus 2.14 把 is-disabled 放在 .el-select__wrapper 上，有的版本放根节点，两种都认
      const disabled =
        (await page.locator('.scheme-select .el-select__wrapper.is-disabled').count()) === 1 ||
        (await page.locator('.scheme-select.is-disabled').count()) === 1 ||
        (await page.locator('.scheme-select input[disabled]').count()) === 1
      const text = await selText('.scheme-select')
      const stale = await page.getByText('当前模板还没有印章方案', { exact: false }).count()
      return {
        ok: disabled && text.includes('先选模板') && stale === 0,
        detail: `禁用=${disabled} 下拉="${text}" 旧文案=${stale}`,
      }
    })

    // ① 只有一个「生成」按钮，四个旧按钮文案为 0
    await check('只有一个「生成」按钮，四个旧按钮都不在', async () => {
      const genCount = await page.getByRole('button', { name: '生成', exact: true }).count()
      const gone = {}
      for (const t of ['转 PDF', '直接盖章', '签名', '验签']) {
        gone[t] = await page.getByRole('button', { name: t, exact: true }).count()
      }
      const leftovers = Object.entries(gone).filter(([, n]) => n > 0)
      return {
        ok: genCount === 1 && leftovers.length === 0,
        detail: `生成=${genCount} 残留=${JSON.stringify(Object.fromEntries(leftovers))}`,
      }
    })

    // 准备一次可生成的填单：选模板 → 手工模式 → 填两个值
    await pickTemplate()
    await page.locator('.mode-group').getByText('手工填写', { exact: true }).click()
    await page.locator('.manual-table .el-table__body tbody tr').first().waitFor({ timeout: 20_000 })
    await page.locator('.manual-table .el-table__body tbody tr').nth(0).locator('input').fill('HT-9')
    await page.locator('.manual-table .el-table__body tbody tr').nth(1).locator('input').fill('100')
    await page.waitForTimeout(300)

    // ② 不选方案点生成 → schemeId=null / sign=true / values 含填入值
    await page.getByRole('button', { name: '生成', exact: true }).click()
    await page.waitForTimeout(1200)
    await shot('B38-generate.png')
    await check('生成请求体：schemeId=null / sign=true / values 带填值', async () => {
      const raw = genBodies[0] || ''
      let body = {}
      try {
        body = JSON.parse(raw)
      } catch {
        // 留空，下面按失败报
      }
      const ok =
        !!raw &&
        body.templateId === chosen.id &&
        body.schemeId === null &&
        body.sign === true &&
        body.format === 'pdf' &&
        body.values &&
        body.values.contractNo === 'HT-9' &&
        body.values.amount === '100'
      return { ok, detail: `请求体=${raw || '（没有发出）'}` }
    })

    // ③ 桩 steps（含一个 skipped）→ 五个步骤状态都出现，盖章显示「已跳过」
    await check('五个步骤状态都渲染，盖章=已跳过', async () => {
      const n = await page.locator('.step').count()
      const render = ((await page.locator('.step[data-step="RENDER"] .step-state').textContent().catch(() => '')) || '').trim()
      const stamp = ((await page.locator('.step[data-step="STAMP"] .step-state').textContent().catch(() => '')) || '').trim()
      const verifyStep = ((await page.locator('.step[data-step="VERIFY"] .step-state').textContent().catch(() => '')) || '').trim()
      return {
        ok: n === 5 && render === '完成' && stamp === '已跳过' && verifyStep === '完成',
        detail: `步骤数=${n} 渲染="${render}" 盖章="${stamp}" 验签="${verifyStep}"`,
      }
    })

    // ⑤ 成功后给下载按钮（fileId=8 的文件名）
    await check('成功后出现下载按钮并带文件名', async () => {
      const btn = page.getByRole('button', { name: /下载/ }).first()
      const cnt = await page.getByRole('button', { name: /下载/ }).count()
      const text = ((await page.locator('.result').textContent().catch(() => '')) || '').trim()
      return {
        ok: cnt >= 1 && text.includes('B38-stub.pdf'),
        detail: `下载按钮=${cnt} 结果区="${text.slice(0, 80)}"`,
      }
    })

    // ⑥ 验签信息：签名者 + 证书指纹前 16 位
    await check('验签信息显示签名者与证书指纹前 16 位', async () => {
      const text = ((await page.locator('.verify-alert').textContent().catch(() => '')) || '').trim()
      const ok = text.includes('张三') && text.includes('A1B2C3D4E5F60718')
      return { ok, detail: `验签区="${text.slice(0, 120)}"` }
    })

    // ⑦ 失败时该步标红并显示 msg
    failNext = true
    await page.getByRole('button', { name: '生成', exact: true }).click()
    await page.waitForTimeout(1200)
    await shot('B38-failed.png')
    await check('失败步骤标红并显示 msg', async () => {
      const failed = page.locator('.step.is-failed')
      const cnt = await failed.count()
      const text = ((await failed.first().textContent().catch(() => '')) || '').trim()
      const stepName = await failed.first().getAttribute('data-step').catch(() => '')
      return {
        ok: cnt === 1 && stepName === 'STAMP' && text.includes('签名服务不可用'),
        detail: `失败步骤数=${cnt} data-step=${stepName} 文案="${text.slice(0, 80)}"`,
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
