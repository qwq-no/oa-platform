/**
 * 演示套件（`75` 起，`76` 加节奏预设与测量）的公共工具：
 * 字幕、点击高亮、步骤节奏、失败保持、录屏、每步耗时、帧间隔采样。
 *
 * 设计约束（计划 `75` §二）：**观感参数一律从环境变量读**，由 `e2e/demo.ps1`
 * 注入；本文件不写死任何时长，改观感不用改代码。
 * 计划 `76` §二：卡顿先量再改 —— 每步耗时 / 帧间隔 / 停顿占比，都在这里量。
 */
import { mkdir } from 'node:fs/promises'
import { join, resolve, isAbsolute } from 'node:path'
import { repoRoot } from '../paths.js'

const flag = (v, d = true) => (v === undefined || v === '' ? d : !['0', 'false', 'no'].includes(String(v).toLowerCase()))
const int = (v, d) => (v === undefined || v === '' || Number.isNaN(Number(v)) ? d : Math.round(Number(v)))
const dirOf = (v, d) => (v ? (isAbsolute(v) ? v : resolve(repoRoot, v)) : resolve(repoRoot, d))
/** `1440x752` → `{ width, height }`；解析不出来返回 null（调用方给默认值） */
const sizeOf = (v) => {
  const m = /^\s*(\d{3,4})\s*[xX×]\s*(\d{3,4})\s*$/.exec(String(v || ''))
  return m ? { width: Number(m[1]), height: Number(m[2]) } : null
}

/** 节奏预设（计划 `76` §二.2）：显式 `-SlowMo/-Dwell` 由 demo.ps1 注入，优先于预设 */
const PACES = {
  calm: { slowMo: 500, dwellMs: 900 },
  normal: { slowMo: 200, dwellMs: 600 },
  fast: { slowMo: 80, dwellMs: 300 },
}
const pace = String(process.env.DEMO_PACE || 'normal').toLowerCase()
const preset = PACES[pace] || PACES.normal

export const demoCfg = {
  headless: flag(process.env.DEMO_HEADLESS, false),
  pace,
  slowMo: int(process.env.DEMO_SLOWMO, preset.slowMo),
  dwellMs: int(process.env.DEMO_DWELL, preset.dwellMs),
  captionOn: flag(process.env.DEMO_CAPTION, true),
  highlightOn: flag(process.env.DEMO_HIGHLIGHT, true),
  failHoldMs: int(process.env.DEMO_FAIL_HOLD, 10000),
  /** `auto` = 窄屏（<768）顶部居中、宽屏右下（`76` 验收发现的遮挡问题） */
  pos: process.env.DEMO_CAPTION_POS || 'auto',
  scale: Number(process.env.DEMO_CAPTION_SCALE || 1),
  videoOn: flag(process.env.DEMO_VIDEO, false),
  execApproval: flag(process.env.DEMO_EXEC_APPROVAL, false),
  /**
   * 关键帧截图默认**关**（`76` 诊断结论）：登录页首帧截图要 7.2s（`75` 每次都在拍），
   * 现场演示会看到画面定住 —— 要留证据时加 `-Shot`。
   */
  shotOn: flag(process.env.DEMO_SHOT, false),
  /** 自测用：在第 N 步故意抛错，验证「失败停在现场」这条链路（正常演示不传） */
  failAtStep: int(process.env.DEMO_STEP_FAIL, 0),
  videoDir: dirOf(process.env.DEMO_VIDEO_DIR, 'docs/evidence/demo'),
  shotDir: dirOf(process.env.DEMO_SHOT_DIR, 'docs/evidence/B79'),
  /** 视口（计划 `79` §一）：由 demo.ps1 按主屏工作区算好注入，spec 一律用它，不再写死 1440×900 */
  viewport: sizeOf(process.env.DEMO_VIEWPORT) || { width: 1440, height: 900 },
  /** 主屏工作区（读不到时为 null）：用来断言窗口真的没超出屏幕 */
  work: sizeOf(process.env.DEMO_WORK),
  /** 拦掉外网（验证字体等不到也不卡演示） */
  offline: flag(process.env.DEMO_OFFLINE, false),
  /** 把外网请求人为拖慢 N 毫秒再断（模拟慢网/外链字体卡住） */
  slowFontMs: int(process.env.DEMO_SLOW_FONT, 0),
  /** 等字体的上限（`0` = 无限等，用来复现 `79` 之前的旧行为做对比） */
  fontWaitMs: int(process.env.DEMO_FONT_WAIT, 800),
  /** 计划 `99`：录屏时跳过登录页/退出登录（接口注入会话，现场演示默认仍走真实登录） */
  skipLogin: flag(process.env.DEMO_SKIP_LOGIN, false),
}

