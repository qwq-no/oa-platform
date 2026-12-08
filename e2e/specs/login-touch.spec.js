/**
 * B42：灯绳拖拽的「真触摸」回归。
 *
 * 41 的用例用 page.mouse / 合成 pointer 事件，绕过了浏览器的触摸仲裁，
 * 所以真机上 pointercancel 把拖拽打断时测试仍是绿的。这里全部用 CDP
 * `Input.dispatchTouchEvent`（touchStart/touchMove/touchEnd）发真触摸。
 *
 * 视口故意用 375×480：让页面可滚（scrollHeight > clientHeight），
 * 才能证明「拉灯绳不滚页面」而「灯区外照常滚页面」。
 */
import { test } from '@playwright/test'
import { mkdir } from 'node:fs/promises'
import { join } from 'node:path'
import { outDir } from '../paths.js'

test.use({
  viewport: { width: 375, height: 480 },
  hasTouch: true,
  isMobile: true,
  deviceScaleFactor: 2,
})

test('登录页灯绳：CDP 真触摸拖拽（4 断言）', async ({ page, context }) => {
  test.setTimeout(120_000)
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

  await page.goto('/login')
  await page.locator('.card').waitFor()
  await page.waitForTimeout(700)

  const cdp = await context.newCDPSession(page)
  const touch = (type, x, y) => cdp.send('Input.dispatchTouchEvent', {
    type,
    touchPoints: type === 'touchEnd' ? [] : [{ x, y, radiusX: 6, radiusY: 6, force: 1 }],
  })

  // 一次完整的「按住 → 分步移动 → 松开」，模拟手指而不是瞬移
  const drag = async (x, y, dy, steps = 10) => {
    await touch('touchStart', x, y)
    for (let i = 1; i <= steps; i++) {
      await touch('touchMove', x, y + (dy * i) / steps)
      await page.waitForTimeout(30)
    }
    await touch('touchEnd')
    await page.waitForTimeout(900)
  }

  const onValue = () =>
    page.evaluate(() => getComputedStyle(document.documentElement).getPropertyValue('--on').trim())

  // 诊断数据：命中层是否真的接管了手势 / 页面是否可滚
  // 回退到旧 SVG 命中圆，是为了让「修前」版本也能跑出断言失败而不是直接抛空引用
  const diag = await page.evaluate(() => {
    const layer = document.querySelector('.knob-hit-layer') || document.querySelector('.knob-hit')
    const r = layer.getBoundingClientRect()
    const d = document.scrollingElement
    window.__cancel = 0
    layer.addEventListener('pointercancel', () => { window.__cancel++ })
    const atCenter = document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2)
    return {
      hasLayer: !!document.querySelector('.knob-hit-layer'),
      touchActionLayer: getComputedStyle(layer).touchAction,
      layer: { cx: r.left + r.width / 2, cy: r.top + r.height / 2, w: r.width, h: r.height },
      topElement: atCenter?.className?.baseVal ?? atCenter?.className,
      scrollH: d.scrollHeight,
      clientH: d.clientHeight,
      scrollY: window.scrollY,
    }
  })
  console.log(`  TOUCH diag ${JSON.stringify(diag)}`)

  await check('命中层是 HTML 覆盖层且 touch-action=none，中心点元素就是它', async () => ({
    ok: diag.hasLayer && diag.touchActionLayer === 'none' && String(diag.topElement).includes('knob-hit-layer'),
    detail: `touchAction=${diag.touchActionLayer} top=${diag.topElement} 尺寸=${diag.layer.w.toFixed(0)}×${diag.layer.h.toFixed(0)}`,
  }))

  await check('375×480：拖 20px（未过阈值）不点亮，--on 保持 0', async () => {
    const before = await onValue()
    await drag(diag.layer.cx, diag.layer.cy, 20, 4)
    const after = await onValue()
    const cancel = await page.evaluate(() => window.__cancel)
    return {
      ok: before === '0' && after === '0' && cancel === 0,
      detail: `拖前=${before} 拖后=${after} pointercancel=${cancel}`,
    }
  })

  await check('375×480：灯绳上拖 70px → --on 0→1，且 window.scrollY 保持 0', async () => {
    const before = await onValue()
    const y0 = await page.evaluate(() => window.scrollY)
    await drag(diag.layer.cx, diag.layer.cy, 70, 10)
    const after = await onValue()
    const y1 = await page.evaluate(() => window.scrollY)
    const cancel = await page.evaluate(() => window.__cancel)
    await shot('B42-touch-lit-375x480.png')
    return {
      ok: Math.abs(Number(after) - 1) < 0.02 && y1 === 0 && cancel === 0,
      detail: `--on ${before}→${after} scrollY ${y0}→${y1} pointercancel=${cancel} (scrollH=${diag.scrollH} clientH=${diag.clientH})`,
    }
  })

  await check('375×480：灯区以外上滑 → 页面照常滚动（scrollY > 0）', async () => {
    await page.evaluate(() => window.scrollTo(0, 0))
    await page.waitForTimeout(200)
    await drag(8, 460, -120, 12)
    const y = await page.evaluate(() => window.scrollY)
    await shot('B42-touch-scroll-375x480.png')
    return { ok: y > 0, detail: `拖前 scrollY=0 拖后 scrollY=${y}` }
  })

  const failed = results.filter((r) => !r.ok)
  if (failed.length) throw new Error(`${failed.length} 条断言失败: ${failed.map((f) => f.name).join(' / ')}`)
})
