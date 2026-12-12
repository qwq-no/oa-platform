/**
 * 演示场景 03（`77`）：请假多级审批闭环。
 *
 * 演什么：组员提交 5 天年假 → 部门负责人批第 1 级（批完**仍在待审批**）→
 * 上级部门负责人批第 2 级（批完全通过）→ 申请人看审批链时间轴（两级都绿）→ 撤销回滚额度。
 *
 * 为什么用「年假 5 天 + 最后撤销」：
 * - 5 天年假是规则里**必然两级**的量级（`60` 的语义规则），能演出「中间级批完仍待审批」；
 * - 年假有额度（`31` 的 `leave_balance`，按工龄 5 天），批完再撤销会把额度回滚，
 *   所以这一场**可以重复演**（结束时这张单是「已撤回」，不占额度）。
 * - 账目：每次跑多一行「已撤回」的年假单，不删库、不写 SQL（`D-26`）。
 *
 * 数据口径：申请人 `EMP9012` 黄子涵（人事组，工龄 3 年 → 年假 5 天），
 * 第 1 级 = `EMP0005` 孙丽华（部门负责人），第 2 级 = `EMP0004` 陈雅琴（上级部门负责人）。
 */
import { test } from '@playwright/test'
import {
  prepare, step, dwell, finish, holdOnFailure, shot, saveVideo, loginUi, logoutUi, openMenu, demoCfg,
  assertCaptionInsideViewport, blockOffline, apiToken, apiGet, listQuery, waitRowVisible,
} from '../../utils/demo.js'

const TOTAL = 15
const APPLICANT = 'EMP9012' // 黄子涵（组员，年假余额 5 天）
const LEVEL1 = 'EMP0005' // 孙丽华（部门负责人）
const LEVEL2 = 'EMP0004' // 陈雅琴（上级部门负责人）
const REASON = '演示：暑假陪家人，请五天年假'

test.use({ viewport: demoCfg.viewport })