export const paramLine = () =>
  `headless=${demoCfg.headless} pace=${demoCfg.pace}(slowMo=${demoCfg.slowMo} dwell=${demoCfg.dwellMs})` +
  ` caption=${demoCfg.captionOn}(${demoCfg.pos} x${demoCfg.scale}) highlight=${demoCfg.highlightOn}` +
  ` failHold=${demoCfg.failHoldMs} video=${demoCfg.videoOn} shot=${demoCfg.shotOn} execApproval=${demoCfg.execApproval}` +
  ` skipLogin=${demoCfg.skipLogin}`

/**
 * 在每个导航前注入字幕层。用 `addInitScript` 而不是一次性注入，
 * 是因为登录这一场会跳转页面，跳完字幕得还在。
 */
export async function prepare(page) {
  if (demoCfg.shotOn) await mkdir(demoCfg.shotDir, { recursive: true })
  else console.log('  [关键帧] 未开 -Shot（截图很贵，默认不拍；要证据时加 -Shot）')
  if (demoCfg.videoOn) await mkdir(demoCfg.videoDir, { recursive: true })
  if (!demoCfg.captionOn) return
  await page.addInitScript(
    ({ pos, scale }) => {
      const POS = {
        br: { right: '24px', bottom: '24px' },
        bl: { left: '24px', bottom: '24px' },
        tc: { left: '50%', top: '24px', transform: 'translateX(-50%)' },
      }
      // `auto`：窄屏顶居中（不盖表单），宽屏右下；窄屏字号再降一档（18→14px），少占地方
      // `override`（计划 `79` §二）：个别步骤临时换位（比如手机演抽屉时顶部会被字幕挡住）
      let override = null
      const pick = (p) => {
        const want = override || p
        return want === 'auto' ? (window.innerWidth < 768 ? 'tc' : 'br') : want
      }
      const fontOf = () => Math.round(18 * scale * (window.innerWidth < 768 ? 0.8 : 1))
      const place = (el) => {
        const spec = POS[pick(pos)] || POS.br
        el.style.left = el.style.right = el.style.top = el.style.bottom = 'auto'
        el.style.transform = 'none'
        for (const k of Object.keys(spec)) el.style[k] = spec[k]
        el.style.fontSize = `${fontOf()}px`
        el.dataset.pos = pick(pos)
      }
      const mount = () => {
        if (!document.body) return null
        let el = document.getElementById('demo-caption')
        if (!el) {
          el = document.createElement('div')
          el.id = 'demo-caption'
          el.style.cssText =
            'position:fixed;z-index:2147483647;pointer-events:none;' +
            `font:600 ${Math.round(18 * scale)}px/1.45 "Noto Sans SC","Microsoft YaHei",system-ui,sans-serif;` +
            'color:#fff;background:rgba(17,24,39,.88);padding:10px 16px;border-radius:10px;' +
            'box-shadow:0 6px 24px rgba(0,0,0,.3);max-width:min(760px,86vw);' +
            'transition:opacity .25s ease;opacity:0;white-space:pre-wrap;'
          document.body.appendChild(el)
          window.addEventListener('resize', () => place(el))
        }
        place(el)
        return el
      }
      // 字幕只改文本、不重建节点（计划 `76` §二.3）
      window.__demoCaption = (text) => {
        const el = mount()
        if (!el) return
        el.textContent = text
        el.style.opacity = '1'
      }
      window.__demoCaptionHide = () => {
        const el = document.getElementById('demo-caption')
        if (el) el.style.opacity = '0'
      }
      /** 临时换位置（传 null 恢复配置值）：手机演抽屉时用，顶部字幕会挡住汉堡和第一项菜单 */
      window.__demoCaptionPlace = (p) => {
        override = p || null
        const el = document.getElementById('demo-caption')
        if (el) place(el)
      }
      if (document.body) mount()
      else document.addEventListener('DOMContentLoaded', mount, { once: true })
    },
    { pos: demoCfg.pos, scale: demoCfg.scale },
  )
}

/** 右下角字幕：`步骤 3/12 · 点击「AI 帮我处理待办」` */
export async function caption(page, text) {
  console.log(`  [字幕] ${text}`)
  if (!demoCfg.captionOn) return
  await page.evaluate((t) => window.__demoCaption?.(t), text).catch(() => {})
}

/** 点击目标 2 秒描边高亮（自动淡出，不挡点击：`pointer-events:none`） */
export async function spotlight(page, locator, ms = 2000) {
  if (!demoCfg.highlightOn) return null
  let box = null
  try {
    box = await locator.first().boundingBox({ timeout: 5000 })
  } catch {
    return null
  }
  if (!box) return null
  await page
    .evaluate(
      ({ box, ms }) => {
        document.getElementById('demo-spot')?.remove()
        const pad = 6
        const el = document.createElement('div')
        el.id = 'demo-spot'
        el.style.cssText =
          'position:fixed;z-index:2147483646;pointer-events:none;' +
          `left:${box.x - pad}px;top:${box.y - pad}px;` +
          `width:${box.width + pad * 2}px;height:${box.height + pad * 2}px;` +
          'border:3px solid #ff6b35;border-radius:10px;' +
          'box-shadow:0 0 0 4px rgba(255,107,53,.22);transition:opacity .4s ease;opacity:1'
        document.body.appendChild(el)
        setTimeout(() => {
          el.style.opacity = '0'
          setTimeout(() => el.remove(), 450)
        }, ms)
      },
      { box, ms },
    )
    .catch(() => {})
  return box
}

