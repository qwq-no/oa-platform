/**
 * 演示套件（B75）的公共工具：字幕、点击高亮、步骤节奏、失败保持、录屏。
 *
 * 设计约束（计划 `75` §二）：**观感参数一律从环境变量读**，由 `e2e/demo.ps1`
 * 注入；本文件不写死任何时长，改观感不用改代码。
 */
import { mkdir } from 'node:fs/promises'
import { join, resolve, isAbsolute } from 'node:path'
import { repoRoot } from '../paths.js'

const flag = (v, d = true) => (v === undefined || v === '' ? d : !['0', 'false', 'no'].includes(String(v).toLowerCase()))
const int = (v, d) => (v === undefined || v === '' || Number.isNaN(Number(v)) ? d : Math.round(Number(v)))
const dirOf = (v, d) => (v ? (isAbsolute(v) ? v : resolve(repoRoot, v)) : resolve(repoRoot, d))

export const demoCfg = {
  headless: flag(process.env.DEMO_HEADLESS, false),
  slowMo: int(process.env.DEMO_SLOWMO, 350),
  dwellMs: int(process.env.DEMO_DWELL, 600),
  captionOn: flag(process.env.DEMO_CAPTION, true),
  highlightOn: flag(process.env.DEMO_HIGHLIGHT, true),
  failHoldMs: int(process.env.DEMO_FAIL_HOLD, 10_000),
  pos: process.env.DEMO_CAPTION_POS || 'br',
  scale: Number(process.env.DEMO_CAPTION_SCALE || 1),
  videoOn: flag(process.env.DEMO_VIDEO, false),
  execApproval: flag(process.env.DEMO_EXEC_APPROVAL, false),
  videoDir: dirOf(process.env.DEMO_VIDEO_DIR, 'docs/evidence/demo'),
  shotDir: dirOf(process.env.DEMO_SHOT_DIR, 'docs/evidence/B75'),
}

export const paramLine = () =>
  `headless=${demoCfg.headless} slowMo=${demoCfg.slowMo} dwell=${demoCfg.dwellMs} caption=${demoCfg.captionOn}` +
  `(${demoCfg.pos} x${demoCfg.scale}) highlight=${demoCfg.highlightOn} failHold=${demoCfg.failHoldMs}` +
  ` video=${demoCfg.videoOn} execApproval=${demoCfg.execApproval}`

/**
 * 在每个导航前注入字幕层。用 `addInitScript` 而不是一次性注入，
 * 是因为登录这一场会跳转页面，跳完字幕得还在。
 */
export async function prepare(page) {
  await mkdir(demoCfg.shotDir, { recursive: true })
  if (demoCfg.videoOn) await mkdir(demoCfg.videoDir, { recursive: true })
  if (!demoCfg.captionOn) return
  await page.addInitScript(
    ({ pos, scale }) => {
      const POS = {
        br: 'right:24px;bottom:24px;',
        bl: 'left:24px;bottom:24px;',
        tc: 'left:50%;top:24px;transform:translateX(-50%);',
      }
      const mount = () => {
        if (!document.body) return null
        let el = document.getElementById('demo-caption')
        if (!el) {
          el = document.createElement('div')
          el.id = 'demo-caption'
          el.style.cssText =
            'position:fixed;z-index:2147483647;pointer-events:none;' +
            (POS[pos] || POS.br) +
            `font:600 ${Math.round(18 * scale)}px/1.45 "Noto Sans SC","Microsoft YaHei",system-ui,sans-serif;` +
            'color:#fff;background:rgba(17,24,39,.88);padding:10px 16px;border-radius:10px;' +
            'box-shadow:0 6px 24px rgba(0,0,0,.3);max-width:min(760px,86vw);' +
            'transition:opacity .25s ease;opacity:0;white-space:pre-wrap;'
          document.body.appendChild(el)
        }
        return el
      }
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

/** 一步：先亮字幕 → 再给目标描边 → 停 `dwell` 后返回，由调用方执行动作 */
export async function step(page, no, total, text, target) {
  await caption(page, `步骤 ${no}/${total} · ${text}`)
  if (target) await spotlight(page, target)
  await dwell(page)
}

/** 场景收尾：字幕显示结论并停留，让人看清最后一个画面 */
export async function finish(page, text) {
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

/** 走真实登录页登录（不用注入 token，演示要看到登录这一屏） */
export async function loginUi(page, username = 'EMP0001', password = '123456') {
  await page.goto('/login')
  await page.locator('.card').waitFor()
  // 灯关着时表单是 disabled 的（「太黑了，先开灯」），所以先拉灯绳
  const userInput = page.locator('#user')
  if (!(await userInput.isEnabled().catch(() => false))) {
    await page.locator('.knob-hit-layer').click().catch(() => {})
    await userInput.waitFor({ state: 'visible' })
    await page.waitForTimeout(1100) // `--on` 过渡 0.9s
  }
  await page.fill('#user', username)
  await page.fill('#pass', password)
  await page.locator('.btn').click()
  await page.waitForURL((u) => !/\/login/.test(u.pathname), { timeout: 30_000 })
}

export const API_BASE = 'http://localhost:8080/api'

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

/** 关键帧截图（失败只告警，不影响演示） */
export async function shot(page, name) {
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
