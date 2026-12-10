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
import { lampOn, waitLampOn, waitFonts } from '../utils/lamp.js'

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
      // 绿了也打 detail：B68 验收要看 320 档每次量到的卡片/视口数字与采样帧数
      console.log(`  [${ok ? 'PASS' : 'FAIL'}] ${name}${detail ? '  ' + detail : ''}`)
      results.push({ name, ok })
    })
  }
  const shot = async (name) => {
    // 截图只是证据：并发跑时页面忙可能超时（B68），失败只告警，不拖红断言
    try {
      await page.screenshot({ path: join(outDir, name) })
      console.log(`  截图: ${join(outDir, name)}`)
    } catch (e) {
      console.log(`  [WARN] 截图失败（不影响断言）: ${name} ${e.message.split('\n')[0]}`)
    }
  }

  const pageErrors = []
  page.on('pageerror', (e) => pageErrors.push(e.message))

  const onValue = () => lampOn(page)
  // --on 有 0.9s 过渡，轮询到目标值再断言（B68：不再赌固定等待时长）
  const waitOn = (want) => waitLampOn(page, want, { timeout: 5000 })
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
    // 320 档最窄：Noto Sans/Serif SC 分片没换完前文字换行数不同，卡片高 325/331 差几像素
    //（B57/B51 同一条，B68 定论），所以先等字体再量
    await waitFonts(page)

    await check('320×568：无横向滚动，卡片可完整滚入视口', async () => {
      // 两种合法形态（都不是放宽容差，vh+1 不变）：
      //   ①静止时就完整可见；②页面可滚，滚到底后完整可见。
      // 都不成立才算产品裁切，由调用方如实报红。
      let m = await metrics()
      let how = '静止时完整可见'
      let ok = m.scrollWidth <= m.clientWidth && m.card.top >= -1 && m.card.bottom <= m.vh + 1
      if (!ok) {
        await page.evaluate(() => window.scrollTo(0, document.scrollingElement.scrollHeight))
        await page.waitForTimeout(300)
        m = await metrics()
        const canScroll = await page.evaluate(() => {
          const d = document.scrollingElement
          return d.scrollHeight > d.clientHeight
        })
        ok = m.scrollWidth <= m.clientWidth && canScroll && m.card.top >= -1 && m.card.bottom <= m.vh + 1
        how = canScroll ? '滚到底后完整可见' : '页面不可滚（产品裁切）'
      }
      return { ok, detail: `scrollW=${m.scrollWidth}/${m.clientWidth} 卡片[${m.card.top.toFixed(0)},${m.card.bottom.toFixed(0)}] vh=${m.vh} ${how}` }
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
      // 采样必须在页面内按帧做：并发跑时每次 evaluate 往返要 100ms+，
      // 900ms 只能采到 5~10 帧，`samples.length > 10` 会偶发红（B68）。
      // 这里改成 rAF 连续采 1200ms，样本只多不少，判定条件（>10 帧、坐标都在脸部）
      // 一个字没放宽。
      const samples = await page.evaluate(
        () =>
          new Promise((resolve) => {
            const out = []
            const t0 = performance.now()
            const timer = setTimeout(() => resolve(out), 3000)
            const tick = () => {
              const d = document.querySelector('.mouth')?.getAttribute('d') || ''
              if (d) out.push(d)
              if (performance.now() - t0 < 1200) requestAnimationFrame(tick)
              else {
                clearTimeout(timer)
                resolve(out)
              }
            }
            tick()
          }),
      )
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