export const dwell = (page, ms = demoCfg.dwellMs) => page.waitForTimeout(ms)

/* ---------- 每步耗时（计划 `76` §二.1） ----------
 * 一步的耗时 = 上一步开始 → 这一步开始，包含「上一步的动作 + 上一步的停顿」；
 * 停顿 = 字幕 + 描边 + dwell，剩下的就是真实操作（含 Playwright action 与页面响应）。
 */
const timings = []
let tip = null // { no, text, t0, capMs, spotMs, dwellMs }

const flushTip = (end) => {
  if (!tip) return
  const inner = tip.capMs + tip.spotMs + tip.dwellMs
  const elapsed = Math.max(inner, Math.round(end - tip.t0))
  timings.push({ no: tip.no, text: tip.text, elapsed, inner, action: elapsed - inner, ...tip })
  tip = null
}

/** 打印「步骤 / 耗时」表与停顿占比（`finish()` 自动调用，也可手动调） */
export function reportTimings(title = '节奏') {
  flushTip(performance.now())
  if (!timings.length) return null
  const total = timings.reduce((a, t) => a + t.elapsed, 0)
  const pause = timings.reduce((a, t) => a + t.inner, 0)
  const action = total - pause
  console.log(`  [${title}] 每步耗时（ms）：`)
  for (const t of timings) {
    console.log(
      `    ${String(t.no).padStart(2)}. ${t.text.slice(0, 28).padEnd(30, '·')}` +
        ` 合计 ${String(t.elapsed).padStart(5)} = 字幕 ${String(t.capMs).padStart(3)}` +
        ` + 描边 ${String(t.spotMs).padStart(3)} + 停留 ${String(t.dwellMs).padStart(3)}` +
        ` + 操作 ${String(t.action).padStart(5)}`,
    )
  }
  console.log(
    `  [${title}] 合计 ${total}ms：停顿 ${pause}ms（${((pause / total) * 100).toFixed(1)}%）` +
      ` / 操作 ${action}ms（${((action / total) * 100).toFixed(1)}%）`,
  )
  return { total, pause, action, ratio: pause / total, steps: timings.slice() }
}

/**
 * 帧间隔采样（计划 `76` §二.1）：在**灯亮着**的登录页跑 `ms` 毫秒 `requestAnimationFrame`，
 * 判断是应用自身掉帧（>50ms）还是演示节奏慢。返回 null 表示拿不到数据（不影响演示）。
 */
export async function frameGaps(page, ms = 2000) {
  try {
    const r = await page.evaluate(async (dur) => {
      const gaps = []
      let prev = performance.now()
      const end = prev + dur
      await new Promise((res) => {
        const loop = () => {
          const t = performance.now()
          gaps.push(t - prev)
          prev = t
          if (t < end) requestAnimationFrame(loop)
          else res()
        }
        requestAnimationFrame(loop)
      })
      const s = gaps.slice(1).sort((a, b) => a - b)
      if (!s.length) return null
      const sum = s.reduce((a, b) => a + b, 0)
      const q = (p) => s[Math.min(s.length - 1, Math.floor(s.length * p))]
      return {
        ms: dur,
        n: s.length,
        avg: +(sum / s.length).toFixed(1),
        p50: +q(0.5).toFixed(1),
        p95: +q(0.95).toFixed(1),
        worst: +s[s.length - 1].toFixed(1),
        over50: s.filter((x) => x > 50).length,
      }
    }, ms)
    if (!r) return null
    console.log(
      `  [帧间隔] ${r.ms}ms 采样 ${r.n} 帧：平均 ${r.avg}ms / p50 ${r.p50}ms / p95 ${r.p95}ms` +
        ` / 最差 ${r.worst}ms / >50ms ${r.over50} 帧`,
    )
    return r
  } catch (e) {
    console.log(`  [WARN] 帧间隔采样失败: ${String(e.message).split('\n')[0]}`)
    return null
  }
}

/**
 * 导航后等字体就绪，避免首帧闪一下（`B57`/`B68` 的教训）。
 * **计划 `79` §四：最多等 `ms`（默认 800ms）**——外链 Google Fonts 在慢网/断网时会拖
 * 2–10s，那是首屏最贵的一段等待；等不到就继续，字形退化成系统字体也不影响演示。
 * @returns {Promise<{ok:boolean,capped:boolean,waited:number}>}
 */
