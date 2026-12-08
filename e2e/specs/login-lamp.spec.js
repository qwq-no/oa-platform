/**
 * B41：登录页手机端适配 + 台灯三个缺陷的回归。
 *
 * 三档视口（1440×900 / 375×667 / 320×568）＋ 灯绳点击/拖拽 ＋ 登录动画嘴形。
 * 登录接口用 `page.route` 桩掉，不写库、不依赖账号；其余接口不调用。
 * 断言逐条打印 `[PASS]/[FAIL]`（门禁 UI 轴按行计数）。
 */
import { test } from '@playwright/test'
import { mkdir } from 'node:fs/promises'
import { join } from 'node:path'
import { outDir } from '../paths.js'

const VIEWPORTS = {
  mobile: { width: 375, height: 667 },
  small: { width: 320, height: 568 },
}

test('登录页台灯：移动端布局 / 点击 / 拖拽 / 登录动画（12 断言）', async ({ page }) => {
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

  const pageErrors = []
  page.on('pageerror', (e) => pageErrors.push(e.message))

  const onValue = () =>
    page.evaluate(() => getComputedStyle(document.documentElement).getPropertyValue('--on').trim())
  // --on 有 0.9s 过渡，轮询到目标值再断言
  const waitOn = async (want) => {
    const t0 = Date.now()
    let last = ''
    while (Date.now() - t0 < 5000) {
      last = await onValue()
      if (Math.abs(Number(last) - want) < 0.02) return { ok: true, detail: `--on=${last}` }
      await page.waitForTimeout(80)
    }
    return { ok: false, detail: `--on 一直=${last}，期望 ${want}` }
  }
  const metrics = () =>
    page.evaluate(() => {
      const d = document.scrollingElement
      const card = document.querySelector('.card').getBoundingClientRect()
      const knob = document.querySelector('.knob-group').getBoundingClientRect()
      return {
        vw: innerWidth,
        vh: innerHeight,
        scrollWidth: d.scrollWidth,
        clientWidth: d.clientWidth,
        card: { top: card.top, bottom: card.bottom },
        knob: { top: knob.top, bottom: knob.bottom, cx: knob.left + knob.width / 2, cy: knob.top + knob.height / 2, w: knob.width, h: knob.height },
      }
    })

  // ---- 登录接口桩：用于登录动画那一条；其余测试不触发表单提交 ----
  await page.route('**/auth/login', async (route) => {
    await new Promise((r) => setTimeout(r, 200))
    await route.fulfill({
      json: { code: 1, msg: 'ok', data: { accessToken: 'b41-stub-token', user: { id: 1, username: 'EMP0001', realName: 'B41' } } },
    })
  })

  try {
    // ============ 桌面 1440×900 ============
    await page.setViewportSize({ width: 1440, height: 900 })
    await page.goto('/login')
    await page.locator('.card').waitFor()
    await page.waitForTimeout(500)

    await check('桌面 1440×900：卡片与灯绳可见、无横向滚动', async () => {
      const m = await metrics()
      const cardVisible = m.card.top >= 0 && m.card.bottom <= m.vh
      const knobVisible = m.knob.top >= 0 && m.knob.bottom <= m.vh
      const ok = cardVisible && knobVisible && m.scrollWidth <= m.clientWidth
      return { ok, detail: `卡片[${m.card.top.toFixed(0)},${m.card.bottom.toFixed(0)}] 灯绳[${m.knob.top.toFixed(0)},${m.knob.bottom.toFixed(0)}] scrollW=${m.scrollWidth}/${m.clientWidth}` }
    })

    await check('桌面：点灯绳 --on 0→1', async () => {
      const before = await onValue()
      await page.locator('.knob-hit-layer').click()
      const r = await waitOn(1)
      return { ok: before === '0' && r.ok, detail: `点前=${before} ${r.detail}` }
    })
    await shot('B41-desktop-on.png')

    await check('桌面：再点灯绳 --on 1→0', async () => {
      await page.locator('.knob-hit-layer').click()
      const r = await waitOn(0)
      return { ok: r.ok, detail: r.detail }
    })

    // ============ 手机 375×667 ============
    await page.setViewportSize(VIEWPORTS.mobile)
    await page.reload()
    await page.locator('.card').waitFor()
    await page.waitForTimeout(600)
    const m375 = await metrics()

    await check('375×667：无横向滚动', async () => ({
      ok: m375.scrollWidth <= m375.clientWidth,
      detail: `scrollW=${m375.scrollWidth} clientW=${m375.clientWidth}`,
    }))
    await check('375×667：卡片完整在视口内', async () => ({
      ok: m375.card.top >= -1 && m375.card.bottom <= m375.vh + 1,
      detail: `卡片[${m375.card.top.toFixed(0)},${m375.card.bottom.toFixed(0)}] vh=${m375.vh}`,
    }))
    await check('375×667：灯绳中心点在视口内', async () => ({
      ok: m375.knob.cy >= 0 && m375.knob.cy <= m375.vh && m375.knob.cx >= 0 && m375.knob.cx <= m375.vw,
      detail: `灯绳中心=(${m375.knob.cx.toFixed(0)},${m375.knob.cy.toFixed(0)}) 命中区=${m375.knob.w.toFixed(0)}×${m375.knob.h.toFixed(0)}px`,
    }))
    // P2：手指要按得中——命中区按 44px 触控标准反算（修前只有 ~29px）
    await check('375×667：灯绳命中区 ≥44px', async () => ({
      ok: m375.knob.w >= 44 && m375.knob.h >= 44,
      detail: `命中区=${m375.knob.w.toFixed(1)}×${m375.knob.h.toFixed(1)}px`,
    }))
    await shot('B41-mobile-375.png')

    await check('375×667：在灯绳上按下并下移 70px → 点亮，松开不报错', async () => {
      const before = await onValue()
      const { cx, cy } = m375.knob
      await page.mouse.move(cx, cy)
      await page.mouse.down()
      await page.mouse.move(cx, cy + 70, { steps: 10 })
      await page.waitForTimeout(80)
      await page.mouse.up()
      const r = await waitOn(1)
      return { ok: before === '0' && r.ok, detail: `拖前=${before} ${r.detail}` }
    })
    await shot('B41-mobile-lit.png')

    // P2：命中区扩大后，点在视觉圆外（+17px）也应生效
    await check('375×667：点命中区边缘（视觉圆外）也能开关', async () => {
      await page.waitForTimeout(900)
      const b = await page.evaluate(() => {
        const r = document.querySelector('.knob-group').getBoundingClientRect()
        return { cx: r.left + r.width / 2, cy: r.top + r.height / 2 }
      })
      await page.mouse.click(b.cx + 17, b.cy)
      const r = await waitOn(0)
      return { ok: r.ok, detail: `点 (${(b.cx + 17).toFixed(0)},${b.cy.toFixed(0)}) 后 ${r.detail}` }
    })

    // ============ 320×568：窄屏不裁切、可滚到卡片 ============
    await page.setViewportSize(VIEWPORTS.small)
    await page.reload()
    await page.locator('.card').waitFor()
    await page.waitForTimeout(400)
    const m320 = await metrics()
    await check('320×568：无横向滚动，卡片可完整滚入视口', async () => {
      const beforeTop = (await page.evaluate(() => document.querySelector('.card').getBoundingClientRect().top))
      // 显式滚到底：scrollIntoViewIfNeeded 觉得"已部分可见"时可能不动，机器慢时会假红
      await page.evaluate(() => document.querySelector('.card').scrollIntoView({ block: 'end' }))
      await page.waitForTimeout(300)
      const m = await metrics()
      const ok = m.scrollWidth <= m.clientWidth && beforeTop < m.vh && m.card.bottom <= m.vh + 1 && m.card.top >= -1
      return { ok, detail: `scrollW=${m.scrollWidth}/${m.clientWidth} 卡片[${m.card.top.toFixed(0)},${m.card.bottom.toFixed(0)}] vh=${m.vh}` }
    })
    await shot('B41-mobile-320.png')

    // ============ 登录动画：嘴形不飞出脸（P3 回归） ============
    await check('登录成功动画：嘴形路径始终在脸部范围内', async () => {
      await page.setViewportSize({ width: 1440, height: 900 })
      await page.reload()
      await page.locator('.card').waitFor()
      await page.waitForTimeout(400)
      // 灯关着不画脸，先点亮并等摆动结束
      await page.locator('.knob-hit-layer').click()
      await waitOn(1)
      await page.waitForTimeout(2600)
      await page.fill('#user', 'EMP0001')
      await page.fill('#pass', '123456')
      await page.locator('.btn').click()
      const samples = []
      const t0 = Date.now()
      while (Date.now() - t0 < 900) {
        const d = await page.evaluate(() => document.querySelector('.mouth')?.getAttribute('d') || '')
        if (d) samples.push(d)
        await page.waitForTimeout(20)
      }
      let worst = null
      for (const d of samples) {
        const nums = (d.match(/-?\d+(?:\.\d+)?/g) || []).map(Number)
        for (let i = 0; i + 1 < nums.length; i += 2) {
          const x = nums[i]
          const y = nums[i + 1]
          if (x < 150 || x > 210 || y < 160 || y > 195) {
            worst = { d, x, y }
            break
          }
        }
        if (worst) break
      }
      await shot('B41-login-happy.png')
      return {
        ok: samples.length > 10 && !worst,
        detail: worst
          ? `嘴形飞出脸部：(${worst.x},${worst.y}) d=${worst.d}`
          : `采样 ${samples.length} 帧，坐标都在脸部范围内`,
      }
    })

    await check('全程无 JS 异常', async () => ({
      ok: pageErrors.length === 0,
      detail: pageErrors.join(' | '),
    }))
  } finally {
    // 全部是桩接口，无真实写入需要清理
  }

  const failed = results.filter((r) => !r.ok)
  if (failed.length) throw new Error(`${failed.length} 条断言失败: ${failed.map((f) => f.name).join(' / ')}`)
})