test('03 请假多级：提交 → 一级批 → 二级批 → 时间轴 → 撤销', async ({ page, request }) => {
  test.setTimeout(240_000)
  await prepare(page)
  await blockOffline(page)

  // ---------- 演示准备：挑一个星期（不写死日期，`76` 的教训）----------
  // 年假额度按「开始日期所在年」记 5 天，一场批完就用掉了；所以优先挑一个
  // **今年还没演过**的年份，再在那年 8 月之后找一个与现有请假不重叠的周一。
  const token = await apiToken(request, APPLICANT)
  const mine = await apiGet(request, token, `/leaves/my?${listQuery(200)}`)
  const active = (mine.records || []).filter((l) => l.status !== 'cancelled')
  const yearOf = (s) => String(s || '').slice(0, 4)
  const year = [2027, 2028, 2029].find(
    (y) => !active.some((l) => l.leaveType === 'annual' && yearOf(l.startDate) === String(y)),
  )
  if (!year) throw new Error('2027–2029 的年假额度都演过了，先跑 reset-demo-data')
  const iso = (d) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
  const startDays = (() => {
    const d = new Date(year, 7, 1)
    while (d.getDay() !== 1) d.setDate(d.getDate() + 1)
    for (let i = 0; i < 26; i++) {
      const mon = new Date(d)
      mon.setDate(mon.getDate() + i * 7)
      const fri = new Date(mon)
      fri.setDate(fri.getDate() + 4)
      const hit = active.some((l) => l.startDate <= iso(fri) && l.endDate >= iso(mon))
      if (!hit) return { mon, fri }
    }
    throw new Error('这一年 8 月之后找不到 5 个连续空工作日')
  })()
  const START = iso(startDays.mon)
  const END = iso(startDays.fri)
  console.log(`  [准备] 本次演 ${year} 年第一批年假：${START} ~ ${END}（5 个工作日）`)

  const menu = page.locator('.el-menu').first()
  const formItem = (label) => page.locator('.el-form-item').filter({ hasText: label }).first()
  const pickSelect = async (root, label, optionText) => {
    await root.locator('.el-form-item').filter({ hasText: label }).locator('.el-select').first().click()
    await page.locator('.el-select__popper:visible .el-select-dropdown__item').filter({ hasText: optionText }).first().click()
  }
  const pickDate = async (root, label, value) => {
    const input = root.locator('.el-form-item').filter({ hasText: label }).locator('input').first()
    await input.fill(value)
    await page.keyboard.press('Enter')
  }
  // 审批弹窗（ElMessageBox.prompt）：填意见 → 确定
  const approveWith = async (comment) => {
    const box = page.locator('.el-message-box')
    await box.waitFor()
    await page.waitForTimeout(300)
    const hint = (await box.locator('.el-message-box__message').first().textContent())?.trim() || ''
    await box.locator('textarea, input').first().fill(comment)
    await box.locator('.el-message-box__btns .el-button--primary').click()
    await page.locator('.el-message').first().waitFor({ timeout: 15_000 })
    await page.waitForTimeout(800)
    return hint
  }
  const tableRow = (text) => page.locator('.el-table__row').filter({ hasText: text }).first()
  const rowsText = async () =>
    (await page.locator('.el-table__row').allTextContents()).map((t) => t.replace(/\s+/g, ' ').trim())

  try {
    // ---------- 申请人：提交 ----------
    await step(page, 1, TOTAL, `组员 ${APPLICANT}（黄子涵，年假余额 5 天）登录`)
    await loginUi(page, APPLICANT)
    await menu.waitFor()
    await page.waitForTimeout(600)
    await assertCaptionInsideViewport(page, '第 1 步（登录后）')

    await step(page, 2, TOTAL, '左侧「请假管理」→「请假申请」')
    await openMenu(page, '请假管理', '请假申请')
    await page.locator('.el-form').first().waitFor()

    await step(page, 3, TOTAL, `填一张 5 天年假（${START} ~ ${END}）：超过 3 天走两级审批`, page.locator('.el-card'))
    const form = page.locator('.el-form').first()
    await pickSelect(form, '类型', '年假')
    await pickDate(form, '开始日期', START)
    await pickDate(form, '结束日期', END)
    await page.locator('textarea').first().fill(REASON)
    await dwell(page)

    await step(page, 4, TOTAL, '点「提交申请」—— 提交后立刻进审批链', page.getByRole('button', { name: '提交申请' }))
    await page.getByRole('button', { name: '提交申请' }).click()
    const okMsg = (await page.locator('.el-message').first().waitFor({ timeout: 15_000 }).then(async () =>
      (await page.locator('.el-message').first().textContent())?.trim())) || ''
    console.log(`  [断言] 提交提示 "${okMsg}" ${okMsg.includes('已提交') ? 'PASS' : 'FAIL'}`)
    // 提交没成功就没有后续可演，直接停在这里（`77` 第 2 次试跑就是被「时间重叠」坑到）
    if (!okMsg.includes('已提交')) throw new Error(`提交失败：${okMsg}`)
    await page.waitForTimeout(800)

    await step(page, 5, TOTAL, '「我的请假」：这张单的状态是「待审批」，进度「第 1/2 级 · 部门负责人」')
    await openMenu(page, '请假管理', '我的请假')
    await page.locator('.el-table').first().waitFor()
    await waitRowVisible(page, START, '我的请假') // `82`：列表是异步刷新的，等这一行真的出现
    let row = (await rowsText()).find((t) => t.includes(START))
    console.log(`  [观察] 列表行：${row?.slice(0, 120)}`)
    const submitted = !!row && /待审批/.test(row) && /第 1\/2 级/.test(row)
    console.log(`  [断言] 待审批 + 第 1/2 级 ${submitted ? 'PASS' : 'FAIL'}`)
    await shot(page, 'B77-leave-submitted-desktop.png')

    await step(page, 6, TOTAL, '看详情：审批链两级，第 1 级「审批中」、第 2 级「未开始」')
    await tableRow(START).click()
    await page.locator('.leave-detail-drawer').waitFor()
    await page.locator('.el-drawer__body .leave-chain .chain-item').first().waitFor()
    await page.waitForTimeout(700)
    const chain1 = await page.locator('.el-drawer__body .chain-item').allTextContents()
    console.log(`  [观察] 时间轴：${chain1.map((t) => t.replace(/\s+/g, ' ').trim()).join(' || ')}`)
    const chainOk1 = chain1.length === 2 && /审批中/.test(chain1[0]) && /未开始/.test(chain1[1])
    console.log(`  [断言] 两级、第 1 级审批中、第 2 级未开始 ${chainOk1 ? 'PASS' : 'FAIL'}`)
    await shot(page, 'B77-leave-chain-initial.png')
    await page.locator('.el-drawer__close-btn').first().click()
    await page.waitForTimeout(600)

    // ---------- 第 1 级审批人 ----------
    await step(page, 7, TOTAL, `换成部门负责人 ${LEVEL1}（孙丽华）登录`)
    await logoutUi(page)
    await loginUi(page, LEVEL1)
    await menu.waitFor()
    await page.waitForTimeout(600)

    await step(page, 8, TOTAL, '「请假审批」：待办里有黄子涵这张 5 天年假', page.getByRole('button', { name: 'AI 帮我处理待办' }))
    await openMenu(page, '请假管理', '请假审批')
    await page.locator('.el-table').first().waitFor()
    await page.waitForTimeout(900)
    row = tableRow(START)
    const lvl1Row = (await row.textContent({ timeout: 10_000 }).catch(() => ''))?.replace(/\s+/g, ' ').trim() || ''
    console.log(`  [观察] 第 1 级待办行：${lvl1Row.slice(0, 140)}`)
    console.log(`  [断言] 待办可见 + 当前级为第 1 级 ${/黄子涵/.test(lvl1Row) && /第 1\/2|部门负责人/.test(lvl1Row) ? 'PASS' : 'FAIL'}`)

    await step(page, 9, TOTAL, '点「同意」—— 弹窗写明「本次为第 1/2 级，批完后流转至「上级部门负责人」」', row.getByRole('button', { name: '同意' }))
    await row.getByRole('button', { name: '同意' }).click()
    const hint1 = await (async () => {
      const box = page.locator('.el-message-box')
      await box.waitFor()
      await page.waitForTimeout(300)
      const t = (await box.locator('.el-message-box__message').first().textContent())?.trim() || ''
      await shot(page, 'B77-leave-approve-hint.png')
      return t
    })()
    console.log(`  [观察] 审批弹窗原文：${hint1}`)
    console.log(`  [断言] 弹窗写明第 1/2 级与下一级 ${/第 1\/2 级/.test(hint1) && /上级部门负责人/.test(hint1) ? 'PASS' : 'FAIL'}`)

    await step(page, 10, TOTAL, '填意见并确定 —— 这张单**仍在待审批**（第 2/2 级），只是从孙丽华的待办流转到陈雅琴', page.locator('.el-message-box'))
    // 弹窗已经开着（上一步为了截图没有提交），这里直接填意见 + 确定
    await (async () => {
      const box = page.locator('.el-message-box')
      await box.locator('textarea, input').first().fill('同意，工作已交接')
      await box.locator('.el-message-box__btns .el-button--primary').click()
      await page.locator('.el-message').first().waitFor({ timeout: 15_000 })
      await page.waitForTimeout(1200)
    })()
    // 待办是按「当前审批人」过滤的：一级批完就从孙丽华的待办里走了，
    // 所以「仍待审批」要用申请人的单子来证（状态 + 当前级），不能看这张表。
    const after1 = await apiGet(request, token, `/leaves/my?${listQuery(50)}`)
    const moved = (after1.records || []).find((l) => l.startDate === START) || null
    const stillPending = moved && moved.status === 'pending' && Number(moved.currentLevel) === 2
    const goneFromTodo = (await page.locator('.el-table__row').filter({ hasText: START }).count()) === 0
    console.log(`  [观察] 一级批后：状态=${moved?.status} 当前级=${moved?.currentLevel}/${moved?.totalLevels}，`
      + `已从孙丽华待办移除=${goneFromTodo}`)
    console.log(`  [断言] 中间级批完仍待审批 ${stillPending && goneFromTodo ? 'PASS' : 'FAIL'}`)

    // ---------- 第 2 级审批人 ----------
    await step(page, 11, TOTAL, `换成上级部门负责人 ${LEVEL2}（陈雅琴）登录`)
    await logoutUi(page)
    await loginUi(page, LEVEL2)
    await menu.waitFor()
    await page.waitForTimeout(600)

    await step(page, 12, TOTAL, '「请假审批」：同一张单，当前级已经是「第 2/2 级」')
    await openMenu(page, '请假管理', '请假审批')
    await page.locator('.el-table').first().waitFor()
    await page.waitForTimeout(900)
    row = tableRow(START)
    const lvl2Row = (await row.textContent({ timeout: 10_000 }).catch(() => ''))?.replace(/\s+/g, ' ').trim() || ''
    console.log(`  [观察] 第 2 级待办行：${lvl2Row.slice(0, 140)}`)
    console.log(`  [断言] 流转到第 2/2 级 ${/第 2\/2|上级部门负责人/.test(lvl2Row) ? 'PASS' : 'FAIL'}`)

    await step(page, 13, TOTAL, '同意 —— 这是最后一级，批完该单即为「已通过」', row.getByRole('button', { name: '同意' }))
    await row.getByRole('button', { name: '同意' }).click()
    await approveWith('同意，准假')
    const after2 = await rowsText()
    console.log(`  [观察] 二级批完的待办列表：${after2.length} 行，含这张单=${after2.some((t) => t.includes(START))}`)
    console.log(`  [断言] 终审后从待办消失 ${after2.some((t) => t.includes(START)) ? 'FAIL' : 'PASS'}`)

    // ---------- 申请人的视角 ----------
    await step(page, 14, TOTAL, `换回 ${APPLICANT}（黄子涵）：「我的请假」里这张单已经是「已通过」、两级都绿`, page.locator('.header-user'))
    await logoutUi(page)
    await loginUi(page, APPLICANT)
    await menu.waitFor()
    await openMenu(page, '请假管理', '我的请假')
    await page.locator('.el-table').first().waitFor()
    await page.waitForTimeout(900)
    row = tableRow(START)
    await row.click()
    await page.locator('.el-drawer__body .chain-item').first().waitFor()
    const chain2 = await page.locator('.el-drawer__body .chain-item').allTextContents()
    const approvedTags = await page.locator('.el-drawer__body .chain-item .el-tag').allTextContents()
    console.log(`  [观察] 通过后的时间轴：${chain2.map((t) => t.replace(/\s+/g, ' ').trim()).join(' || ')}`)
    const chainOk2 = approvedTags.filter((t) => t.trim() === '已通过').length === 2
    console.log(`  [断言] 两级都「已通过」${chainOk2 ? 'PASS' : 'FAIL'}（标签：${approvedTags.join('/')}）`)
    await shot(page, 'B77-leave-chain-approved.png')

    await step(page, 15, TOTAL, '撤销这张已通过的年假（原因必填）—— 额度回滚，这一场可以重复演', page.locator('.el-drawer__close-btn'))
    await page.locator('.el-drawer__close-btn').first().click()
    await page.waitForTimeout(600)
    await row.getByRole('button', { name: '撤销' }).click()
    const box = page.locator('.el-message-box')
    await box.waitFor()
    await page.waitForTimeout(300)
    await box.locator('textarea, input').first().fill('演示结束，撤销并回滚年假额度')
    await box.locator('.el-message-box__btns .el-button--primary').click()
    await page.locator('.el-message').first().waitFor({ timeout: 15_000 })
    await page.waitForTimeout(1200)
    const finalRow = (await rowsText()).find((t) => t.includes(START)) || ''
    console.log(`  [观察] 撤销后：${finalRow.slice(0, 120)}`)
    console.log(`  [断言] 状态变「已撤回」${/已撤回/.test(finalRow) ? 'PASS' : 'FAIL'}`)
    await shot(page, 'B77-leave-cancelled.png')

    await finish(page, '五级变成两级、两级都绿、最后撤销回滚额度')
  } catch (e) {
    await holdOnFailure(page, e)
  } finally {
    if (demoCfg.videoOn) await saveVideo(page, '03-leave-flow').catch((e) => console.log(`  [WARN] 录屏保存失败: ${e.message}`))
  }
})
