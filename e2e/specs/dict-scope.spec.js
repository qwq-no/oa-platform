/**
 * B26：字段字典按模板（读/存/复制）。
 *
 * ① 只读：接口拿「订舱托书」字典条数 N → 打开弹窗，表格行数 = N，且 GET 请求带 templateId、不带 docType；
 * ② 保存请求被桩掉（不落库），断言请求体带 templateId；
 * ③ 复制请求被桩掉，勾 2 条 → 确认 → 断言 body.confirm === true、selectedIds.length === 2。
 */
import { test } from '@playwright/test'
import { mkdir } from 'node:fs/promises'
import { join } from 'node:path'
import { API, login, authState } from '../fixtures/auth.js'
import { outDir } from '../paths.js'

test('字段字典：按模板读 / 存 / 复制（3 断言）', async ({ page, request }) => {
  test.setTimeout(120_000)
  await mkdir(outDir, { recursive: true })

  const auth = await login(request)
  const authHeader = { Authorization: `Bearer ${auth.accessToken}` }
  const templates = (await (await request.fetch(`${API}/document/templates`, { headers: authHeader })).json()).data || []
  if (!templates.length) throw new Error('没有模板，无法测字段字典')
  const target = templates.find((t) => t.name.includes('订舱托书')) || templates[0]
  const source = templates.find((t) => t.id !== target.id && t.name.includes('开题报告'))
    || templates.find((t) => t.id !== target.id)
  const dictOf = async (id) => {
    const r = await request.fetch(`${API}/document/field-dict?templateId=${id}`, { headers: authHeader })
    return (await r.json())?.data || []
  }
  const targetDict = await dictOf(target.id)
  const targetCount = targetDict.length
  console.log(`目标模板: ${target.name}（${targetCount} 条字典）｜源模板: ${source.name}`)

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

  const dictGets = []
  page.on('request', (r) => {
    if (r.method() === 'GET' && r.url().includes('/field-dict')) dictGets.push(r.url())
  })

  const saveBodies = []
  const copyBodies = []
  // 桩：保存与复制都不落库；GET 照常走真后端（只读）
  await page.route('**/field-dict**', async (route) => {
    const req = route.request()
    const path = new URL(req.url()).pathname
    if (req.method() === 'POST' && path.endsWith('/field-dict')) {
      saveBodies.push(req.postData() || '')
      return route.fulfill({ json: { code: 1, msg: 'ok', data: null } })
    }
    return route.continue()
  })
  await page.route('**/dict/copy-from/**', async (route) => {
    copyBodies.push(route.request().postData() || '')
    return route.fulfill({
      json: { code: 1, msg: 'ok', data: { copied: 2, merged: 0, skipped: 0, copiedIds: [1, 2], skippedIds: [] } },
    })
  })

  try {
    await authState(page, auth)
    await page.goto('/document/settings')
    await page.locator('.tpl-item').first().waitFor()
    await page.locator('.tpl-item').filter({ hasText: target.name }).first().click()
    await page.waitForTimeout(1200)

    const pane = page.locator('.el-tab-pane:visible')
    await pane.getByRole('button', { name: '字段字典', exact: true }).click()
    await page.waitForTimeout(1200)
    const dictDialog = page.locator('.el-dialog:visible').last()
    const dictRowsUi = dictDialog.locator('.el-table__body tbody tr')

    const rowsUi = await dictRowsUi.count()
    const firstGet = dictGets.find((u) => u.includes(`templateId=${target.id}`)) || ''
    await shot('B26-dict-by-template.png')
    await check('字典弹窗按模板读：行数 = 接口条数、GET 带 templateId 不带 docType', async () => ({
      ok: rowsUi === targetCount && !!firstGet && !dictGets.some((u) => u.includes('docType=')),
      detail: `rows=${rowsUi} api=${targetCount} url=${firstGet}`,
    }))

    // ② 改一行 → 保存（POST 被桩，不落库）
    const newKey = `e2eDict${Date.now()}`
    await dictRowsUi.first().locator('input').first().fill(newKey)
    await dictDialog.getByRole('button', { name: '保存', exact: true }).click()
    await page.waitForTimeout(1200)
    const lastSave = saveBodies.length ? JSON.parse(saveBodies[saveBodies.length - 1]) : {}
    await check('保存请求体带 templateId、不再发 docType', async () => ({
      ok: lastSave.templateId === target.id && lastSave.docType === undefined,
      detail: `body=${JSON.stringify(lastSave)}`,
    }))

    // ③ 复制：重新打开字典弹窗 → 从其他模板复制 → 勾 2 条 → 确认
    if (!(await page.locator('.el-dialog:visible').count())) {
      await pane.getByRole('button', { name: '字段字典', exact: true }).click()
      await page.waitForTimeout(800)
    }
    const dictDialog2 = page.locator('.el-dialog:visible').last()
    await dictDialog2.getByRole('button', { name: '从其他模板复制', exact: true }).click()
    await page.waitForTimeout(600)
    const copyDialog = page.locator('.el-dialog:visible').last()
    await copyDialog.locator('.el-select').first().click()
    await page.waitForTimeout(400)
    await page.locator('.el-select-dropdown:visible .el-select-dropdown__item')
      .filter({ hasText: source.name }).first().click()
    await page.waitForTimeout(1200)
    const copyRows = copyDialog.locator('.el-table__body tbody tr')
    for (let i = 0; i < 2; i++) {
      await copyRows.nth(i).locator('.el-checkbox').first().click()
      await page.waitForTimeout(150)
    }
    await shot('B26-copy-select.png')
    await copyDialog.getByRole('button', { name: /确认复制/ }).click()
    await page.waitForTimeout(500)
    await page.locator('.el-message-box__btns').getByRole('button', { name: '确认', exact: true }).click()
    await page.waitForTimeout(1000)
    const lastCopy = copyBodies.length ? JSON.parse(copyBodies[copyBodies.length - 1]) : {}
    await check('复制请求带 confirm=true 与 2 个 selectedIds', async () => ({
      ok: lastCopy.confirm === true && Array.isArray(lastCopy.selectedIds) && lastCopy.selectedIds.length === 2,
      detail: `body=${JSON.stringify(lastCopy)}`,
    }))
  } finally {
    // 全程桩掉写接口，零数据库写入，无需清理
  }

  const failed = results.filter((r) => !r.ok)
  if (failed.length) throw new Error(`${failed.length} 条断言失败: ${failed.map((f) => f.name).join(' / ')}`)
})