export async function fontsReady(page, ms = demoCfg.fontWaitMs) {
  const t0 = performance.now()
  const cap = ms > 0 ? ms : 0
  const r = await page
    .evaluate(async (cap) => {
      if (!document.fonts) return { ok: true, capped: false, waited: 0 }
      if (document.fonts.status === 'loaded') return { ok: true, capped: false, waited: 0 }
      const t = performance.now()
      // `cap === 0` → 不设上限（旧行为，只用于对比测量）
      if (!cap) {
        await document.fonts.ready
        return { ok: true, capped: false, waited: Math.round(performance.now() - t) }
      }
      const hit = await Promise.race([
        document.fonts.ready.then(() => true),
        new Promise((res) => setTimeout(() => res(false), cap)),
      ])
      return { ok: hit, capped: !hit, waited: Math.round(performance.now() - t) }
    }, cap)
    .catch(() => ({ ok: false, capped: true, waited: 0, failed: true }))
  console.log(
    `  [字体] ${r.ok ? `就绪，等 ${r.waited}ms` : `等满 ${cap}ms 还没就绪 → 直接继续（外链字体不该拖住演示）`}` +
      `（总 ${Math.round(performance.now() - t0)}ms）`,
  )
  return r
}

/**
 * 屏幕适配护栏（计划 `79` §一.4）：**字幕必须整块落在视口里**；
 * 有头时再查一次真实窗口尺寸有没有超出主屏工作区 —— 用户反馈的正是后者：
 * 视口还在，但窗口底边被屏幕切掉，右下角字幕就看不见了。不满足直接失败。
 */
export async function assertCaptionInsideViewport(page, label = '首帧') {
  const geo = await page.evaluate(() => {
    const cap = document.getElementById('demo-caption')
    const c = cap?.getBoundingClientRect()
    return {
      vw: window.innerWidth,
      vh: window.innerHeight,
      outerW: window.outerWidth,
      outerH: window.outerHeight,
      pos: cap?.dataset.pos || '-',
      cap: c ? { x: c.left, y: c.top, w: c.width, h: c.height } : null,
    }
  })
  const vp = `${geo.vw}×${geo.vh}`
  if (!geo.cap) {
    console.log(`  [断言] ${label} 字幕层还没挂载（-NoCaption 或还没出字幕），跳过位置检查`)
    return { ok: true, skipped: true, ...geo }
  }
  const eps = 0.5
  const inside =
    geo.cap.x >= -eps && geo.cap.y >= -eps &&
    geo.cap.x + geo.cap.w <= geo.vw + eps && geo.cap.y + geo.cap.h <= geo.vh + eps
  const box = `x ${Math.round(geo.cap.x)}–${Math.round(geo.cap.x + geo.cap.w)} / y ${Math.round(geo.cap.y)}–${Math.round(geo.cap.y + geo.cap.h)}`
  console.log(`  [断言] ${label} 字幕整块在视口内（${geo.pos}，${box}，视口 ${vp}）${inside ? 'PASS' : 'FAIL'}`)

  let fits = true
  if (!demoCfg.headless && demoCfg.work) {
    fits = geo.outerW <= demoCfg.work.width + 1 && geo.outerH <= demoCfg.work.height + 1
    console.log(
      `  [断言] ${label} 窗口 ${geo.outerW}×${geo.outerH} 落在主屏工作区 ` +
        `${demoCfg.work.width}×${demoCfg.work.height} 内 ${fits ? 'PASS' : 'FAIL'}`,
    )
  } else if (!demoCfg.headless) {
    console.log(`  [断言] ${label} 窗口 ${geo.outerW}×${geo.outerH}（没读到主屏工作区，跳过对比）`)
  }

  if (!inside || !fits) {
    const hint = demoCfg.work
      ? `改用更小的 -Size，例如 -Size 1280x720（工作区 ${demoCfg.work.width}×${demoCfg.work.height}）`
      : '改用更小的 -Size'
    throw new Error(`放不下：${label} 字幕 ${box}（视口 ${vp}），窗口 ${geo.outerW}×${geo.outerH}；${hint}`)
  }
  return { ok: true, inside, fits, ...geo }
}

/**
 * 外网请求守卫（计划 `79` §四）：
 * - `-Offline`：外网全部拦掉（字体拿不到也不能卡住演示）；
 * - `-SlowFont N`：只把**字体文件**（`fonts.gstatic.com`）拖 N 毫秒再断 ——
 *   `index.html` 里 Google Fonts 的 CSS 是 `media=print` 异步加载的，CSS 本身不阻塞渲染，
 *   真正会挂住 `document.fonts.ready` 的是字体文件，所以要卡就卡这一层。
 */
