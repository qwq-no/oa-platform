#!/usr/bin/env node
/**
 * 印章上传流程体检：真实点一次"上传 PNG"，用 CDP 往 file input 塞图，
 * 然后确认裁剪弹窗是否出现、截图存证。
 *
 *   node scripts/ui-seal-crop.mjs
 *
 * 退出码 0 = 弹窗出现；1 = 没出现或有 JS 报错。
 */
import { spawn } from 'node:child_process'
import { mkdir, mkdtemp, writeFile } from 'node:fs/promises'
import { tmpdir } from 'node:os'
import { join, resolve } from 'node:path'

const WEB = 'http://localhost:5173'
const API = 'http://localhost:8080/api'
const CHROME = 'C:/Program Files/Google/Chrome/Application/chrome.exe'
const PORT = 9224
const SEAL_PNG = resolve('test/fixtures/seal.png')

const sleep = (ms) => new Promise((r) => setTimeout(r, ms))

async function login() {
  const resp = await fetch(`${API}/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'EMP0001', password: '123456' }),
  })
  const body = await resp.json()
  if (!body?.data?.accessToken) throw new Error('登录失败')
  return body.data
}

async function main() {
  const auth = await login()
  const profile = await mkdtemp(join(tmpdir(), 'oa-crop-'))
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
    for (let i = 0; i < 40; i++) {
      try { if ((await fetch(`http://127.0.0.1:${PORT}/json/version`)).ok) break } catch { }
      await sleep(250)
    }
    const targets = await (await fetch(`http://127.0.0.1:${PORT}/json`)).json()
    const page = targets.find((t) => t.type === 'page')
    ws = new WebSocket(page.webSocketDebuggerUrl)

    let id = 0
    const pending = new Map()
    ws.addEventListener('message', (ev) => {
      const msg = JSON.parse(ev.data)
      if (msg.id && pending.has(msg.id)) { pending.get(msg.id)(msg); pending.delete(msg.id); return }
      if (msg.method === 'Runtime.exceptionThrown') {
        errors.push('[异常] ' + (msg.params.exceptionDetails.exception?.description || msg.params.exceptionDetails.text))
      }
      if (msg.method === 'Runtime.consoleAPICalled' && msg.params.type === 'error') {
        errors.push('[console.error] ' + msg.params.args.map((a) => a.value ?? a.description ?? '').join(' '))
      }
    })
    await new Promise((r) => ws.addEventListener('open', r, { once: true }))
    const send = (method, params = {}) => new Promise((res) => {
      const mid = ++id
      pending.set(mid, res)
      ws.send(JSON.stringify({ id: mid, method, params }))
    })

    await send('Runtime.enable')
    await send('DOM.enable')
    await send('Page.enable')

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
    await send('Page.navigate', { url: WEB + '/document/workbench' })
    await sleep(3500)

    // 往隐藏的 file input 里塞图，等价于用户点"上传 PNG"选文件
    const doc = await send('DOM.getDocument', { depth: 1 })
    // 页面上有两个 file input：第一个是"上传待填单证"，第二个才是印章
    const all = await send('DOM.querySelectorAll', {
      nodeId: doc.result.root.nodeId,
      selector: 'input[type=file]',
    })
    const ids = all?.result?.nodeIds || []
    // 按 accept 属性认：印章那个只收 .png
    const inputsInfo = await send('Runtime.evaluate', {
      expression: `JSON.stringify([...document.querySelectorAll('input[type=file]')]
        .map((el, i) => ({ i, accept: el.accept || '', png: /png/i.test(el.accept || '') })))`,
      returnByValue: true,
    })
    const list = JSON.parse(inputsInfo?.result?.result?.value || '[]')
    console.log('file input: ' + JSON.stringify(list))
    const png = list.find((x) => x.png)
    if (!png) throw new Error('没找到只收 PNG 的印章上传框')
    const node = { result: { nodeId: ids[png.i] } }
    await send('DOM.setFileInputFiles', { nodeId: node.result.nodeId, files: [SEAL_PNG] })
    await sleep(1500)

    // 先记录弹窗状态（此时还在），再截图
    const state = await send('Runtime.evaluate', {
      expression: `JSON.stringify({
        cropper: !!document.querySelector('.cropper'),
        dialog: !!document.querySelector('.el-dialog'),
        cropBox: !!document.querySelector('.crop'),
        pxShown: (document.querySelector('.cropper')?.innerText || '').match(/\\d+ × \\d+ px/)?.[0] || '',
      })`,
      returnByValue: true,
    })
    const info = JSON.parse(state?.result?.result?.value || '{}')
    console.log('裁剪弹窗状态: ' + JSON.stringify(info))

    const shot = await send('Page.captureScreenshot', { format: 'png' })
    await mkdir(resolve('.run'), { recursive: true })
    const file = resolve('.run/ui-seal-crop.png')
    if (shot?.result?.data) await writeFile(file, Buffer.from(shot.result.data, 'base64'))
    console.log('截图: ' + file)

    // 点"确定"，验证整条链路（裁剪 -> 上传 -> 入库）
    await send('Runtime.evaluate', {
      expression: `(() => {
        const btns = [...document.querySelectorAll('.el-dialog__footer button, .el-dialog button')];
        const ok = btns.find((b) => b.innerText.trim() === '确定');
        if (ok) ok.click();
        return !!ok;
      })()`,
      returnByValue: true,
    })
    await sleep(2500)
    const saved = await send('Runtime.evaluate', {
      expression: `JSON.stringify({ dialogClosed: !document.querySelector('.el-dialog'),
        msg: document.querySelector('.el-message')?.innerText || '' })`,
      returnByValue: true,
    })
    console.log('保存结果: ' + (saved?.result?.result?.value || ''))

    if (errors.length) {
      console.log('JS 报错:')
      errors.slice(0, 8).forEach((e) => console.log('  - ' + e))
    }
    const savedOk = /已保存/.test(saved?.result?.result?.value || '')
    console.log('最终判定: ' + (info.cropper ? '弹窗已出现' : '弹窗未出现') + ' / ' + (savedOk ? '已入库' : '未入库'))
    process.exitCode = info.cropper && savedOk && !errors.length ? 0 : 1
  } finally {
    ws?.close()
    chrome.kill()
  }
}

main().catch((e) => {
  console.error(e.message)
  process.exitCode = 1
})
