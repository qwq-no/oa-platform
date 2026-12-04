/**
 * 印章方案画布（自 ui-seal-scheme.mjs 迁移）：多章 / 重叠提示 / 点选 / 右下 / 跨页页对 / 多页预览。
 * 断言语义与原脚本一致（15 条），B18 排版 3 条，B20 跨页页对 3 条 → 共 21 条；
 * 模板取「页数最多」的那一个；末页断言按分页器实测页数走，不写死 2 页。
 * 证据目录由 PW_OUT_DIR 控制，默认 docs/evidence/_pw。
 */
import { test } from '@playwright/test'
import { mkdir } from 'node:fs/promises'
import { join } from 'node:path'
import { API, login, authState } from '../fixtures/auth.js'
import { outDir } from '../paths.js'

test('印章方案：多章/重叠/点选/右下/跨页/多页（21 断言）', async ({ page, request }) => {
  test.setTimeout(180_000)
  await mkdir(outDir, { recursive: true })

  const auth = await login(request)
  const authHeader = { Authorization: `Bearer ${auth.accessToken}` }
  const getJson = async (url) => (await request.fetch(url, { headers: authHeader })).json()

  // 优先选页数最多的模板；/page-count 缺席时退回第一个模板、按 1 页处理
  const templates = (await getJson(`${API}/document/templates`)).data || []
  if (!templates.length) throw new Error('没有模板，无法测印章方案')
  let chosen = templates[0]
  let chosenPages = 1
  let contractReady = false
  for (const t of templates) {
    const r = await request.fetch(`${API}/document/files/${t.docxFileId}/page-count`, { headers: authHeader })
    if (!r.ok()) break
    const n = Number((await r.json())?.data) || 0
    if (n > 0) contractReady = true
    if (n > chosenPages) {
      chosen = t
      chosenPages = n
    }
  }
  const canPage = chosenPages >= 2
  console.log(`模板: ${chosen.name}（${chosenPages} 页）｜page-count 契约: ${contractReady ? '已上线' : '未上线'}`)

  const schemeName = `B14-${Date.now()}`
  let createdSchemeId = null
  let legacySchemeId = null
  const schemesNow = async () => (await getJson(`${API}/document/seal-schemes?templateId=${chosen.id}`)).data || []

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

  const pane = page.locator('.el-tab-pane:visible')
  const row = (i) => pane.locator('.el-table__body tbody tr').nth(i)

  /** 某行的「跨页」开关（B20 起没有方向下拉） */
  const ridgeSwitch = (i) => row(i).locator('.el-switch').first()
  const ridgeDisabled = async (i) => (((await ridgeSwitch(i).getAttribute('class')) || '').includes('is-disabled'))
  /** 点某行的「跨页」开关；返回 on / off / disabled */
  const toggleRidge = async (i) => {
    if (await ridgeDisabled(i)) return 'disabled'
    await ridgeSwitch(i).click()
    await page.waitForTimeout(400)
    return (((await ridgeSwitch(i).getAttribute('class')) || '').includes('is-checked')) ? 'on' : 'off'
  }

  const state = () => page.evaluate(() => {
    const p = Array.from(document.querySelectorAll('.el-tab-pane')).find((e) => e.offsetParent !== null)
    const imgs = Array.from(p.querySelectorAll('.seal-on-page'))
    const rows = Array.from(p.querySelectorAll('.el-table__body tbody tr'))
    return JSON.stringify({
      seals: imgs.length,
      rows: rows.length,
      current: rows.findIndex((tr) => tr.classList.contains('current-row')),
      styles: imgs.map((el) => ({ left: el.style.left, top: el.style.top, width: el.style.width })),
    })
  }).then(JSON.parse)

  const messages = () => page.locator('.el-message__content').allTextContents()
  const overlapCount = () => pane.locator('.seal-on-page.overlap').count()
  const clickPager = (text) => pane.locator('.pp-pager-btn').filter({ hasText: text }).first().click()

  const errors = []
  page.on('pageerror', (e) => errors.push(e.message))

  try {
    await authState(page, auth)
    await page.goto('/document/settings')
    await page.locator('.tpl-item').first().waitFor()

    // 多页模板不是默认第一个时，先点左侧列表切过去
    if (chosen.id !== templates[0].id) {
      await page.locator('.tpl-item').filter({ hasText: chosen.name }).first().click()
      await page.waitForTimeout(1500)
    }

    // 切到「印章位置」页签
    await page.locator('.el-tabs__item').filter({ hasText: '印章位置' }).first().click()
    await pane.locator('.seal-layer').waitFor()
    await page.waitForTimeout(500)

    // 新建一个空方案再逐枚加入，避免依赖库里已有方案的数据
    await pane.getByRole('button', { name: '新建', exact: true }).click()
    await page.waitForTimeout(400)
    const nameInput = pane.locator('.el-form-item').filter({ hasText: '方案名' }).first().locator('input')
    await nameInput.fill(schemeName)
    await nameInput.blur()
    for (let i = 0; i < 2; i++) {
      await pane.getByRole('button', { name: '加入本方案', exact: true }).click()
      await page.waitForTimeout(400)
    }

    let s = await state()
    console.log(`初始: 画布 ${s.seals} 枚 / 表格 ${s.rows} 行`)
    await check('画布章数 == 方案条目数（2 枚）', async () => ({
      ok: s.seals === 2 && s.rows === 2, detail: JSON.stringify({ seals: s.seals, rows: s.rows }),
    }))

    // B05：两章同位置 → 画布红框
    const overlapBefore = await overlapCount()
    await check('重叠章带 .overlap 红框（2 枚）', async () => ({ ok: overlapBefore === 2, detail: `overlap=${overlapBefore}` }))

    // B05：有重叠时点保存 → 前端拦下，不发请求、不落库
    await pane.getByRole('button', { name: '保存方案', exact: true }).click()
    await page.waitForTimeout(600)
    const msgs = await messages()
    const overlapMsg = (msgs || []).find((m) => m.includes('重叠了') && m.includes('第 1 页')) || ''
    const blockedSave = (await schemesNow()).find((x) => x.name === schemeName)
    await check('重叠时点「保存方案」→ 提示且未落库', async () => ({
      ok: !!overlapMsg && !blockedSave,
      detail: `msg=${overlapMsg || JSON.stringify(msgs)} saved=${!!blockedSave}`,
    }))
    console.log(`  提示原文: ${overlapMsg || '(无)'}`)
    await shot('B14-overlap.png')

    // B05：挪开第二枚 → 红框消失
    await pane.getByRole('button', { name: '右下', exact: true }).click()
    await page.waitForTimeout(500)
    const overlapAfter = await overlapCount()
    await check('挪开后 .overlap 红框消失', async () => ({ ok: overlapAfter === 0, detail: `overlap=${overlapAfter}` }))
    await shot('B14-no-overlap.png')

    // 1) 点第 2 个章 → 表格当前行索引 1
    await page.locator('.seal-on-page[data-seal-index="1"]').first().click({ force: true })
    await page.waitForTimeout(300)
    s = await state()
    await check('点第 2 个章 → 表格当前行索引为 1', async () => ({ ok: s.current === 1, detail: `current=${s.current}` }))
    await shot('B14-two-seals.png')

    // 2) 改 X 输入框（+5）→ 该章 style.left 变化，且变化量约 5
    const beforeX = parseFloat(s.styles[1].left)
    // 与原脚本一致：走原生 setter（el-input-number 的 aria-disabled 停在初值 true，
    // Playwright 的 fill 会据此判不可编辑；实际 input.disabled=false、类名无 is-disabled）
    await page.evaluate((v) => {
      const p = Array.from(document.querySelectorAll('.el-tab-pane')).find((e) => e.offsetParent !== null)
      const input = p.querySelectorAll('.seal-xy .el-input-number input')[0]
      const setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set
      setter.call(input, v)
      input.dispatchEvent(new Event('input', { bubbles: true }))
      input.dispatchEvent(new Event('change', { bubbles: true }))
      input.blur()
    }, String((beforeX + 5).toFixed(2)))
    await page.waitForTimeout(500)
    s = await state()
    const afterX = parseFloat(s.styles[1].left)
    await check('改 X 输入框（+5）→ 该章 style.left 变化', async () => ({
      ok: Math.abs(afterX - (beforeX + 5)) < 0.05, detail: `${beforeX} -> ${afterX}`,
    }))

    // 3) 点「右下」→ 选中章 x=70.48 / y=79.12（容差 ±0.02）
    await pane.getByRole('button', { name: '右下', exact: true }).click()
    await page.waitForTimeout(500)
    s = await state()
    const x = parseFloat(s.styles[1].left)
    const y = parseFloat(s.styles[1].top)
    await check('「右下」→ x=70.48 / y=79.12', async () => ({
      ok: Math.abs(x - 70.48) <= 0.02 && Math.abs(y - 79.12) <= 0.02, detail: `x=${x} y=${y}`,
    }))
    await shot('B14-bottom-right.png')

    // B11/B20：跨页按「页对」——开关 = 跨 page/page+1，两页都能拖；最后一页不能开
    if (canPage) {
      const picked = await toggleRidge(1)
      await page.waitForTimeout(400)
      const ridge = await page.evaluate(() => {
        const p = Array.from(document.querySelectorAll('.el-tab-pane')).find((e) => e.offsetParent !== null)
        const el = p.querySelector('.seal-on-page[data-seal-index="1"][data-seal-half="own"]')
        if (!el) return { missing: true }
        const left = parseFloat(el.style.left)
        const width = parseFloat(el.style.width)
        return {
          left, width,
          rightEdge: left + width,
          visibleWidth: Math.min(100, left + width) - Math.max(0, left),
          hint: (p.querySelector('.ridge-hint')?.textContent || '').trim(),
        }
      })
      await check('开「跨页」→ 画布半宽且贴右缘', async () => ({
        ok: picked === 'on' && !ridge.missing
          && Math.abs(ridge.left - 90) < 0.05 && Math.abs(ridge.width - 20) < 0.05
          && Math.abs(ridge.rightEdge - 110) < 0.05 && Math.abs(ridge.visibleWidth - 10) < 0.1
          && ridge.hint.includes('跨页'),
        detail: JSON.stringify({ picked, ...ridge }),
      }))
      const pairText = (await row(1).locator('.ridge-pair').first().textContent() || '').trim()
      await check('表格跨页列显示「第 1–2 页」区间', async () => ({
        ok: pairText === '第 1–2 页', detail: `text=${pairText}`,
      }))
      await shot('B14-page1-right.png')

      // B11：翻页按钮 + 下一页左缘的另一半
      await clickPager('下一页')
      await page.waitForTimeout(1200)
      const next = await page.evaluate(() => {
        const p = Array.from(document.querySelectorAll('.el-tab-pane')).find((e) => e.offsetParent !== null)
        const el = p.querySelector('.seal-on-page[data-seal-index="1"][data-seal-half="next"]')
        const pageText = (p.querySelector('.pp-pager-text')?.textContent || '').trim()
        if (!el) return { missing: true, pageText }
        const left = parseFloat(el.style.left)
        const width = parseFloat(el.style.width)
        return {
          pageText, left, width, top: parseFloat(el.style.top),
          visibleWidth: Math.min(100, left + width) - Math.max(0, left),
        }
      })
      await check('翻到下一页 → 跨页章在左缘露出另一半', async () => ({
        ok: !next.missing && next.pageText.includes('第 2/')
          && Math.abs(next.left + 10) < 0.05 && Math.abs(next.width - 20) < 0.05
          && Math.abs(next.visibleWidth - 10) < 0.1,
        detail: JSON.stringify(next),
      }))
      await shot('B14-page2-left.png')

      // B20 核心①：第 2 页上那半块也能拖，拖动只改 y（表格位置列跟着变）
      const dragBox = await pane
        .locator('.seal-on-page[data-seal-index="1"][data-seal-half="next"]').first().boundingBox()
      const gripX = dragBox.x + dragBox.width * 0.75
      const gripY = dragBox.y + dragBox.height / 2
      await page.mouse.move(gripX, gripY)
      await page.mouse.down()
      await page.mouse.move(gripX, gripY - 60, { steps: 8 })
      await page.mouse.up()
      await page.waitForTimeout(500)
      const afterDrag = await page.evaluate(() => {
        const p = Array.from(document.querySelectorAll('.el-tab-pane')).find((e) => e.offsetParent !== null)
        const el = p.querySelector('.seal-on-page[data-seal-index="1"][data-seal-half="next"]')
        const tr = p.querySelectorAll('.el-table__body tbody tr')[1]
        return {
          top: el ? parseFloat(el.style.top) : NaN,
          posText: tr ? (tr.querySelectorAll('td')[2]?.textContent || '').trim() : '',
        }
      })
      await check('第 2 页拖跨页章 → 表格位置列 y 变化', async () => {
        const cellY = parseFloat((afterDrag.posText.split(',')[1] || '').trim())
        return {
          ok: Math.abs(afterDrag.top - next.top) > 1 && Number.isFinite(cellY) && Math.abs(cellY - afterDrag.top) < 0.02,
          detail: `top ${next.top} -> ${afterDrag.top} posText=${afterDrag.posText}`,
        }
      })
      await shot('B20-page2-dragged.png')

      // B20 核心②：切回第 1 页，另一页的副本 top 跟着同步（同一个 item）
      await clickPager('上一页')
      await page.waitForTimeout(1200)
      const synced = await page.evaluate(() => {
        const p = Array.from(document.querySelectorAll('.el-tab-pane')).find((e) => e.offsetParent !== null)
        const el = p.querySelector('.seal-on-page[data-seal-index="1"][data-seal-half="own"]')
        return { top: el ? parseFloat(el.style.top) : NaN, pageText: (p.querySelector('.pp-pager-text')?.textContent || '').trim() }
      })
      await check('第 2 页拖动 → 第 1 页副本 top 同步', async () => ({
        ok: synced.pageText.includes('第 1/') && Math.abs(synced.top - afterDrag.top) < 0.05
          && Math.abs(synced.top - next.top) > 1,
        detail: `page2.top=${afterDrag.top} page1.top=${synced.top} before=${next.top} text=${synced.pageText}`,
      }))
      await shot('B20-page1-synced.png')
    } else {
      for (const name of ['开「跨页」→ 画布半宽且贴右缘', '表格跨页列显示「第 1–2 页」区间',
        '翻到下一页 → 跨页章在左缘露出另一半', '第 2 页拖跨页章 → 表格位置列 y 变化',
        '第 2 页拖动 → 第 1 页副本 top 同步', '最后一页不能开跨页',
        '保存后接口里该条目 ridgeSide=RIGHT', '翻到第 2 页加的章 page=2']) {
        console.log(`  [WAIT] ${name}  （需要 ≥2 页模板且 B12 /page-count 上线）`)
      }
    }

    // B05：挪开后保存成功，后端能查到这条方案（脚本最后会删掉它）
    await pane.getByRole('button', { name: '保存方案', exact: true }).click()
    await page.waitForTimeout(1500)
    const savedMsgs = await messages()
    const savedOk = (savedMsgs || []).some((m) => m.includes('方案已保存'))
    const saved = (await schemesNow()).find((x) => x.name === schemeName)
    if (saved) createdSchemeId = saved.id
    await check('挪开后保存成功且 API 可查到 2 条', async () => ({
      ok: savedOk && !!saved && (saved.items || []).length === 2,
      detail: `msg=${JSON.stringify(savedMsgs)} saved=${!!saved} items=${saved ? (saved.items || []).length : 0}`,
    }))
    if (canPage) {
      const ridgeItem = (saved?.items || []).find((i) => i.ridgeSide === 'RIGHT' || i.ridge === 1 || i.ridge === true)
      await check('保存后接口里该条目 ridgeSide=RIGHT', async () => ({
        ok: !!ridgeItem, detail: `items=${JSON.stringify(saved?.items || [])}`,
      }))
    }
    console.log(`  接口条目: ${JSON.stringify(saved?.items || [])}`)
    await shot('B14-saved.png')

    // B11：保存后翻到最后一页再加章 → page 必须取当前预览页
    if (canPage) {
      // 末页取分页器上的总页数：写死「点一次下一页」在 3 页模板上只会落在中间页
      const pagerText = (await pane.locator('.pp-pager-text').first().textContent()) || ''
      const pagerMatch = pagerText.match(/\/\s*(\d+)\s*页/)
      const lastTotal = Math.max(pagerMatch ? Number(pagerMatch[1]) : chosenPages, 1)
      for (let i = 1; i < lastTotal; i++) {
        await clickPager('下一页')
        await page.waitForTimeout(700)
      }
      await page.waitForTimeout(800)
      await pane.getByRole('button', { name: '加入本方案', exact: true }).click()
      await page.waitForTimeout(500)
      const lastRow = pane.locator('.el-table__body tbody tr').last()
      await lastRow.locator('td').first().click() // 选中末行：原因按行显示，先选中再读
      await page.waitForTimeout(300)
      const lastPage = ((await lastRow.locator('td').nth(1).textContent()) || '').trim()
      await check(`翻到第 ${lastTotal} 页加的章 page=${lastTotal}`, async () => ({
        ok: lastPage === String(lastTotal), detail: `page=${lastPage} total=${lastTotal}`,
      }))

      // B20：最后一页没有 N+1，开关必须禁用，原因按行显示
      const lastSwitchClass = (await lastRow.locator('.el-switch').first().getAttribute('class')) || ''
      const lastDisabled = lastSwitchClass.includes('is-disabled')
      const lastWhy = ((await lastRow.locator('.ridge-why').first().textContent().catch(() => '')) || '').trim()
      await check('最后一页不能开跨页', async () => ({
        ok: lastDisabled && lastWhy.includes('不能跨页'),
        detail: `total=${lastTotal} disabled=${lastDisabled} why=${lastWhy}`,
      }))
    }

    // ===== B18：两个页签排版统一（新增 3 条，原 15 条不动） =====
    // 改前值：旧布局 + 2 枚章时，印章表格可视高度 131px（实测见 docs/evidence/B18/）
    const SEAL_TABLE_BEFORE = 131
    await shot('B18-tab-seal.png')
    const sealBtnX = (await pane.getByRole('button', { name: '保存方案', exact: true }).boundingBox())?.x ?? -1
    const sealTableH = await pane.locator('.el-table').first().evaluate((el) => el.clientHeight)

    await page.locator('.el-tabs__item').filter({ hasText: '字段标注' }).first().click()
    await page.waitForTimeout(800)
    const fieldsPane = page.locator('.el-tab-pane:visible')
    await fieldsPane.locator('.seal-layer, .anchor-box').first().waitFor({ state: 'attached' }).catch(() => { })
    const fieldsBtnX = (await fieldsPane.getByRole('button', { name: '保存', exact: true }).boundingBox())?.x ?? -1
    const hintCount = await page.locator('.hint').count()
    const fieldsTableH = await fieldsPane.locator('.el-table').first().evaluate((el) => el.clientHeight)
    await shot('B18-tab-fields.png')

    await check('两个页签的主操作按钮在同一水平位置', async () => ({
      ok: sealBtnX > 0 && Math.abs(sealBtnX - fieldsBtnX) < 8,
      detail: `seal.x=${sealBtnX} fields.x=${fieldsBtnX}`,
    }))
    await check('页面上 .hint 说明文字数量为 0', async () => ({ ok: hintCount === 0, detail: `count=${hintCount}` }))
    console.log(`  印章表格可视高度: 改前 ${SEAL_TABLE_BEFORE}px → 现在 ${sealTableH}px（字段表格 ${fieldsTableH}px）`)
    await check('印章表格可视高度比改前增加 ≥40px', async () => ({
      ok: sealTableH >= SEAL_TABLE_BEFORE + 40,
      detail: `before=${SEAL_TABLE_BEFORE} after=${sealTableH} fieldsTable=${fieldsTableH}`,
    }))

    // 字段标注第 2 页：只换图，不清空字段行（行数与第 1 页一致）
    await fieldsPane.locator('.pp-pager-btn').filter({ hasText: '下一页' }).first().click()
    await page.waitForTimeout(1200)
    const fieldsPageText = (await fieldsPane.locator('.pp-pager-text').first().textContent() || '').trim()
    await shot('B18-fields-page2.png')
    console.log(`  字段标注翻页: ${fieldsPageText}`)

    // ===== B20：存量 LEFT 载入即归一（零迁移）=====
    // 接口直接写一条 ridgeSide=LEFT / page=2 的老数据，界面上必须是「第 1–2 页」+ 开关开
    if (canPage) {
      await page.locator('.el-tabs__item').filter({ hasText: '印章位置' }).first().click()
      await page.waitForTimeout(600)
      const legacyName = `B20-LEFT-${Date.now()}`
      const legacyRes = await request.post(`${API}/document/seal-schemes`, {
        headers: authHeader,
        data: {
          templateId: chosen.id,
          name: legacyName,
          items: [{
            sealId: saved?.items?.[0]?.sealId || 22, page: 2, xPct: 0, yPct: 60,
            diameterPct: 20, diameterMm: 42, opacity: 0.9, ridgeSide: 'LEFT', ridge: true,
          }],
        },
      })
      const legacyId = (await legacyRes.json().catch(() => ({})))?.data?.id
      legacySchemeId = legacyId || null
      // 点同一个模板 = 重新拉方案列表（新方案才会出现在下拉里）
      await page.locator('.tpl-item').filter({ hasText: chosen.name }).first().click()
      await page.waitForTimeout(1800)
      // 下拉是异步拉的：轮询到出现为止（最多约 10s），中途再点一次模板触发刷新
      const schemeSelect = pane.locator('.el-form-item').filter({ hasText: '印章方案' }).first().locator('.el-select').first()
      const legacyOpt = page.locator('.el-select-dropdown:visible .el-select-dropdown__item')
        .filter({ hasText: legacyName }).first()
      let optFound = 0
      for (let i = 0; i < 12 && !optFound; i++) {
        if (!(await page.locator('.el-select-dropdown:visible').count())) {
          await schemeSelect.click()
        }
        await page.waitForTimeout(600)
        optFound = await legacyOpt.count()
        if (optFound) break
        if (i === 4 || i === 8) {
          await page.keyboard.press('Escape')
          await page.waitForTimeout(200)
          await page.locator('.tpl-item').filter({ hasText: chosen.name }).first().click()
          await page.waitForTimeout(1500)
        }
      }
      if (optFound) {
        await legacyOpt.click()
        await page.waitForTimeout(900)
      }
      const legacyRow = await page.evaluate(() => {
        const p = Array.from(document.querySelectorAll('.el-tab-pane')).find((e) => e.offsetParent !== null)
        const tr = p.querySelectorAll('.el-table__body tbody tr')[0]
        if (!tr) return { missing: true }
        const sw = tr.querySelector('.el-switch')
        return {
          page: (tr.querySelectorAll('td')[1]?.textContent || '').trim(),
          pair: (tr.querySelector('.ridge-pair')?.textContent || '').trim(),
          on: (sw?.className || '').includes('is-checked'),
        }
      })
      await check('存量 LEFT 载入即归一（page 2 → 1，显示「第 1–2 页」）', async () => ({
        ok: !!optFound && legacyRow.page === '1' && legacyRow.pair === '第 1–2 页' && legacyRow.on,
        detail: `opt=${optFound} id=${legacyId} status=${legacyRes.status()} ${JSON.stringify(legacyRow)}`,
      }))
      if (legacyId) {
        await request.delete(`${API}/document/seal-schemes/${legacyId}`, { headers: authHeader }).catch(() => { })
        legacySchemeId = null
      }
    }

    const realErrors = errors.filter((e) => e && !/favicon|ResizeObserver/i.test(e))
    await check('页面无 JS 异常', async () => ({ ok: realErrors.length === 0, detail: realErrors.join(' | ').slice(0, 300) }))
  } finally {
    // 本 spec 自己建的临时方案，跑完删掉，不污染演示数据
    if (legacySchemeId) {
      try {
        await request.delete(`${API}/document/seal-schemes/${legacySchemeId}`, { headers: authHeader })
      } catch { }
    }
    if (createdSchemeId) {
      try {
        await request.delete(`${API}/document/seal-schemes/${createdSchemeId}`, { headers: authHeader })
      } catch { }
    }
  }

  const failed = results.filter((r) => !r.ok)
  if (failed.length) throw new Error(`${failed.length} 条断言失败: ${failed.map((f) => f.name).join(' / ')}`)
})
