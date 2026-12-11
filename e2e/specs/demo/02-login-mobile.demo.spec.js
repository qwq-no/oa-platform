/**
 * 演示场景 02（`76` 新增，`79` 加抽屉导航）：登录页台灯 —— **手机 375×667 + 触摸**。
 *
 * 演什么：手机上打开登录页 → 手指按住灯绳往下拖点亮（页面不跟着滚）→
 * 填账号密码 → 登录 → 手机上首屏 → **点汉堡打开抽屉式导航，看全菜单** → 收尾。
 * 顺带验收 `76` 的字幕自动上移：窄屏字幕走顶部居中，**不盖表单**（`75` 的遮挡问题）。
 *
 * 这一场**不写数据**：只走登录、只开抽屉，不点任何业务按钮。
 */
import { test, devices } from '@playwright/test'
import {
  prepare, step, dwell, finish, holdOnFailure, shot, saveVideo, frameGaps, fontsReady, timed, demoCfg,
  assertCaptionInsideViewport, blockOffline, captionPos,
} from '../../utils/demo.js'
import { waitLampOn } from '../../utils/lamp.js'

const mobile = devices['Pixel 5']
const MP = { width: 375, height: 667 }

test.use({
  ...mobile,
  viewport: MP,
  video: demoCfg.videoOn ? { mode: 'on', size: MP } : 'off',
})

const TOTAL = 9

test('02 登录手机：拖灯绳、窄屏登录、抽屉导航、进场', async ({ page }) => {
  test.setTimeout(180_000)
  await prepare(page)
  await blockOffline(page)
  try {
    await page.goto('/login')
    await page.locator('.card').waitFor()
    await fontsReady(page)
    await page.waitForTimeout(600)

    await step(page, 1, TOTAL, '手机上打开登录页：375×667，灯还关着', page.locator('.card'))
    const vp = page.viewportSize()
    console.log(`  [断言] 视口 ${vp.width}×${vp.height} PASS；触摸=${mobile.hasTouch}`)
    await assertCaptionInsideViewport(page, '第 1 步')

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
    await timed('截图', () => shot(page, 'B79-login-mobile-lit.png'))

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
      const overlapNote = wantPos === 'tc' ? (overlapOk ? 'PASS（不盖表单）' : 'FAIL（盖住表单）') : '（显式指定位置，不查重叠）'
      console.log(
        `  [断言] 字幕位置 ${geo.pos}（期望 ${wantPos}，-CaptionPos ${demoCfg.pos}）${posOk ? 'PASS' : 'FAIL'}；` +
          `字号 ${geo.font}px，字幕 y ${geo.cap.top}–${geo.cap.bottom}，卡片顶部 ${geo.cardTop}，` +
          `纵向重叠 ${geo.overlap}px ${overlapNote}`,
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

    await step(page, 6, TOTAL, '手机上首屏：签到页，菜单换成了左上角的汉堡入口', page.locator('.el-menu').first())
    await shot(page, 'B79-login-mobile-home.png')

    // 顶部字幕会正好压住汉堡按钮和抽屉第一项，演抽屉时临时挪到右下（-CaptionPos 显式给了就听用户的）
    const autoPos = demoCfg.pos === 'auto'
    await step(page, 7, TOTAL, '点左上角菜单 —— 手机上的导航是抽屉式的', page.locator('.menu-toggle'))
    if (autoPos) await captionPos(page, 'br')
    await page.locator('.menu-toggle').click()
    await page.waitForTimeout(500)

    await step(page, 8, TOTAL, '抽屉里 10 个一级菜单都在：考勤 / 请假 / 文档 / 知识库', page.locator('.layout-aside'))
    // 当前路由在考勤下，抽屉里「考勤管理」默认是展开的（子项占 132px）；收起它，
    // 10 个一级菜单全部落在字幕上方，截图里一个都不被压住
    const keqin = page.locator('.layout-aside .el-sub-menu__title').filter({ hasText: '考勤管理' }).first()
    if (await keqin.isVisible().catch(() => false)) {
      await keqin.click()
      await page.waitForTimeout(400)
    }
    const drawer = await page.evaluate(() => {
      const aside = document.querySelector('.layout-aside')
      const root = aside.querySelector(':scope > .el-menu')
      const r = aside.getBoundingClientRect()
      const top = [...root.querySelectorAll(':scope > li')].map((li) => {
        const b = li.getBoundingClientRect()
        return {
          text: (li.innerText || '').split('\n').map((s) => s.trim()).filter(Boolean).join('/'),
          visible: b.width > 0 && b.height > 0 && b.bottom > 0 && b.top < window.innerHeight,
        }
      })
      return {
        asideX: Math.round(r.x),
        asideW: Math.round(r.width),
        mask: document.querySelectorAll('.drawer-mask').length,
        bodyOverflow: document.body.style.overflow,
        top,
      }
    })
    const visible = drawer.top.filter((x) => x.visible)
    const names = visible.map((x) => x.text.split('/')[0]).filter(Boolean)
    const want = ['考勤', '请假', '文档', '知识库']
    const missing = want.filter((w) => !names.some((n) => n.includes(w)))
    const opened = drawer.mask === 1 && drawer.asideX >= -1 && drawer.asideW > 0
    const ok = opened && visible.length >= 4 && missing.length === 0
    console.log(
      `  [断言] 抽屉 ${opened ? 'PASS' : 'FAIL'}（x=${drawer.asideX}，宽 ${drawer.asideW}，遮罩 ${drawer.mask}，body.overflow=${drawer.bodyOverflow || '-'}）；` +
        `可见顶层菜单 ${visible.length} 项：${names.join(' / ')}${missing.length ? ` 缺 ${missing.join('/')}` : ''} ${ok ? 'PASS' : 'FAIL'}`,
    )
    await shot(page, 'B79-login-mobile-drawer.png')
    if (!ok) throw new Error(`手机抽屉导航不对：可见 ${visible.length} 项 [${names.join(',')}]，缺 ${missing.join('/') || '无'}`)

    // 点遮罩关抽屉，回到底部字幕看结论
    await page.locator('.drawer-mask').click({ position: { x: 340, y: 300 } })
    await page.waitForTimeout(350)
    const closed = await page.evaluate(() => ({
      mask: document.querySelectorAll('.drawer-mask').length,
      asideX: Math.round(document.querySelector('.layout-aside').getBoundingClientRect().x),
      overflow: document.body.style.overflow,
    }))
    console.log(`  [断言] 点遮罩关抽屉 ${closed.mask === 0 && closed.asideX < 0 ? 'PASS' : 'FAIL'}（遮罩 ${closed.mask}，x=${closed.asideX}，body.overflow=${closed.overflow || '-'}）`)

    await step(page, 9, TOTAL, '全程停在 375：手机就是手机，导航点得开也收得回', page.locator('.layout-aside'))
    if (autoPos) await captionPos(page, null)
    await shot(page, 'B79-login-mobile-menu.png')

    await finish(page, '灯绳能拖、窄屏不滚、字幕不盖表单、抽屉导航看得全（手机）')
  } catch (e) {
    await holdOnFailure(page, e)
  } finally {
    if (demoCfg.videoOn) await saveVideo(page, '02-login-mobile').catch((e) => console.log(`  [WARN] 录屏保存失败: ${e.message}`))
  }
})