export async function blockOffline(page) {
  const slow = demoCfg.slowFontMs
  if (!demoCfg.offline && !slow) return
  const local = (u) => /^https?:\/\/(localhost|127\.0\.0\.1|\[::1\])(:\d+)?(\/|$)/.test(u) || /^(data|blob|about):/.test(u)
  const fontFile = (u) => /fonts\.gstatic\.com/.test(u)
  if (slow) {
    await page.route(fontFile, async (route) => {
      await new Promise((r) => setTimeout(r, slow))
      return route.abort()
    })
    console.log(`  [慢网] 字体文件（fonts.gstatic.com）都会拖 ${slow}ms 再断（模拟外链字体卡住首屏）`)
  }
  if (demoCfg.offline) {
    await page.route('**/*', (route) => {
      if (local(route.request().url())) return route.continue()
      return route.abort()
    })
    console.log('  [离线] 已拦掉外网请求（外链字体/图标会失败，演示不能因此卡住）')
  }
}

/** 临时换字幕位置（`null` 恢复配置值）；只在 `-CaptionPos auto` 时由场景自行决定用不用 */
export async function captionPos(page, pos) {
  if (!demoCfg.captionOn) return
  await page.evaluate((p) => window.__demoCaptionPlace?.(p), pos).catch(() => {})
}

/** 给单个动作计时并打日志（`76` 诊断用：看这一步到底花在哪） */
export async function timed(label, fn) {
  const t0 = performance.now()
  try {
    return await fn()
  } finally {
    console.log(`  [耗时] ${label} ${Math.round(performance.now() - t0)}ms`)
  }
}

/** 一步：先亮字幕 → 再给目标描边 → 停 `dwell` 后返回，由调用方执行动作 */
export async function step(page, no, total, text, target) {
  const t0 = performance.now()
  flushTip(t0)
  tip = { no, text, t0, capMs: 0, spotMs: 0, dwellMs: 0 }
  await caption(page, `步骤 ${no}/${total} · ${text}`)
  const tCap = performance.now()
  if (target) await spotlight(page, target)
  const tSpot = performance.now()
  await dwell(page)
  if (tip) {
    tip.capMs = Math.round(tCap - t0)
    tip.spotMs = Math.round(tSpot - tCap)
    tip.dwellMs = Math.round(performance.now() - tSpot)
  }
  if (demoCfg.failAtStep && no === demoCfg.failAtStep) {
    throw new Error(`-SelfTestFail ${no}：演示套件自测（这一步是故意的失败）`)
  }
}

/** 场景收尾：字幕显示结论并停留，让人看清最后一个画面 */
export async function finish(page, text) {
  reportTimings()
  await caption(page, `场景完成 ✅ ${text}`)
  await page.waitForTimeout(2200)
}

/** 失败：停在现场，字幕写明原因，保持 `-FailHold` 毫秒后再抛（不立刻关窗） */
export async function holdOnFailure(page, err) {
  const msg = String(err?.message || err).split('\n')[0]
  console.log(`  [失败] ${msg}`)
  const t0 = Date.now()
  try {
    await caption(page, `❌ 停在这里：${msg}`)
    await page.waitForTimeout(demoCfg.failHoldMs)
    console.log(`  [保持] 已在失败现场停留 ${Date.now() - t0}ms（-FailHold ${demoCfg.failHoldMs}）`)
  } catch {
    /* 用户手动关窗也认 */
  }
  throw err
}

/** 走真实登录页登录（不用注入 token，演示要看到登录这一屏）；每段都计时，别把慢接口算成「页面卡」 */
export async function loginUi(page, username = 'EMP0001', password = '123456') {
  // 计划 `99`：`-NoLoginUi` 时不在画面上出现登录页，接口拿 token 后直接打开系统首页
  if (demoCfg.skipLogin) {
    console.log(`  [免登录页] ${username}：接口取 token → 写 localStorage → 直接打开 /`)
    await timed(`免登录页注入 ${username}`, async () => {
      await injectSession(page, username, password)
      await page.waitForURL((u) => !/\/login/.test(u.pathname), { timeout: 30_000 })
      await page.locator('.el-menu').first().waitFor()
      await fontsReady(page)
    })
    return
  }
  await timed('打开 /login（含首帧）', async () => {
    await page.goto('/login')
    await page.locator('.card').waitFor()
  })
  // 灯关着时表单是 disabled 的（「太黑了，先开灯」），所以先拉灯绳
  const userInput = page.locator('#user')
  if (!(await userInput.isEnabled().catch(() => false))) {
    await timed('开灯（点灯绳 + 等过渡 0.9s）', async () => {
      await page.locator('.knob-hit-layer').click().catch(() => {})
      await userInput.waitFor({ state: 'visible' })
      await page.waitForTimeout(1100) // `--on` 过渡 0.9s
    })
  }
  await timed('填账号密码', async () => {
    await page.fill('#user', username)
    await page.fill('#pass', password)
  })
  await timed('点登录', () => page.locator('.btn').click())
  await timed('等跳转出登录页', () => page.waitForURL((u) => !/\/login/.test(u.pathname), { timeout: 30_000 }))
  await timed('等字体', () => fontsReady(page))
}

