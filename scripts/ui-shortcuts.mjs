#!/usr/bin/env node
/**
 * 设置页快捷键验证：Delete 删选中、Ctrl+Z 撤回、Ctrl+S 保存并把撤销基准清零。
 *   node scripts/ui-shortcuts.mjs
 * 退出码 0 = 三项都符合预期。
 */
import { spawn } from 'node:child_process'
import { mkdtemp } from 'node:fs/promises'
import { tmpdir } from 'node:os'
import { join } from 'node:path'

const WEB = 'http://localhost:5173'
const API = 'http://localhost:8080/api'
const CHROME = 'C:/Program Files/Google/Chrome/Application/chrome.exe'
const PORT = 9227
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
  // B30：跑之前先把「订舱托书」的字段快照下来，结束时原样写回——本脚本会拖动 + Ctrl+S 真保存，
  // 历史上门禁每跑一次就把「委托编号」往右推一点，直到贴死右边界（x+w=100），拖动断言必红。
  const templates = (await (await fetch(`${API}/document/templates`, { headers: authHeader })).json())?.data || []
  const tpl = templates.find((t) => t.name === '订舱托书')
  if (!tpl) throw new Error('找不到模板「订舱托书」')
  const fieldsOf = async () => {
    const r = await fetch(`${API}/document/templates/${tpl.id}/layout-fields`, { headers: authHeader })
    return (await r.json())?.data || []
  }
  const snapshot = await fieldsOf()
  const snapKey = (list) => list.map((f) => [f.fieldKey, f.xPct, f.yPct, f.wPct, f.hPct].join('|')).join(';')
  let restored = false
  const restore = async () => {
    if (restored) return
    restored = true
    try {
      const r = await fetch(`${API}/document/templates/${tpl.id}/layout-fields`, {
        method: 'PUT',
        headers: { ...authHeader, 'Content-Type': 'application/json' },
        body: JSON.stringify(snapshot),
      })
      console.log(`  已还原 ${snapshot.length} 条字段（status=${r.status}）`)
    } catch (e) {
      console.log(`  还原失败: ${e.message}`)
    }
  }
  const profile = await mkdtemp(join(tmpdir(), 'oa-keys-'))
  const chrome = spawn(CHROME, ['--headless=new', `--remote-debugging-port=${PORT}`,
    `--user-data-dir=${profile}`, '--no-first-run', '--disable-gpu',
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

    await send('Runtime.enable')
    await send('Page.enable')
    await send('Page.navigate', { url: WEB })
    await sleep(1200)
    await evalJs(`localStorage.setItem('accessToken', ${JSON.stringify(auth.accessToken)});
      localStorage.setItem('user', ${JSON.stringify(JSON.stringify(auth.user || {}))});`)
    await send('Page.navigate', { url: WEB + '/document/settings' })
    await sleep(3500)

    // 键盘事件直接在页面里派发：我们的监听挂在 window 上，语义一致且不弹浏览器对话框
    const key = (k, opts = {}) => evalJs(`window.dispatchEvent(new KeyboardEvent('keydown', ${JSON.stringify({
      key: k, bubbles: true, cancelable: true, ...opts,
    })}))`)

    // 页面上有两个表格（字段标注 / 印章位置），只有当前页签的算数；按页签取，别把印章方案的行数混进来
    const VISIBLE_PANE = `(Array.from(document.querySelectorAll('.el-tab-pane')).find((e) => e.offsetParent !== null) || document)`
    const rowCount = () => evalJs(`${VISIBLE_PANE}.querySelectorAll('.el-table__body tbody tr').length`)
    const boxCount = () => evalJs(`${VISIBLE_PANE}.querySelectorAll('.anchor-box').length`)

    // 模板列表可能比页面慢，点不中就重试；一直点不到就报错，别在别的模板上继续跑
    // （写错的后果是 Ctrl+S 会把拖动保存进别的模板，而还原只还原订舱托书）
    let picked = false
    for (let i = 0; i < 24 && !picked; i++) {
      picked = await evalJs(`(() => {
        const el = Array.from(document.querySelectorAll('.tpl-item'))
          .find((e) => (e.querySelector('.name')?.textContent || '').trim() === '订舱托书');
        if (!el) return false;
        el.click();
        return true;
      })()`)
      if (!picked) await sleep(250)
    }
    if (!picked) throw new Error('模板列表没加载出「订舱托书」')

    // 点模板后字段是异步拉的，偶尔还会先跑一次静默识别；等「工具栏没有 loading 按钮 + 行数不变」再断言。
    // 只等行数会在慢机器上等进半成品（24 行也能稳定 750ms），随后识别补行把删除/撤销的基准全打乱。
    const busy = () => evalJs(`document.querySelectorAll('.toolbar button.is-loading').length`)
    let lastRows = -1
    let stableTimes = 0
    for (let i = 0; i < 60; i++) {
      const n = await rowCount()
      const b = await busy()
      if (n > 0 && b === 0 && n === lastRows) stableTimes++
      else stableTimes = 0
      lastRows = n
      if (stableTimes >= 3) break
      await sleep(250)
    }

    const before = await rowCount()
    console.log(`初始表格行数 ${before}`)
    check('页面加载出字段行', before > 0, `rows=${before}`)

    // 0) 新增字段 → 行数 +1 → Ctrl+Z 撤回（顺带验证按钮只有一个、不是重复的）
    const addBtns = await evalJs(`Array.from(document.querySelectorAll('.toolbar button'))
      .filter(b => /新增/.test(b.textContent)).map(b => b.textContent.trim()).join('|')`)
    check('只有一个新增按钮', addBtns === '新增字段', `按钮=${addBtns}`)
    await evalJs(`Array.from(document.querySelectorAll('.toolbar button'))
      .find(b => b.textContent.trim() === '新增字段').click()`)
    await sleep(400)
    check('新增字段加一行', (await rowCount()) === before + 1, `rows=${await rowCount()}`)
    await key('z', { ctrlKey: true })
    await sleep(400)
    check('Ctrl+Z 撤回新增', (await rowCount()) === before, `rows=${await rowCount()}`)

    // 1) 选中一个框 → Delete 删掉
    await evalJs(`${VISIBLE_PANE}.querySelector('.anchor-box').dispatchEvent(new MouseEvent('mousedown', {bubbles: true}))`)
    await sleep(200)
    await key('Delete')
    await sleep(400)
    const afterDel = await rowCount()
    check('Delete 删掉选中的一行', afterDel === before - 1, `${before} -> ${afterDel}`)
    const nums = await evalJs(`Array.from(${VISIBLE_PANE}.querySelectorAll('.anchor-no')).map(e => e.textContent.trim()).join(',')`)
    const seq = (nums || '').split(',').filter(Boolean).map(Number)
    const sequential = seq.every((n, i) => n === i + 1)
    check('删除后序号仍然连续', sequential, `序号=${nums}`)

    // 2) Ctrl+Z 还原
    await key('z', { ctrlKey: true })
    await sleep(400)
    const afterUndo = await rowCount()
    check('Ctrl+Z 撤回删除', afterUndo === before, `${afterDel} -> ${afterUndo}`)

    // 3) 再撤一次：栈已空，不该把页面弄乱（应提示无操作）
    await key('z', { ctrlKey: true })
    await sleep(300)
    const afterSecondUndo = await rowCount()
    check('栈空后再 Ctrl+Z 不改变数据', afterSecondUndo === before, `rows=${afterSecondUndo}`)

    // 4) 拖动一个框，再 Ctrl+Z 复原
    const box = JSON.parse(await evalJs(`(() => {
      const el = ${VISIBLE_PANE}.querySelector('.anchor-box');
      const r = el.getBoundingClientRect();
      return JSON.stringify({ x: Number(el.style.left.replace('%','')), wPct: Number(el.style.width.replace('%','')), left: r.left, top: r.top, w: r.width, h: r.height });
    })()`))
    const cx = box.left + box.w / 2
    const cy = box.top + box.h / 2
    const mouse = (type, x, y) => send('Input.dispatchMouseEvent', {
      type, x, y, button: 'left', clickCount: type === 'mouseMoved' ? 0 : 1,
    })
    // 贴右边（x + w > 95）就往左拖，否则往右；断言按实际方向算正负，不写死方向
    const dir = box.x + box.wPct > 95 ? -1 : 1
    console.log(`  拖动方向 ${dir > 0 ? '右' : '左'}（x=${box.x} w=${box.wPct} → x+w=${(box.x + box.wPct).toFixed(2)}）`)
    await mouse('mouseMoved', cx, cy)
    await mouse('mousePressed', cx, cy)
    await mouse('mouseMoved', cx + dir * 60, cy + 20)
    await mouse('mouseReleased', cx + dir * 60, cy + 20)
    await sleep(400)
    const movedX = await evalJs(`Number(${VISIBLE_PANE}.querySelector('.anchor-box').style.left.replace('%',''))`)
    check('拖动改变了位置', (movedX - box.x) * dir > 0.3, `${box.x} -> ${movedX}（方向 ${dir > 0 ? '右' : '左'}）`)
    await key('z', { ctrlKey: true })
    await sleep(400)
    const backX = await evalJs(`Number(${VISIBLE_PANE}.querySelector('.anchor-box').style.left.replace('%',''))`)
    check('Ctrl+Z 复原拖动', Math.abs(backX - box.x) < 0.05, `${movedX} -> ${backX}（原 ${box.x}）`)

    // 5) Ctrl+S 保存 → 撤销基准清零
    const saveResp = evalJs(`(async () => {
      const r = await fetch('/api/document/templates', { headers: {} }).catch(() => null);
      return 'ok';
    })()`)
    await saveResp
    await key('s', { ctrlKey: true })
    await sleep(1500)
    const undoDisabled = await evalJs(`(() => {
      const btn = Array.from(document.querySelectorAll('.toolbar button')).find(b => b.textContent.trim() === '撤回');
      return btn ? btn.disabled : 'no-button';
    })()`)
    check('Ctrl+S 保存后「撤回」按钮变灰', undoDisabled === true, `disabled=${undoDisabled}`)

    // 6) 保存后 Ctrl+Z 不应再改动数据
    const rowsAfterSave = await rowCount()
    await key('z', { ctrlKey: true })
    await sleep(400)
    check('保存后 Ctrl+Z 不越界撤回', (await rowCount()) === rowsAfterSave)

    // 7) B30：写回跑前快照，再 GET 回来逐条核对（本脚本的拖动 + Ctrl+S 都会改真实数据）
    await restore()
    const finalFields = await fieldsOf()
    check('跑完还原模板字段（与快照逐条相等）', snapKey(finalFields) === snapKey(snapshot),
      `before=${snapshot.length} after=${finalFields.length}`)

    const realErrors = errors.filter((e) => e && !/favicon|ResizeObserver/i.test(e))
    check('页面无 JS 异常', realErrors.length === 0, realErrors.join(' | ').slice(0, 300))
  } finally {
    await restore()
    try { ws?.close() } catch { }
    chrome.kill()
  }
  console.log(failed === 0 ? '\n==== 全部通过 ====' : `\n==== ${failed} 项失败 ====`)
  process.exit(failed === 0 ? 0 : 1)
}

main().catch((e) => { console.error('执行失败: ' + e.message); process.exit(1) })
