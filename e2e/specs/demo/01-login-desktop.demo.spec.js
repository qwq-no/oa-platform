/**
 * 演示场景 01（`76` 拆分）：登录页台灯 —— **桌面，全程不切视口**。
 *
 * 演什么：暗着的登录页 → 点灯绳开灯 → 灯亮着量 2 秒帧间隔 → 再点关灯 → 登录 → 首屏。
 * 为什么拆：`75` 把 1440 和 375 混在一个场景里（第 4 步 `setViewportSize`），
 * 看着不连贯；`76` 起**一个 spec = 一个设备**（计划 `76` §一）。
 * `79` 起视口不再写死 1440×900：由 `demo.ps1` 按主屏工作区算好注入
 * （1080p/125% 下 900 高的窗口会被屏幕切掉，右下角字幕就看不见了）。
 *
 * 这一场**不写数据**：只走登录，不点任何业务按钮。
 */
import { test } from '@playwright/test'
import {
  prepare, step, dwell, finish, holdOnFailure, shot, saveVideo, frameGaps, fontsReady, timed, demoCfg,
  assertCaptionInsideViewport, blockOffline,
} from '../../utils/demo.js'
import { waitLampOn } from '../../utils/lamp.js'

test.use({
  viewport: demoCfg.viewport,
  video: demoCfg.videoOn ? { mode: 'on', size: demoCfg.viewport } : 'off',
})

const TOTAL = 8

test('01 登录桌面：台灯、开与关、进场', async ({ page }) => {
  test.setTimeout(180_000)
  await prepare(page)
  await blockOffline(page)
  try {
    await page.goto('/login')
    await page.locator('.card').waitFor()
    await fontsReady(page)
    await page.waitForTimeout(400)

    await step(page, 1, TOTAL, `打开登录页：${demoCfg.viewport.width}×${demoCfg.viewport.height}，灯还关着，房间是暗的`, page.locator('.card'))
    console.log(`  [断言] 视口 ${JSON.stringify(demoCfg.viewport)}，主屏工作区 ${demoCfg.work ? `${demoCfg.work.width}×${demoCfg.work.height}` : '未知'}`)
    await assertCaptionInsideViewport(page, '第 1 步')

    await step(page, 2, TOTAL, '点一下灯绳 —— 灯亮了（表单这时才能填）', page.locator('.knob-hit-layer'))
    await page.locator('.knob-hit-layer').click()
    const on = await waitLampOn(page, 1, { timeout: 5000 })
    console.log(`  [断言] 开灯 ${on.ok ? 'PASS' : 'FAIL'} ${on.detail}`)
    await shot(page, 'B79-login-desktop-lit.png')

    await step(page, 3, TOTAL, '灯亮着，量 2 秒帧间隔：看是页面真卡，还是演示放慢')
    const gaps = await frameGaps(page, 2000)
    if (gaps) console.log(`  [数据] desktop 登录页 帧间隔 ${JSON.stringify(gaps)}`)

    await step(page, 4, TOTAL, '再点一下 —— 灯灭，表单变回不可填', page.locator('.knob-hit-layer'))
    await page.locator('.knob-hit-layer').click()
    const off = await waitLampOn(page, 0, { timeout: 5000 })
    console.log(`  [断言] 关灯 ${off.ok ? 'PASS' : 'FAIL'} ${off.detail}`)

    await step(page, 5, TOTAL, '把灯点回来，填账号密码', page.locator('.knob-hit-layer'))
    await page.locator('.knob-hit-layer').click()
    await waitLampOn(page, 1, { timeout: 5000 })
    await page.fill('#user', 'EMP0001')
    await page.fill('#pass', '123456')
    await dwell(page)

    await step(page, 6, TOTAL, '点「登录」 —— 笑脸动画开始，等它进系统', page.locator('.btn'))
    await timed('点登录（等按钮可点+点击）', () => page.locator('.btn').click())
    await timed('等跳转出登录页', () => page.waitForURL((u) => !/\/login/.test(u.pathname), { timeout: 30_000 }))
    await timed('等字体', () => fontsReady(page))
    await timed('等菜单挂载', () => page.locator('.el-menu').first().waitFor())
    await page.waitForTimeout(800)
    console.log(`  [断言] 登录后进入首屏 PASS url=${new URL(page.url()).pathname}`)

    await step(page, 7, TOTAL, '进到系统首屏（签到页）：左边菜单都在', page.locator('.el-menu').first())
    await shot(page, 'B79-login-desktop-home.png')

    await step(page, 8, TOTAL, '全程没切过视口：桌面就是桌面', page.locator('.el-menu').first())
    await shot(page, 'B79-login-desktop-menu.png')

    await finish(page, '开灯能填、关灯不能填、登录进得去（桌面）')
  } catch (e) {
    await holdOnFailure(page, e)
  } finally {
    if (demoCfg.videoOn) await saveVideo(page, '01-login-desktop').catch((e) => console.log(`  [WARN] 录屏保存失败: ${e.message}`))
  }
})
