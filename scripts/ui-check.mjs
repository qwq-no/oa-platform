#!/usr/bin/env node
/**
 * 前端页面体检：用本机 Chrome 无头模式打开指定路由，收集控制台报错并截图。
 *
 *   node scripts/ui-check.mjs                       # 默认检查 /document/settings
 *   node scripts/ui-check.mjs /document/workbench   # 指定路由
 *
 * 退出码 0 = 没有 JS 异常；1 = 有异常或页面没渲染出内容。
 * 产物：.run/ui-<route>.png
 */
import { spawn } from 'node:child_process'
import { mkdir, mkdtemp, writeFile } from 'node:fs/promises'
import { tmpdir } from 'node:os'
import { join, resolve } from 'node:path'

const WEB = 'http://localhost:5173'
const API = 'http://localhost:8080/api'
const route = process.argv[2] || '/document/settings'
const CHROME = 'C:/Program Files/Google/Chrome/Application/chrome.exe'
const PORT = 9223

const sleep = (ms) => new Promise((r) => setTimeout(r, ms))

async function login() {
  const resp = await fetch(`${API}/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'EMP0001', password: '123456' }),
  })
  const body = await resp.json()
  if (!body?.data?.accessToken) throw new Error('登录失败: ' + JSON.stringify(body).slice(0, 200))
  return body.data
}

async function waitForDevtools() {
  for (let i = 0; i < 40; i++) {
    try {
      const r = await fetch(`http://127.0.0.1:${PORT}/json/version`)
      if (r.ok) return
    } catch { /* 还没起来 */ }
    await sleep(250)
  }
  throw new Error('Chrome DevTools 端口没有就绪')
}

async function main() {
  const auth = await login()
  const profile = await mkdtemp(join(tmpdir(), 'oa-ui-'))
  const chrome = spawn(CHROME, [
    '--headless=new',
    `--remote-debugging-port=${PORT}`,
    `--user-data-dir=${profile}`,
    '--no-first-run',
    '--disable-gpu',
    '--window-size=1600,1000',
    'about:blank',
  ], { stdio: 'ignore' })

  const errors = []
  let ws
  try {
    await waitForDevtools()
    const targets = await (await fetch(`http://127.0.0.1:${PORT}/json`)).json()
    const page = targets.find((t) => t.type === 'page')
    if (!page) throw new Error('找不到页面 target')

    ws = new WebSocket(page.webSocketDebuggerUrl)
    let id = 0
    const pending = new Map()
    ws.addEventListener('message', (ev) => {
      const msg = JSON.parse(ev.data)
      if (msg.id && pending.has(msg.id)) {
        pending.get(msg.id)(msg)
        pending.delete(msg.id)
        return
      }
      if (msg.method === 'Runtime.exceptionThrown') {
        const d = msg.params.exceptionDetails
        errors.push('[异常] ' + (d.exception?.description || d.text))
      }
      if (msg.method === 'Runtime.consoleAPICalled' && msg.params.type === 'error') {
        errors.push('[console.error] ' + msg.params.args.map((a) => a.value ?? a.description ?? '').join(' '))
      }
      if (msg.method === 'Log.entryAdded' && msg.params.entry.level === 'error') {
        errors.push('[log] ' + msg.params.entry.text)
      }
    })
    await new Promise((r) => ws.addEventListener('open', r, { once: true }))

    const send = (method, params = {}) => new Promise((res) => {
      const mid = ++id
      pending.set(mid, res)
      ws.send(JSON.stringify({ id: mid, method, params }))
    })

    await send('Runtime.enable')
    await send('Log.enable')
    await send('Page.enable')

    // 先落到同源页面，才能写 localStorage
    await send('Page.navigate', { url: WEB })
    await sleep(1500)
    await send('Runtime.evaluate', {
      expression: `localStorage.setItem('accessToken', ${JSON.stringify(auth.accessToken)});
        localStorage.setItem('user', ${JSON.stringify(JSON.stringify({
          username: auth.user?.username ?? 'EMP0001',
          realName: auth.user?.realName ?? '',
          roles: auth.user?.roles ?? [],
          permissions: auth.user?.permissions ?? [],
          scope: auth.user?.scope ?? 1,
        }))});`,
    })

    await send('Page.navigate', { url: WEB + route })
    await sleep(3500)

    const shot = await send('Page.captureScreenshot', { format: 'png' })
    const outDir = resolve('.run')
    await mkdir(outDir, { recursive: true })
    const file = join(outDir, 'ui-' + route.replace(/[^\w]+/g, '_') + '.png')
    if (shot?.result?.data) {
      await writeFile(file, Buffer.from(shot.result.data, 'base64'))
    }

    // 抓一段正文，确认不是空白页
    const text = await send('Runtime.evaluate', {
      expression: 'document.querySelector(".layout-main")?.innerText?.slice(0, 200) || ""',
      returnByValue: true,
    })
    const content = text?.result?.result?.value ?? ''

    // 预览区尺寸：排查"图被缩得很小"这类布局问题
    const metrics = await send('Runtime.evaluate', {
      expression: `(() => {
        const b = document.querySelector('.pp-box');
        const i = document.querySelector('.pp-img');
        if (!b || !i) return 'n/a';
        const br = b.getBoundingClientRect();
        const ir = i.getBoundingClientRect();
        const wm = document.getElementById('watermark-overlay');
        return JSON.stringify({
          box: [Math.round(br.width), Math.round(br.height)],
          img: [Math.round(ir.width), Math.round(ir.height)],
          cssWidth: getComputedStyle(i).width,
          natural: [i.naturalWidth, i.naturalHeight],
          watermarkChars: wm ? (wm.style.background || '').length : 0,
        });
      })()`,
      returnByValue: true,
    })
    console.log('预览区: ' + (metrics?.result?.result?.value ?? 'n/a'))

    console.log('截图: ' + file)
    console.log('正文长度: ' + content.length)
    if (errors.length) {
      console.log('\n发现 ' + errors.length + ' 条报错:')
      errors.slice(0, 15).forEach((e) => console.log('  - ' + e))
    } else {
      console.log('没有 JS 报错')
    }
    const blank = content.trim().length === 0
    if (blank) console.log('\n[!] 页面是空的，可能渲染失败')
    process.exitCode = errors.length || blank ? 1 : 0
  } finally {
    ws?.close()
    chrome.kill()
  }
}

main().catch((e) => {
  console.error(e.message)
  process.exitCode = 1
})
