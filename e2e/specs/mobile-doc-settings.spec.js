/**
 * B45：文档设置页手机端（模板栏抽屉 + 表格横滚不固定操作列 + 预览/表格堆叠）。
 *
 * 只读真实接口：选模板、切页签；不保存、不识别、不写库。
 * 六条断言与任务书一致，逐条打印 `[PASS]/[FAIL]`（门禁 UI 轴按行计数）。
 */
import { test } from '@playwright/test'
import { mkdir } from 'node:fs/promises'
import { join } from 'node:path'
import { login, authState } from '../fixtures/auth.js'
import { outDir } from '../paths.js'

test.use({ viewport: { width: 375, height: 667 }, hasTouch: true, isMobile: true, deviceScaleFactor: 2 })

test('文档设置手机端：模板抽屉 / 表格不固定操作列 / 堆叠 / 320 / 桌面（6 断言）', async ({ page, request }) => {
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

  const auth = await login(request)
  await authState(page, auth)

  const metrics = () => page.evaluate(() => {
    const wrap = document.querySelector('.pane-fields .table-wrap')
    const sc = wrap?.querySelector('.el-scrollbar__wrap')
    const prev = document.querySelector('.pane-fields .preview-col')?.getBoundingClientRect()
    const fields = document.querySelector('.pane-fields .fields-col')?.getBoundingClientRect()
    const d = document.scrollingElement
    return {
      page: { sw: d.scrollWidth, cw: d.clientWidth },
      prev: prev ? { bottom: prev.bottom, right: prev.right, w: prev.width } : null,
      fields: fields ? { top: fields.top, left: fields.left, w: fields.width } : null,
      table: sc ? { sw: sc.scrollWidth, cw: sc.clientWidth } : null,
      fixedRight: document.querySelectorAll('.pane-fields .el-table-fixed-column--right').length,
    }
  })

  await page.goto('/document/settings')
  await page.locator('.tpl-item').first().waitFor({ timeout: 20_000 })
  await page.waitForTimeout(1000)

  await check('375×667：无横向溢出，模板栏收起，按钮 44 高、占满内容宽', async () => {
    const m = await metrics()
    const col = await page.locator('.tpl-col').boundingBox()
    const btn = await page.locator('.tpl-trigger').boundingBox()
    const label = await page.locator('.tpl-trigger-label').textContent()
    await shot('B45-settings-fields.png')
    return {
      ok: m.page.sw <= m.page.cw && col.x + col.width <= 0 && btn.width >= 300 && btn.height >= 44 && !!label,
      detail: `页面=${m.page.sw}/${m.page.cw} 模板栏x=${col.x} 按钮=${btn.width.toFixed(0)}×${btn.height}`,
    }
  })

  await check('375×667：点按钮开抽屉、点模板后自动关且按钮文案更新', async () => {
    await page.locator('.tpl-trigger').click()
    await page.waitForTimeout(350)
    const open = (await page.locator('.tpl-col').boundingBox()).x >= -1
    const mask = await page.locator('.tpl-mask').count()
    await shot('B45-settings-drawer.png')

    const before = await page.locator('.tpl-trigger-label').textContent()
    await page.locator('.tpl-item').nth(1).click()
    await page.waitForTimeout(1800)
    const after = await page.locator('.tpl-trigger-label').textContent()
    const closed = (await page.locator('.tpl-col').boundingBox()).x + 280 <= 0 && (await page.locator('.tpl-mask').count()) === 0
    await shot('B45-settings-selected.png')
    return {
      ok: open && mask === 1 && closed && before !== after,
      detail: `打开=${open} mask=${mask} 关闭=${closed} 文案=${before}→${after}`,
    }
  })

  await check('375×667：预览与字段区上下堆叠，表格内滚且无 fixed 右列', async () => {
    const m = await metrics()
    await shot('B45-settings-stacked.png')
    return {
      ok: m.page.sw <= m.page.cw && m.fields.top >= m.prev.bottom - 1
        && m.table.sw > m.table.cw && m.fixedRight === 0
        && Math.abs(m.fields.w - m.prev.w) < 2,
      detail: `预览底=${m.prev.bottom.toFixed(0)} 表格顶=${m.fields.top.toFixed(0)} 宽=${m.prev.w.toFixed(0)}/${m.fields.w.toFixed(0)} 表=${m.table.sw}/${m.table.cw} fixed=${m.fixedRight}`,
    }
  })

  await check('375×667 印章位置页签：整页不横滚，表格内部横滚', async () => {
    await page.locator('.el-tabs__item', { hasText: '印章位置' }).click()
    await page.waitForTimeout(800)
    const m = await page.evaluate(() => {
      const d = document.scrollingElement
      const sc = document.querySelector('.pane-seal .table-wrap .el-scrollbar__wrap')
      return {
        page: { sw: d.scrollWidth, cw: d.clientWidth },
        table: sc ? { sw: sc.scrollWidth, cw: sc.clientWidth } : null,
      }
    })
    await shot('B45-settings-seal.png')
    return { ok: m.page.sw <= m.page.cw && m.table.sw > m.table.cw, detail: `页面=${m.page.sw}/${m.page.cw} 表=${m.table.sw}/${m.table.cw}` }
  })

  await check('320×568 冒烟：能开抽屉、无横向溢出、无 JS 异常', async () => {
    await page.setViewportSize({ width: 320, height: 568 })
    await page.waitForTimeout(400)
    await page.locator('.tpl-trigger').click()
    await page.waitForTimeout(350)
    const drawer = (await page.locator('.tpl-col').boundingBox()).x >= -1
    await page.locator('.tpl-mask').click({ position: { x: 300, y: 300 } })
    await page.waitForTimeout(300)
    const s = await page.evaluate(() => ({ sw: document.scrollingElement.scrollWidth, cw: document.scrollingElement.clientWidth }))
    await shot('B45-settings-320.png')
    return { ok: drawer && s.sw <= s.cw && errors.length === 0, detail: `抽屉=${drawer} 页面=${s.sw}/${s.cw} 异常=${errors.join(' | ') || 0}` }
  })

  await check('1440×900 桌面回归：模板栏在文档流、无切换按钮、右列仍 fixed', async () => {
    await page.setViewportSize({ width: 1440, height: 900 })
    await page.goto('/document/settings')
    await page.locator('.tpl-item').first().waitFor()
    await page.waitForTimeout(1000)
    const col = await page.locator('.tpl-col').boundingBox()
    const m = await metrics()
    const trigger = await page.locator('.tpl-trigger').count()
    await shot('B45-settings-desktop.png')
    return {
      ok: col.x > 0 && col.width > 150 && trigger === 0 && m.fixedRight > 0
        && m.fields.left >= m.prev.right - 1 && m.page.sw <= m.page.cw,
      detail: `模板栏x=${col.x.toFixed(0)} 宽=${col.width.toFixed(0)} 按钮=${trigger} fixed=${m.fixedRight} 预览右=${m.prev.right.toFixed(0)} 字段左=${m.fields.left.toFixed(0)}`,
    }
  })

  const failed = results.filter((r) => !r.ok)
  if (failed.length) throw new Error(`${failed.length} 条断言失败: ${failed.map((f) => f.name).join(' / ')}`)
})