export const API_BASE = 'http://localhost:8080/api'

/**
 * 计划 `99`：免登录页注入会话。先清掉旧 token/user 再写新的（换人时不让旧 token 残留），
 * 然后直接 `page.goto('/')`（前端路由会重定向到默认页，菜单随之加载）。
 */
async function injectSession(page, username, password, target = '/') {
  const r = await page.request.post(`${API_BASE}/auth/login`, { data: { username, password } })
  const b = await r.json().catch(() => null)
  if (!b?.data?.accessToken) throw new Error(`${username} 登录失败：${b?.msg || r.status()}`)
  const { accessToken, user } = b.data
  await page.addInitScript(({ token, user }) => {
    localStorage.removeItem('accessToken')
    localStorage.removeItem('user')
    localStorage.setItem('accessToken', token)
    localStorage.setItem('user', JSON.stringify(user || {}))
  }, { token: accessToken, user })
  await page.goto(target)
}

/**
 * 侧栏导航（`77` 加，`07-agent` 里的 openMenu 提升为公共函数）：
 * 子菜单已经展开就直接点，没展开就先点一级菜单。桌面/手机都适用
 * （手机上 `.el-menu` 在抽屉里，这里只负责点，开抽屉由场景自己调 `openDrawer`）。
 */
export async function openMenu(page, parent, item) {
  const menu = page.locator('.el-menu').first()
  const target = menu.getByText(item, { exact: true }).first()
  if (!(await target.isVisible().catch(() => false))) {
    await menu.getByText(parent, { exact: true }).first().click()
    await page.waitForTimeout(400)
  }
  await target.click()
}

/** 走界面退出登录（换角色演示用）：点右上角头像 → 退出登录 → 确认 → 回登录页 */
export async function logoutUi(page) {
  if (demoCfg.skipLogin) {
    console.log('  [免登录页] 跳过退出登录（下一次 loginUi 直接注入新会话）')
    await page.waitForTimeout(200)
    return
  }
  await page.locator('.header-user').first().click()
  await page.getByText('退出登录', { exact: true }).first().click()
  const box = page.locator('.el-message-box')
  await box.waitFor()
  await box.locator('.el-message-box__btns .el-button--primary').click()
  await page.waitForURL(/\/login/, { timeout: 30_000 })
  await page.waitForTimeout(400)
}

/** 接口登录拿 token（演示准备用；不在画面上走登录） */
export async function apiToken(request, username = 'EMP0001', password = '123456') {
  const r = await request.post(`${API_BASE}/auth/login`, { data: { username, password } })
  const b = await r.json()
  if (!b?.data?.accessToken) throw new Error(`${username} 登录失败：${b?.msg || r.status()}`)
  return b.data.accessToken
}

/** 带 token 的 GET，直接返回 `data` */
export async function apiGet(request, token, path) {
  const r = await request.get(`${API_BASE}${path}`, { headers: { Authorization: `Bearer ${token}` } })
  const b = await r.json()
  if (b?.code !== 1) throw new Error(`GET ${path} 失败：${b?.msg || r.status()}`)
  return b.data
}

/** 带 token 的 POST/PUT，直接返回 `data`（`code=0` 时抛出后端 msg） */
export async function apiSend(request, token, method, path, data) {
  const r = await request.fetch(`${API_BASE}${path}`, {
    method,
    headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
    data,
  })
  const b = await r.json().catch(() => null)
  if (b?.code !== 1) throw new Error(`${method} ${path} 失败：${b?.msg || r.status()}`)
  return b.data
}

/**
 * 列表接口的分页参数是 `pageSize`（`82` 实测）：写成 `size` 不报错，
 * 但会被后端按默认 10 条静默截断 —— 拉「全部」的演示准备一律用这个拼。
 */
export const listQuery = (size = 100) => `current=1&pageSize=${size}`

const pad2 = (n) => String(n).padStart(2, '0')
const isoOf = (d) => `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}`

/** 单月补卡上限（后端提示原文：「本月补卡次数已用完（3/3）」） */
export const MAKEUP_MONTHLY_LIMIT = 3

