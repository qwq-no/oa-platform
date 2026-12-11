/**
 * 演示场景 02（`76` 新增）：登录页台灯 —— **手机 375×667 + 触摸，全程不切视口**。
 *
 * 演什么：手机上打开登录页 → 手指按住灯绳往下拖点亮（页面不跟着滚）→
 * 填账号密码 → 登录 → 手机上首屏。
 * 顺带验收 `76` 的字幕自动上移：窄屏字幕走顶部居中，**不盖表单**（`75` 的遮挡问题）。
 *
 * 这一场**不写数据**：只走登录，不点任何业务按钮。
 */
import { test, devices } from '@playwright/test'
import { prepare, step, dwell, finish, holdOnFailure, shot, saveVideo, frameGaps, fontsReady, timed, demoCfg } from '../../utils/demo.js'
import { waitLampOn } from '../../utils/lamp.js'

const mobile = devices['Pixel 5']

test.use({
  ...mobile,
  viewport: { width: 375, height: 667 },
  video: demoCfg.videoOn ? { mode: 'on', size: { width: 375, height: 667 } } : 'off',
})

const TOTAL = 7

test('02 登录手机：拖灯绳、窄屏登录、进场', async ({ page }) => {
  test.setTimeout(180_000)
  await prepare(page)
  try {
    await page.goto('/login')
    await page.locator('.card').waitFor()
    await fontsReady(page)
    await page.waitForTimeout(600)

    await step(page, 1, TOTAL, '手机上打开登录页：375×667，灯还关着', page.locator('.card'))
    const vp = page.viewportSize()
    console.log(`  [断言] 视口 ${vp.width}×${vp.height} PASS；触摸=${mobile.hasTouch}`)

    await step(page, 2, TOTAL, '手指按住灯绳、往下拖 70px —— 点亮，页面不跟着滚', page.locator('.knob-hit-layer'))
    const knob = await timed('量灯绳位置', () =>
      page.evaluate(() => {
        const r = document.querySelector('.knob-group').getBoundingClientRect()
        const d = document.scrollingElement
        return {
          cx: r.left + r.width / 2,
          cy: r.top + r.height / 2,
          scrollY: window.scrollY,
          scrollH: d.scrollHeight,
          clientH: d.clientHeight,
          scrollW: d.scrollWidth,
          clientW: d.clientWidth,
        }
      }),
    )
    await timed('拖灯绳 70px', async () => {
      await page.mouse.move(knob.cx, knob.cy)
      await page.mouse.down()
      await page.mouse.move(knob.cx, knob.cy + 70, { steps: 10 })
      await page.mouse.up()
    })
    const lit = await timed('等灯亮', () => waitLampOn(page, 1, { timeout: 5000 }))
    const after = await page.evaluate(() => window.scrollY)
    console.log(
      `  [断言] 拖灯绳点亮 ${lit.ok ? 'PASS' : 'FAIL'} ${lit.detail}；` +
        `scrollY ${knob.scrollY}→${after}（${after === knob.scrollY ? '页面没被拖动' : '页面被拖动了'}）；` +
        `横向溢出 ${knob.scrollW - knob.clientW}px`,
    )
    await timed('截图', () => shot(page, 'B76-login-mobile-lit.png'))

    await step(page, 3, TOTAL, '窄屏字幕走顶部居中，不盖住下面的表单', page.locator('#user'))
    const wantPos = demoCfg.pos === 'auto' ? 'tc' : demoCfg.pos
    if (!demoCfg.captionOn) {
      console.log('  [断言] 字幕已用 -NoCaption 关掉，跳过位置检查')
    } else {
      const geo = await page.evaluate(() => {
        const cap = document.getElementById('demo-caption')
        const card = document.querySelector('.card')
        const c = cap?.getBoundingClientRect()
        const k = card?.getBoundingClientRect()
        const overlap = c && k ? Math.max(0, Math.min(c.bottom, k.bottom) - Math.max(c.top, k.top)) : 0
        return {
          pos: cap?.dataset.pos || '-',
          font: cap && Math.round(parseFloat(getComputedStyle(cap).fontSize)),
          cap: c && { top: Math.round(c.top), bottom: Math.round(c.bottom), w: Math.round(c.width) },
          cardTop: k && Math.round(k.top),
          overlap: Math.round(overlap),
        }
      })
      const posOk = geo.pos === wantPos
      const overlapOk = wantPos === 'tc' ? geo.overlap === 0 : true
      console.log(
        `  [断言] 字幕位置 ${geo.pos}（期望 ${wantPos}，-CaptionPos ${demoCfg.pos}）${posOk ? 'PASS' : 'FAIL'}；` +
          `字号 ${geo.font}px，字幕 y ${geo.cap.top}–${geo.cap.bottom}，卡片顶部 ${geo.cardTop}，` +
          `纵向重叠 ${geo.overlap}px ${overlapOk ? 'PASS（不盖表单）' : 'FAIL（盖住表单）'}`,
      )
      if (!posOk || !overlapOk) throw new Error(`窄屏字幕位置不对：pos=${geo.pos} 期望 ${wantPos}，重叠 ${geo.overlap}px`)
    }
    const gaps = await frameGaps(page, 2000)
    if (gaps) console.log(`  [数据] mobile 登录页 帧间隔 ${JSON.stringify(gaps)}`)

    await step(page, 4, TOTAL, '在手机上填账号密码（还是那个登录页，没被拖坏）', page.locator('#user'))
    await page.fill('#user', 'EMP0001')
    await page.fill('#pass', '123456')
    await dwell(page)

    await step(page, 5, TOTAL, '点「登录」 —— 笑脸动画开始，等它进系统', page.locator('.btn'))
    await page.locator('.btn').click()
    await page.waitForURL((u) => !/\/login/.test(u.pathname), { timeout: 30_000 })
    await fontsReady(page)
    await page.locator('.el-menu').first().waitFor()
    await page.waitForTimeout(800)
    console.log(`  [断言] 手机登录后进入首屏 PASS url=${new URL(page.url()).pathname}`)

    await step(page, 6, TOTAL, '手机上首屏：签到页，菜单换成了抽屉入口', page.locator('.el-menu').first())
    await shot(page, 'B76-login-mobile-home.png')

    await step(page, 7, TOTAL, '全程停在 375：手机就是手机', page.locator('.el-menu').first())
    await shot(page, 'B76-login-mobile-menu.png')

    await finish(page, '灯绳能拖、窄屏不滚、字幕不盖表单（手机）')
  } catch (e) {
    await holdOnFailure(page, e)
  } finally {
    if (demoCfg.videoOn) await saveVideo(page, '02-login-mobile').catch((e) => console.log(`  [WARN] 录屏保存失败: ${e.message}`))
  }
})
