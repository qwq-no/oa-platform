/**
 * B43：移动端基线（壳层抽屉 / 表格内滚 / 弹窗 / 320 冒烟 / 桌面回归）。
 *
 * 登录用真接口（只读），其余只点开弹窗，不提交；不做任何写库。
 * 六个断言对应任务书第 4 节六条，逐条打印 `[PASS]/[FAIL]`（门禁 UI 轴按行计数）。
 */
import { test } from '@playwright/test'
import { mkdir } from 'node:fs/promises'
import { join } from 'node:path'
import { login, authState } from '../fixtures/auth.js'
import { outDir } from '../paths.js'

test.use({ viewport: { width: 375, height: 667 }, hasTouch: true, isMobile: true, deviceScaleFactor: 2 })

test('移动端基线：抽屉 / 表格横滚 / 弹窗 / 320 / 桌面（6 断言）', async ({ page, request }) => {
  test.setTimeout(150_000)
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

  const pageScroll = () => page.evaluate(() => ({
    w: document.scrollingElement.scrollWidth,
    cw: document.scrollingElement.clientWidth,
  }))
  const asideX = async () => (await page.locator('.layout-aside').boundingBox())?.x
  const openDrawer = async () => {
    await page.locator('.menu-toggle').click()
    await page.waitForTimeout(350)
  }

  // ============ 375×667：工作台壳层 ============
  await page.goto('/attendance/checkin')
  await page.locator('.menu-toggle').waitFor()
  await page.waitForTimeout(500)
  await check('375×667：内页无横向溢出，汉堡按钮 44×44，侧栏默认收起', async () => {
    const s = await pageScroll()
    const box = await page.locator('.menu-toggle').boundingBox()
    const x = await asideX()
    const ok = s.w <= s.cw && box.width >= 44 && box.height >= 44 && x + 220 <= 0
    return { ok, detail: `scrollW=${s.w}/${s.cw} 汉堡=${box.width}×${box.height} aside.x=${x}` }
  })

  await check('375×667：点汉堡开抽屉、点遮罩关、点菜单跳转后自动关', async () => {
    await openDrawer()
    const opened = (await asideX()) >= -1 && (await page.locator('.drawer-mask').count()) === 1
    await shot('B43-mobile-drawer.png')

    await page.locator('.drawer-mask').click({ position: { x: 320, y: 300 } })
    await page.waitForTimeout(300)
    const closedByMask = (await page.locator('.drawer-mask').count()) === 0 && (await asideX()) < 0

    await openDrawer()
    await page.locator('.el-menu-item', { hasText: '数据看板' }).first().click()
    await page.waitForURL('**/dashboard', { timeout: 10_000 })
    await page.waitForTimeout(500)
    const closedByRoute = (await page.locator('.drawer-mask').count()) === 0 && (await asideX()) < 0
    return {
      ok: opened && closedByMask && closedByRoute,
      detail: `打开=${opened} 遮罩关=${closedByMask} 路由关=${closedByRoute}`,
    }
  })

  // ============ 员工列表：表格在自己容器里滚 ============
  await page.goto('/employee/list')
  await page.locator('.el-table__row').first().waitFor()
  await page.waitForTimeout(500)
  await check('375×667 员工列表：整页不横滚，表格在 .table-wrap 内横滚', async () => {
    const m = await page.evaluate(() => {
      const w = document.querySelector('.table-wrap')
      const d = document.scrollingElement
      return {
        page: { sw: d.scrollWidth, cw: d.clientWidth },
        wrap: { sw: w.scrollWidth, cw: w.clientWidth },
        rows: document.querySelectorAll('.el-table__row').length,
      }
    })
    const ok = m.page.sw <= m.page.cw && m.wrap.sw > m.wrap.cw && m.rows > 0
    await shot('B43-mobile-table.png')
    return { ok, detail: `页面=${m.page.sw}/${m.page.cw} 表格=${m.wrap.sw}/${m.wrap.cw} rows=${m.rows}` }
  })

  await check('375×667：新增弹窗宽度 ≤ 视口 92%', async () => {
    await page.getByRole('button', { name: '新增', exact: true }).click()
    const dlg = page.locator('.el-dialog')
    await dlg.waitFor()
    await page.waitForTimeout(300)
    const m = await dlg.evaluate((el) => ({ w: el.getBoundingClientRect().width, vw: innerWidth }))
    await shot('B43-mobile-dialog.png')
    return { ok: m.w / m.vw <= 0.92 + 0.005, detail: `弹窗=${m.w.toFixed(1)}px 视口=${m.vw} 占比=${(m.w / m.vw * 100).toFixed(1)}%` }
  })

  // ============ 320×568 冒烟 ============
  await page.setViewportSize({ width: 320, height: 568 })
  await page.goto('/attendance/checkin')
  await page.locator('.menu-toggle').waitFor()
  await page.waitForTimeout(500)
  await check('320×568 冒烟：能加载、无横向溢出、无 JS 异常', async () => {
    const s = await pageScroll()
    const toggle = await page.locator('.menu-toggle').count()
    await shot('B43-mobile-320.png')
    return { ok: s.w <= s.cw && toggle === 1 && errors.length === 0, detail: `scrollW=${s.w}/${s.cw} 汉堡=${toggle} 异常=${errors.join(' | ') || 0}` }
  })

  // ============ 1440×900 桌面回归 ============
  await page.setViewportSize({ width: 1440, height: 900 })
  await page.goto('/attendance/checkin')
  await page.locator('.layout-aside').waitFor()
  await page.waitForTimeout(500)
  await check('1440×900 桌面：侧栏仍 220px、可折到 64px，无横向溢出', async () => {
    const before = (await page.locator('.layout-aside').boundingBox()).width
    const s1 = await pageScroll()
    await page.locator('.aside-collapse').click()
    await page.waitForTimeout(500)
    const after = (await page.locator('.layout-aside').boundingBox()).width
    const s2 = await pageScroll()
    const hamburger = await page.locator('.menu-toggle').count()
    await shot('B43-desktop-1440.png')
    return {
      ok: Math.abs(before - 220) < 1 && Math.abs(after - 64) < 1 && s1.w <= s1.cw && s2.w <= s2.cw && hamburger === 0,
      detail: `宽 ${before}→${after} 页面=${s1.w}/${s1.cw},${s2.w}/${s2.cw} 汉堡=${hamburger}`,
    }
  })

  const failed = results.filter((r) => !r.ok)
  if (failed.length) throw new Error(`${failed.length} 条断言失败: ${failed.map((f) => f.name).join(' / ')}`)
})
