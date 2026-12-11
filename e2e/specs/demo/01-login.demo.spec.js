/**
 * 演示场景 01（`75`）：登录页台灯 —— 一个有动画的页面。
 *
 * 演什么：开灯/关灯 → 375px 手指拖灯绳（页面不跟着滚）→ 登录进工作台。
 * 用来验证：字幕与描边在**有动画**的页面上看得清、不挡操作；窄屏下字幕不溢出。
 *
 * 这一场**不写数据**：只走登录，不点任何业务按钮。
 */
import { test } from '@playwright/test'
import { prepare, step, dwell, finish, holdOnFailure, shot, saveVideo, demoCfg } from '../../utils/demo.js'
import { waitLampOn } from '../../utils/lamp.js'

test.use({ viewport: { width: 1440, height: 900 } })

const TOTAL = 8

test('01 登录：台灯、手机拖灯绳、进场', async ({ page }) => {
  test.setTimeout(180_000)
  await prepare(page)
  try {
    await page.goto('/login')
    await page.locator('.card').waitFor()
    await page.waitForTimeout(400)

    await step(page, 1, TOTAL, '打开登录页：灯还关着，房间是暗的', page.locator('.card'))

    await step(page, 2, TOTAL, '点一下灯绳 —— 灯亮了', page.locator('.knob-hit-layer'))
    await page.locator('.knob-hit-layer').click()
    const on = await waitLampOn(page, 1, { timeout: 5000 })
    console.log(`  [断言] 开灯 ${on.ok ? 'PASS' : 'FAIL'} ${on.detail}`)
    await shot(page, 'B75-login-lit-1440.png')

    await step(page, 3, TOTAL, '再点一下 —— 灯灭', page.locator('.knob-hit-layer'))
    await page.locator('.knob-hit-layer').click()
    const off = await waitLampOn(page, 0, { timeout: 5000 })
    console.log(`  [断言] 关灯 ${off.ok ? 'PASS' : 'FAIL'} ${off.detail}`)

    await step(page, 4, TOTAL, '切成手机视口 375×667：灯绳要在拇指够得到的地方', page.locator('.knob-hit-layer'))
    await page.setViewportSize({ width: 375, height: 667 })
    await page.reload()
    await page.locator('.card').waitFor()
    await page.waitForTimeout(600)

    await step(page, 5, TOTAL, '手指按住灯绳、往下拖 70px —— 点亮，页面不跟着滚', page.locator('.knob-hit-layer'))
    const knob = await page.evaluate(() => {
      const r = document.querySelector('.knob-group').getBoundingClientRect()
      const d = document.scrollingElement
      return {
        cx: r.left + r.width / 2,
        cy: r.top + r.height / 2,
        scrollY: window.scrollY,
        scrollable: d.scrollHeight > d.clientHeight,
        scrollW: d.scrollWidth,
        clientW: d.clientWidth,
      }
    })
    await page.mouse.move(knob.cx, knob.cy)
    await page.mouse.down()
    await page.mouse.move(knob.cx, knob.cy + 70, { steps: 10 })
    await page.mouse.up()
    const lit = await waitLampOn(page, 1, { timeout: 5000 })
    const after = await page.evaluate(() => window.scrollY)
    console.log(
      `  [断言] 手机拖灯绳 ${lit.ok ? 'PASS' : 'FAIL'} ${lit.detail}；` +
        `scrollY ${knob.scrollY}→${after}；横向溢出 ${knob.scrollW - knob.clientW}px`,
    )
    await shot(page, 'B75-login-375-drag.png')

    await step(page, 6, TOTAL, '在手机上填账号密码（还是那个登录页，没被拖坏）', page.locator('#user'))
    await page.fill('#user', 'EMP0001')
    await page.fill('#pass', '123456')
    await dwell(page)

    await step(page, 7, TOTAL, '点「登录」 —— 笑脸动画开始，等它进系统', page.locator('.btn'))
    await page.locator('.btn').click()
    await page.waitForURL((u) => !/\/login/.test(u.pathname), { timeout: 30_000 })
    await page.locator('.el-menu').first().waitFor()
    await page.waitForTimeout(800)
    console.log(`  [断言] 登录后进入工作台 PASS url=${new URL(page.url()).pathname}`)

    await step(page, 8, TOTAL, '进到系统首屏（签到页）：左边菜单都在', page.locator('.el-menu').first())
    await shot(page, 'B75-login-workbench-375.png')

    await finish(page, '灯能开能关、手机能拖、登录进得去')
  } catch (e) {
    await holdOnFailure(page, e)
  } finally {
    if (demoCfg.videoOn) await saveVideo(page, '01-login').catch((e) => console.log(`  [WARN] 录屏保存失败: ${e.message}`))
  }
})
