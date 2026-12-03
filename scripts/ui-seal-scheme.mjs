#!/usr/bin/env node
/**
 * 印章方案画布：多章同时可见 + 点选联动 + X 输入框 + 「右下」预设 + 重叠提示 + 骑缝开关。
 *   node scripts/ui-seal-scheme.mjs
 * 退出码 0 = 全部断言通过；截图落 docs/evidence/B06/。
 */
import { spawn } from 'node:child_process'
import { mkdtemp, mkdir, writeFile } from 'node:fs/promises'
import { tmpdir } from 'node:os'
import { dirname, join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const WEB = 'http://localhost:5173'
const API = 'http://localhost:8080/api'
const CHROME = 'C:/Program Files/Google/Chrome/Application/chrome.exe'
const PORT = 9229
const EVIDENCE = resolve(dirname(fileURLToPath(import.meta.url)), '..', 'docs', 'evidence', 'B06')
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))

let failed = 0
function check(name, ok, detail = '') {
  console.log(`${ok ? '  [PASS]' : '  [FAIL]'} ${name}${ok ? '' : '  ' + detail}`)
  if (!ok) failed++
}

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
  const authHeader = { Authorization: `Bearer ${auth.accessToken}` }
  // 与页面一致：默认取列表里的第一个模板
  const tplRes = await (await fetch(`${API}/document/templates`, { headers: authHeader })).json()
  const templateId = (tplRes.data || [])[0]?.id
  if (!templateId) throw new Error('没有模板，无法测印章方案')
  // 每次跑一个唯一方案名，用来验证"被拦下时没有落库"
  const schemeName = `B05-${Date.now()}`
  let createdSchemeId = null
  const schemesNow = async () => {
    const r = await fetch(`${API}/document/seal-schemes?templateId=${templateId}`, { headers: authHeader })
    const b = await r.json()
    return b.data || []
  }
  await mkdir(EVIDENCE, { recursive: true })
  const profile = await mkdtemp(join(tmpdir(), 'oa-seal-scheme-'))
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
      const r = await send('Runtime.evaluate', { expression, returnByValue: true, awaitPromise: true })
      return r?.result?.result?.value
    }
    const shot = async (name) => {
      const r = await send('Page.captureScreenshot', { format: 'png' })
      const buf = Buffer.from(r.result.data, 'base64')
      await writeFile(join(EVIDENCE, name), buf)
      console.log(`  截图: docs/evidence/B06/${name}`)
    }
    const clickAt = async (x, y) => {
      await send('Input.dispatchMouseEvent', { type: 'mouseMoved', x, y })
      await send('Input.dispatchMouseEvent', { type: 'mousePressed', x, y, button: 'left', buttons: 1, clickCount: 1 })
      await send('Input.dispatchMouseEvent', { type: 'mouseReleased', x, y, button: 'left', clickCount: 1 })
      await sleep(250)
    }

    await send('Runtime.enable')
    await send('Page.enable')
    await send('Page.navigate', { url: WEB })
    await sleep(1200)
    await evalJs(`localStorage.setItem('accessToken', ${JSON.stringify(auth.accessToken)});
      localStorage.setItem('user', ${JSON.stringify(JSON.stringify(auth.user || {}))});`)
    await send('Page.navigate', { url: WEB + '/document/settings' })
    await sleep(3500)

    // 切到「印章位置」页签
    const tabOk = await evalJs(`(() => {
      const t = Array.from(document.querySelectorAll('.el-tabs__item'))
        .find((e) => e.textContent.trim() === '印章位置');
      if (!t) return false;
      t.click();
      return true;
    })()`)
    if (!tabOk) throw new Error('找不到「印章位置」页签')
    await sleep(600)

    // 页签内容的辅助：只取当前可见的 tab-pane，避开字段页的表格/输入框
    const paneExpr = `(() => Array.from(document.querySelectorAll('.el-tab-pane'))
      .find((p) => p.offsetParent !== null))()`

    // 新建一个空方案再逐枚加入，避免依赖库里已有方案的数据
    const clickBtn = (text) => evalJs(`(() => {
      const pane = ${paneExpr};
      const btn = Array.from(pane.querySelectorAll('button')).find((b) => b.textContent.trim() === ${JSON.stringify(text)});
      if (!btn) return false;
      btn.click();
      return true;
    })()`)
    const fillByName = (label, value) => evalJs(`(() => {
      const pane = ${paneExpr};
      const item = Array.from(pane.querySelectorAll('.el-form-item')).find((fi) =>
        (fi.querySelector('.el-form-item__label')?.textContent || '').trim() === ${JSON.stringify(label)});
      const input = item && item.querySelector('input');
      if (!input) return 'no-input';
      const setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
      setter.call(input, ${JSON.stringify(value)});
      input.dispatchEvent(new Event('input', { bubbles: true }));
      input.dispatchEvent(new Event('change', { bubbles: true }));
      input.blur();
      return 'ok';
    })()`)
    const messages = () => evalJs(`Array.from(document.querySelectorAll('.el-message__content')).map((e) => e.textContent.trim())`)
    const overlapCount = () => evalJs(`(() => {
      const pane = ${paneExpr};
      return pane.querySelectorAll('.seal-on-page.overlap').length;
    })()`)

    await clickBtn('新建')
    await sleep(400)
    const named = await fillByName('方案名', schemeName)
    if (named !== 'ok') throw new Error('填不进方案名: ' + named)
    for (let i = 0; i < 2; i++) {
      await clickBtn('加入本方案')
      await sleep(400)
    }

    const state = async () => JSON.parse(await evalJs(`(() => {
      const pane = ${paneExpr};
      const imgs = Array.from(pane.querySelectorAll('.seal-on-page'));
      const rows = Array.from(pane.querySelectorAll('.el-table__body tbody tr'));
      return JSON.stringify({
        seals: imgs.length,
        rows: rows.length,
        current: rows.findIndex((tr) => tr.classList.contains('current-row')),
        styles: imgs.map((el) => ({ left: el.style.left, top: el.style.top, width: el.style.width })),
      });
    })()`))

    let s = await state()
    console.log(`初始: 画布 ${s.seals} 枚 / 表格 ${s.rows} 行`)
    check('画布章数 == 方案条目数（2 枚）', s.seals === 2 && s.rows === 2, JSON.stringify({ seals: s.seals, rows: s.rows }))

    // B05：两章同位置 → 画布红框
    const overlapBefore = await overlapCount()
    check('重叠章带 .overlap 红框（2 枚）', overlapBefore === 2, `overlap=${overlapBefore}`)

    // B05：有重叠时点保存 → 前端拦下，不发请求、不落库
    await clickBtn('保存方案')
    await sleep(600)
    const msgs = await messages()
    const overlapMsg = (msgs || []).find((m) => m.includes('重叠了') && m.includes('第 1 页')) || ''
    const blockedSave = (await schemesNow()).find((x) => x.name === schemeName)
    check('重叠时点「保存方案」→ 提示且未落库', !!overlapMsg && !blockedSave,
      `msg=${overlapMsg || JSON.stringify(msgs)} saved=${!!blockedSave}`)
    console.log(`  提示原文: ${overlapMsg || '(无)'}`)
    await shot('B06-overlap.png')

    // B05：挪开第二枚 → 红框消失
    await clickBtn('右下')
    await sleep(500)
    const overlapAfter = await overlapCount()
    check('挪开后 .overlap 红框消失', overlapAfter === 0, `overlap=${overlapAfter}`)
    await shot('B06-no-overlap.png')

    // 1) 点第 2 个章 → 表格当前行索引 1
    const rect = JSON.parse(await evalJs(`(() => {
      const pane = ${paneExpr};
      const el = pane.querySelector('.seal-on-page[data-seal-index="1"]');
      const r = el.getBoundingClientRect();
      return JSON.stringify({ x: r.left + r.width / 2, y: r.top + r.height / 2 });
    })()`))
    await clickAt(rect.x, rect.y)
    s = await state()
    check('点第 2 个章 → 表格当前行索引为 1', s.current === 1, `current=${s.current}`)
    await shot('B06-two-seals.png')

    // 2) 改 X 输入框（+5）→ 该章 style.left 变化，且变化量约 5
    const beforeX = parseFloat(s.styles[1].left)
    const setOk = await evalJs(`(() => {
      const pane = ${paneExpr};
      const input = pane.querySelectorAll('.seal-xy .el-input-number input')[0];
      if (!input) return 'no-input';
      const setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
      setter.call(input, '${(beforeX + 5).toFixed(2)}');
      input.dispatchEvent(new Event('input', { bubbles: true }));
      input.dispatchEvent(new Event('change', { bubbles: true }));
      input.blur();
      return 'ok';
    })()`)
    await sleep(500)
    s = await state()
    const afterX = parseFloat(s.styles[1].left)
    check('改 X 输入框（+5）→ 该章 style.left 变化', setOk === 'ok' && Math.abs(afterX - (beforeX + 5)) < 0.05,
      `${setOk} ${beforeX} -> ${afterX}`)

    // 3) 点「右下」→ 选中章 x=70.48 / y=79.12（容差 ±0.02）
    await clickBtn('右下')
    await sleep(500)
    s = await state()
    const x = parseFloat(s.styles[1].left)
    const y = parseFloat(s.styles[1].top)
    check('「右下」→ x=70.48 / y=79.12', Math.abs(x - 70.48) <= 0.02 && Math.abs(y - 79.12) <= 0.02,
      `x=${x} y=${y}`)
    await shot('B06-bottom-right.png')

    // B06：选中条目开「骑缝」→ 画布按半块贴右缘（左半示意）
    const ridgeToggled = await evalJs(`(() => {
      const pane = ${paneExpr};
      const row = pane.querySelectorAll('.el-table__body tbody tr')[1];
      const sw = row && row.querySelector('.el-switch');
      if (!sw) return false;
      sw.click();
      return true;
    })()`)
    await sleep(500)
    const ridge = JSON.parse(await evalJs(`(() => {
      const pane = ${paneExpr};
      const el = pane.querySelector('.seal-on-page[data-seal-index="1"]');
      const row = pane.querySelectorAll('.el-table__body tbody tr')[1];
      return JSON.stringify({
        left: parseFloat(el.style.left),
        width: parseFloat(el.style.width),
        on: !!row?.querySelector('.el-switch.is-checked'),
        hint: (pane.querySelector('.ridge-hint')?.textContent || '').trim(),
      });
    })()`))
    check('开「骑缝」→ 画布半宽且贴右缘',
      ridgeToggled && ridge.on && Math.abs(ridge.width - 10) < 0.05
        && Math.abs(ridge.left + ridge.width - 100) < 0.05
        && ridge.hint.includes('第 1 页右缘') && ridge.hint.includes('第 2 页左缘'),
      JSON.stringify(ridge))
    await shot('B06-ridge.png')

    // B05：挪开后保存成功，后端能查到这条方案（脚本最后会删掉它）
    await clickBtn('保存方案')
    await sleep(1500)
    const savedMsgs = await messages()
    const savedOk = (savedMsgs || []).some((m) => m.includes('方案已保存'))
    const saved = (await schemesNow()).find((x) => x.name === schemeName)
    if (saved) createdSchemeId = saved.id
    check('挪开后保存成功且 API 可查到 2 条', savedOk && saved && (saved.items || []).length === 2,
      `msg=${JSON.stringify(savedMsgs)} saved=${!!saved} items=${saved ? (saved.items || []).length : 0}`)
    const ridgeItem = (saved?.items || []).find((i) => i.ridge === 1 || i.ridge === true || i.ridge === '1')
    check('保存后接口里该条目 ridge=1', !!ridgeItem, `items=${JSON.stringify(saved?.items || [])}`)
    console.log(`  接口条目: ${JSON.stringify(saved?.items || [])}`)
    await shot('B06-saved.png')

    const realErrors = errors.filter((e) => e && !/favicon|ResizeObserver/i.test(e))
    check('页面无 JS 异常', realErrors.length === 0, realErrors.join(' | ').slice(0, 300))
  } finally {
    // 本脚本自己建的临时方案，跑完删掉，不污染演示数据
    if (createdSchemeId) {
      try {
        await fetch(`${API}/document/seal-schemes/${createdSchemeId}`, { method: 'DELETE', headers: authHeader })
      } catch { }
    }
    try { ws?.close() } catch { }
    chrome.kill()
  }
  console.log(failed === 0 ? '\n==== 全部通过 ====' : `\n==== ${failed} 项失败 ====`)
  process.exit(failed === 0 ? 0 : 1)
}

main().catch((e) => { console.error('执行失败: ' + e.message); process.exit(1) })