/**
 * 演示准备（`82`）：挑一个**后端一定会接受**的补卡日期，让场景可以反复演。
 *
 * 为什么不能只挑「空工作日」（`77` 的做法）：补卡有**每月 3 次**的上限，
 * 当月额度用尽后日期再空也会被拒（`82` 的起因就是 2026-08 被前几轮演满）。
 * 这里三步都算进去：
 * 1. 已提过的日期（含已撤回，同一天不能提第二张）——`makeup/my` 全量；
 * 2. 每月已占用额度 = 该月 `pending`+`approved` 的条数，`>= 3` 的月份直接跳过；
 * 3. 「没有打卡记录」的判据取月度统计的 `absentDates`（整月全量）；
 *    不用 `attendance/records` 列表 —— 它同样会被截断到 10 条。
 *
 * 从当月往前最多回退 `span`（默认 6）个月；一个月没有可用日期就换上一个月。
 * @param {import('@playwright/test').APIRequestContext} request
 * @param {string} token
 * @returns {Promise<{date: string, month: string, before: object, months: string[], log: string[]}>}
 */
export async function pickMakeupDate(request, token, { span = 6 } = {}) {
  const today = new Date()
  const months = []
  for (let i = 0; i < span; i++) months.push(isoOf(new Date(today.getFullYear(), today.getMonth() - i, 1)).slice(0, 7))

  const mine = await apiGet(request, token, `/attendance/makeup/my?${listQuery(200)}`)
  const used = new Set()
  const usedPerMonth = new Map()
  for (const r of mine.records || []) {
    used.add(r.checkDate)
    if (r.status === 'cancelled') continue // 撤回的不占额度
    const m = String(r.checkDate || '').slice(0, 7)
    usedPerMonth.set(m, (usedPerMonth.get(m) || 0) + 1)
  }

  const log = []
  for (const m of months) {
    const quota = usedPerMonth.get(m) || 0
    if (quota >= MAKEUP_MONTHLY_LIMIT) {
      log.push(`${m} 额度已满 ${quota}/${MAKEUP_MONTHLY_LIMIT}`)
      continue
    }
    const st = await apiGet(request, token, `/attendance/monthly?month=${m}`)
    const todayIso = isoOf(today)
    const free = (st.absentDates || []).map(String)
      .filter((d) => d <= todayIso && !used.has(d)) // 补卡只能选「不晚于今天」
      .sort()
    if (!free.length) {
      log.push(`${m} 没有「既没打卡也没提过补卡」的工作日`)
      continue
    }
    // 取该月**最靠近今天**的空白工作日：考勤记录列表按日期倒序、默认 10 条，
    // 挑月初的日期会翻不到（`82` 实测），挑月末的当页就能看到。
    const date = free[free.length - 1]
    log.push(`${m} 额度 ${quota}/${MAKEUP_MONTHLY_LIMIT} → 选 ${date}（该月空白工作日 ${free.length} 个）`)
    return { date, month: m, before: st, months, log }
  }
  throw new Error(
    `最近 ${span} 个月（${months[months.length - 1]} ~ ${months[0]}）都没有可用补卡日期：` +
    `每月上限 ${MAKEUP_MONTHLY_LIMIT} 次或没有空白工作日。逐月判据：${log.join('；')}。` +
    '（数据被演满了，跑一次 reset-demo-data 再演）',
  )
}

/**
 * 演示准备（`91`）：从**可补卡清单接口**里挑一条，而不是自己推日期。
 *
 * 为什么要换：`91` 之后补卡弹窗的主体是「可补卡清单」，手选日历默认收起、
 * 且只放开清单里出现过的日期 —— 自己推出来的日期点不到。
 * 判据仍是「该月 `pending`+`approved` 未满 3 次」（额度按 `checkDate` 的年月算），
 * 清单本身由后端 `GET /attendance/makeup/candidates` 给出（近 `days` 天，后端夹在 1~90）。
 *
 * @returns {Promise<{date: string, checkType: string, label: string, month: string, before: object, log: string[]}>}
 */
export async function pickCandidateDate(request, token, { days = 90 } = {}) {
  const cand = await apiGet(request, token, `/attendance/makeup/candidates?days=${days}`)
  const items = cand.items || []
  if (!items.length) throw new Error(`可补卡清单为空（近 ${days} 天没有缺卡），这一幕没法演`)

  const mine = await apiGet(request, token, `/attendance/makeup/my?${listQuery(200)}`)
  const usedPerMonth = new Map()
  for (const r of mine.records || []) {
    if (r.status === 'cancelled') continue
    const m = String(r.checkDate || '').slice(0, 7)
    usedPerMonth.set(m, (usedPerMonth.get(m) || 0) + 1)
  }

  const log = []
  const skipped = new Set()
  for (const item of items) {
    const month = String(item.checkDate).slice(0, 7)
    const quota = usedPerMonth.get(month) || 0
    if (quota >= MAKEUP_MONTHLY_LIMIT) {
      if (!skipped.has(month)) { log.push(`${month} 额度已满 ${quota}/${MAKEUP_MONTHLY_LIMIT}`); skipped.add(month) }
      continue
    }
    const before = await apiGet(request, token, `/attendance/monthly?month=${month}`)
    log.push(`选 ${item.checkDate} ${item.label}（${month} 额度 ${quota}/${MAKEUP_MONTHLY_LIMIT}）`)
    return { date: item.checkDate, checkType: item.checkType, label: item.label, month, before, log }
  }
  throw new Error(
    `可补卡清单里没有还能补的月份（每月上限 ${MAKEUP_MONTHLY_LIMIT} 次）：${log.join('；')}。` +
    '（数据被演满了，跑一次 reset-demo-data 再演）',
  )
}

