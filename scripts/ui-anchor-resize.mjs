#!/usr/bin/env node
/**
 * 锚点框命中测试：在框的右边缘拖、在中心拖，看宽度/位置是否按预期变化。
 *   node scripts/ui-anchor-resize.mjs
 * 退出码 0 = 边缘改宽、中心移动都正确。
 */
import { spawn } from 'node:child_process'
import { mkdtemp } from 'node:fs/promises'
import { tmpdir } from 'node:os'
import { join } from 'node:path'

const WEB = 'http://localhost:5173'
const API = 'http://localhost:8080/api'
const CHROME = 'C:/Program Files/Google/Chrome/Application/chrome.exe'
const PORT = 9225
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))

async function login() {
  const r = await fetch(`${API}/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'EMP0001', password: '123456' }),
  })
  const b = await r.json()
  if (!b?.data?.accessToken) throw new Error('登录失败')
  return b.data
}

async function main() {
  const auth = await login()
  const profile = await mkdtemp(join(tmpdir(), 'oa-anchor-'))
  const chrome = spawn(CHROME, ['--headless=new', `--remote-debugging-port=${PORT}`,
    `--user-data-dir=${profile}`, '--no-first-run', '--disable-gpu',
    '--disable-background-timer-throttling', '--disable-renderer-backgrounding',
    '--disable-backgrounding-occluded-windows', '--disable-features=CalculateNativeWinOcclusion',
    '--window-size=1600,1000', 'about:blank'], { stdio: 'ignore' })
  let ws
  const errors = []
  try {
    for (let i = 0; i < 40; i++) {
      try { if ((await fetch(`http://127.0.0.1:${PORT}/json/version`)).ok) break } catch { }
      await sleep(250)
    }
    const targets = await (await fetch(`http://127.0.0.1:${PORT}/json`)).json()
    ws = new WebSocket(targets.find((t) => t.type === 'page').webSocketDebuggerUrl)
    let id = 0
    const pending = new Map()
    ws.addEventListener('message', (ev) => {
      const m = JSON.parse(ev.data)
      if (m.id && pending.has(m.id)) { pending.get(m.id)(m); pending.delete(m.id) }
      if (m.method === 'Runtime.exceptionThrown') {
        errors.push(m.params.exceptionDetails.exception?.description || m.params.exceptionDetails.text)
      }
    })
    await new Promise((r) => ws.addEventListener('open', r, { once: true }))
    const send = (method, params = {}) => new Promise((res) => {
      const mid = ++id
      pending.set(mid, res)
      ws.send(JSON.stringify({ id: mid, method, params }))
    })
    const evalJs = async (expression) => {
      const r = await send('Runtime.evaluate', { expression, returnByValue: true })
      return r?.result?.result?.value
    }

    await send('Runtime.enable')
    await send('Page.enable')
    await send('Page.navigate', { url: WEB })
    await sleep(1200)
    await evalJs(`localStorage.setItem('accessToken', ${JSON.stringify(auth.accessToken)});
      localStorage.setItem('user', ${JSON.stringify(JSON.stringify(auth.user || {}))});`)
    await send('Page.navigate', { url: WEB + '/document/settings' })
    await sleep(3500)

    // 模板列表第一个可能变成 TPL-MULTI（没有字段锚点）；本脚本依赖订舱托书的锚点
    const picked = await evalJs(`(() => {
      const el = Array.from(document.querySelectorAll('.tpl-item'))
        .find((e) => (e.querySelector('.name')?.textContent || '').trim() === '订舱托书');
      if (!el) return false;
      el.click();
      return true;
    })()`)
    if (picked) await sleep(2500)

    const box = JSON.parse(await evalJs(`(() => {
      const el = document.querySelector('.anchor-box');
      if (!el) return 'null';
      const r = el.getBoundingClientRect();
      return JSON.stringify({ left: r.left, top: r.top, width: r.width, height: r.height,
        w: el.style.width, x: el.style.left });
    })()`))
    if (!box) throw new Error('页面上没有锚点框（模板可能没绑定）')
    console.log('起始: ' + JSON.stringify({ w: box.w, x: box.x, px: Math.round(box.width) + '×' + Math.round(box.height) }))

    const drag = async (fromX, fromY, dx, dy) => {
      await send('Input.dispatchMouseEvent', { type: 'mouseMoved', x: fromX, y: fromY })
      await send('Input.dispatchMouseEvent', { type: 'mousePressed', x: fromX, y: fromY, button: 'left', clickCount: 1 })
      await send('Input.dispatchMouseEvent', { type: 'mouseMoved', x: fromX + dx / 2, y: fromY + dy / 2, button: 'left' })
      await send('Input.dispatchMouseEvent', { type: 'mouseMoved', x: fromX + dx, y: fromY + dy, button: 'left' })
      await send('Input.dispatchMouseEvent', { type: 'mouseReleased', x: fromX + dx, y: fromY + dy, button: 'left', clickCount: 1 })
      await sleep(300)
    }
    const read = async () => JSON.parse(await evalJs(`(() => {
      const el = document.querySelector('.anchor-box');
      return JSON.stringify({ w: el.style.width, x: el.style.left }); })()`))

    // 1) 右边缘：只该改宽
    await drag(box.left + box.width - 1, box.top + box.height / 2, 40, 0)
    const afterEdge = await read()
    console.log('拖右边缘后: ' + JSON.stringify(afterEdge))

    // 2) 中心：只该移动（左值变化）。向左拖：第 1 个锚点常常已经贴右缘，
    //    向右拖会被 clamp 到 100-w（这不是代码 bug，是数据位置决定的）
    const box2 = JSON.parse(await evalJs(`(() => {
      const el = document.querySelector('.anchor-box');
      const r = el.getBoundingClientRect();
      return JSON.stringify({ left: r.left, top: r.top, width: r.width, height: r.height }); })()`))
    await drag(box2.left + box2.width / 2, box2.top + box2.height / 2, -30, 0)
    const afterCenter = await read()
    console.log('拖中心后: ' + JSON.stringify(afterCenter))

    // 3) 边缘自动滚屏：先放大，再把指针压到可视区右边缘停一会儿
    const ppBox = JSON.parse(await evalJs(`(() => {
      const r = document.querySelector('.pp-box').getBoundingClientRect();
      return JSON.stringify({ left: r.left, top: r.top, right: r.right, bottom: r.bottom }); })()`))
    const cx = (ppBox.left + ppBox.right) / 2
    const cy = (ppBox.top + ppBox.bottom) / 2
    for (let i = 0; i < 4; i++) {
      await send('Input.dispatchMouseEvent', { type: 'mouseWheel', x: cx, y: cy, deltaX: 0, deltaY: -160 })
      await sleep(120)
    }
    const transformOf = () => evalJs(`document.querySelector('.pp-transform').style.transform`)
    const before = await transformOf()
    const box3 = JSON.parse(await evalJs(`(() => {
      const el = document.querySelector('.anchor-box');
      const r = el.getBoundingClientRect();
      return JSON.stringify({ left: r.left, top: r.top, width: r.width, height: r.height }); })()`))
    await send('Input.dispatchMouseEvent', { type: 'mousePressed', x: box3.left + box3.width - 1, y: box3.top + box3.height / 2, button: 'left', buttons: 1, clickCount: 1 })
    const fromX = box3.left + box3.width - 1
    const toX = ppBox.right - 10
    const midY = box3.top + box3.height / 2
    for (let i = 1; i <= 12; i++) {
      const x = fromX + ((toX - fromX) * i) / 12
      await send('Input.dispatchMouseEvent', { type: 'mouseMoved', x, y: midY, button: 'left', buttons: 1 })
      await sleep(40)
    }
    await sleep(700)
    const after = await transformOf()
    await send('Input.dispatchMouseEvent', { type: 'mouseReleased', x: ppBox.right - 10, y: box3.top + box3.height / 2, button: 'left', clickCount: 1 })
    console.log('放大后 transform: ' + before + ' -> ' + after)
    const scrolled = before !== after

    const edgeChangedWidth = parseFloat(afterEdge.w) > parseFloat(box.w)
    // 中心是向左拖的，x 变小才算移动成功
    const centerMoved = parseFloat(afterCenter.x) < parseFloat(afterEdge.x)
    console.log('判定: 边缘改宽=' + edgeChangedWidth + ' / 中心移动=' + centerMoved)
    process.exitCode = edgeChangedWidth && centerMoved && !errors.length ? 0 : 1
  } finally {
    ws?.close()
    chrome.kill()
  }
}

main().catch((e) => { console.error(e.message); process.exitCode = 1 })