/** 读当前提示条文案（`ElMessage` 成功/失败都是 `.el-message`）；超时返回 '' */
export async function elMessageText(page, timeout = 15_000) {
  try {
    const el = page.locator('.el-message').first()
    await el.waitFor({ timeout })
    return (await el.textContent())?.replace(/\s+/g, ' ').trim() || ''
  } catch {
    return ''
  }
}

/**
 * 等列表里出现含 `text` 的行（`82`：提交后不要立刻断言，慢机器会读到旧列表）。
 * 超时把**后端提示**带进错误，让「停在这里」看得懂原因，而不是干巴巴的 locator timeout。
 */
export async function waitRowVisible(page, text, label = '列表', timeout = 8000) {
  const row = page.locator('.el-table__row').filter({ hasText: text }).first()
  try {
    await row.waitFor({ timeout })
    return row
  } catch {
    const msg = await elMessageText(page, 1000)
    throw new Error(`${label}里没等到含「${text}」的行${msg ? `，后端提示「${msg}」` : '（也没有任何提示条）'}`)
  }
}

/** 等某一行从列表里消失（审批完从待办走掉、撤销后从台账走掉） */
export async function waitRowGone(locator, label = '列表', timeout = 8000) {
  const t0 = Date.now()
  while (Date.now() - t0 < timeout) {
    if ((await locator.count().catch(() => 0)) === 0) return true
    await new Promise((r) => setTimeout(r, 200))
  }
  throw new Error(`${label}里「${(await locator.first().textContent().catch(() => '')).replace(/\s+/g, ' ').trim().slice(0, 60)}」在 ${timeout}ms 内没有消失`)
}

/**
 * 演示准备：保证审批人的待办里有一张「能批」的单。
 *
 * 为什么需要：演示库里那两张基线单（10 天病假 / 7 天年假）按规则必然判「转人工」，
 * 没有可通过的步，强确认与「已执行」就演不出来。这里用**接口**给审批人递一张
 * 1 天事假（申请人 `EMP9006`），已存在就复用，不重复建、不写 SQL（`D-26`）。
 * @returns {Promise<string>} 该演示单 id
 */
export async function ensureApprovableLeave(request, applicant = 'EMP9006') {
  const login = async (username) => {
    const r = await request.post(`${API_BASE}/auth/login`, { data: { username, password: '123456' } })
    const b = await r.json()
    if (!b?.data?.accessToken) throw new Error(`${username} 登录失败`)
    return b.data.accessToken
  }
  const headers = { Authorization: `Bearer ${await login(applicant)}` }
  const find = async () => {
    const r = await (await request.get(`${API_BASE}/leaves/my?current=1&size=50`, { headers })).json()
    return (r.data?.records || []).find((x) => x.status === 'pending' && String(x.reason || '').startsWith('演示：'))
  }
  const exist = await find()
  if (exist) {
    console.log(`  [准备] 待办里已有可批的演示单 ${exist.id}，直接复用`)
    return exist.id
  }
  await request.post(`${API_BASE}/leaves`, {
    headers,
    data: { leaveType: 'personal', startDate: '2027-06-20', endDate: '2027-06-20', reason: '演示：孩子开学，请一天事假' },
  })
  const created = await find()
  if (!created) throw new Error('演示单创建后没查到')
  console.log(`  [准备] 给审批人递了一张 1 天事假演示单 ${created.id}`)
  return created.id
}

/** 关键帧截图（失败只告警，不影响演示；未开 `-Shot` 时直接跳过 —— 截图本身很贵） */
export async function shot(page, name) {
  if (!demoCfg.shotOn) return null
  const file = join(demoCfg.shotDir, name)
  try {
    await page.screenshot({ path: file })
    console.log(`  [关键帧] ${file}`)
  } catch (e) {
    console.log(`  [WARN] 截图失败: ${name} ${e.message.split('\n')[0]}`)
  }
  return file
}

/** 录屏落盘：`page.close()` 后才能 `saveAs`，所以放在场景最末尾 */
export async function saveVideo(page, name) {
  if (!demoCfg.videoOn) return null
  const video = page.video()
  if (!video) return null
  const file = join(demoCfg.videoDir, `${name}.webm`)
  await page.close()
  await video.saveAs(file)
  console.log(`  [录屏] ${file}`)
  return file
}
