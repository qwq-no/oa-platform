/**
 * 演示场景 04（`77`）：补卡闭环（员工发起 → 主管批准 → 考勤记录多一条 → 缺勤 -1）。
 *
 * 演什么：员工在「我的补卡」提交一张缺卡（上班卡或下班卡）→ 主管在「补卡审批」同意 →
 * 员工侧状态变「已通过」，「考勤记录」里那一天出现一条签到记录；
 * 同时用接口打印月度统计（`checkedDays +1 / absentDays -1`）。
 *
 * 关于「月扫提醒」（计划 `77` 原文要求的第一镜头）：
 * `POST /attendance/makeup/scan` 目前对管理员返回 **500 服务器内部错误**（`77` 实测，
 * 见报告 §偏差 1），所以这一场从「员工发起」开始演；扫描链路等后端修好再补一镜。
 *
 * 日期怎么选：`91` 起弹窗主体是「可补卡清单」，手选日历默认收起且只放开清单里的日期，
 * 所以日期改由 `pickCandidateDate()` 从 `GET /attendance/makeup/candidates` 里挑
 * （仍按「该月已占用额度 < 3」筛，`82` 的教训：补满 3 次后日期再空也会被拒）。
 */
import { test } from '@playwright/test'
import {
  prepare, step, dwell, finish, holdOnFailure, shot, saveVideo, loginUi, logoutUi, openMenu, demoCfg,
  assertCaptionInsideViewport, blockOffline, apiToken, apiGet,
  pickCandidateDate, elMessageText, waitRowVisible, waitRowGone,
} from '../../utils/demo.js'

const TOTAL = 12
const STAFF = 'EMP9006' // 王子涵（人事组，有打卡记录）
const MANAGER = 'EMP0005' // 孙丽华（部门负责人）

test.use({ viewport: demoCfg.viewport })

test('04 补卡：提交 → 主管批准 → 考勤记录多一条 → 缺勤减少', async ({ page, request }) => {
  test.setTimeout(240_000)
  await prepare(page)
  await blockOffline(page)

  // ---------- 演示准备：从可补卡清单里挑一条（`91`）----------
  const token = await apiToken(request, STAFF)
  const pick = await pickCandidateDate(request, token)
  const target = pick.date
  const month = pick.month
  const before = pick.before
  console.log(`  [准备] 选用 ${target} ${pick.label}（${month}）：${pick.log.join('；')}`)
  console.log(`  [准备] 该月基线 checkedDays=${before.checkedDays} absentDays=${before.absentDays} workDays=${before.workDays}`)

  const menu = page.locator('.el-menu').first()
  const tableRow = (text) => page.locator('.el-table__row').filter({ hasText: text }).first()

  try {
    // ---------- 员工发起 ----------
    await step(page, 1, TOTAL, `员工 ${STAFF}（王子涵）登录`)
    await loginUi(page, STAFF)
    await menu.waitFor()
    await page.waitForTimeout(600)
    await assertCaptionInsideViewport(page, '第 1 步（登录后）')

    await step(page, 2, TOTAL, '左侧「考勤管理」→「补卡申请」：这里能看到自己提交过的每一张补卡')
    await openMenu(page, '考勤管理', '补卡申请')
    await page.locator('.el-table').first().waitFor()
    await page.waitForTimeout(900)
    const beforeRows = await page.locator('.el-table__row').count()
    console.log(`  [观察] 现有补卡 ${beforeRows} 行`)

    await step(page, 3, TOTAL, '点右上角「申请补卡」', page.getByRole('button', { name: '申请补卡' }))
    await page.getByRole('button', { name: '申请补卡' }).click()
    const dialog = page.locator('.el-dialog')
    await dialog.waitFor()
    await page.waitForTimeout(400)

    await step(page, 4, TOTAL, `在清单里点 ${target} ${pick.label}：缺哪天已经列好了，点一条就定下日期 + 卡类型`, dialog)
    const candRow = dialog.locator('.cand-row')
      .filter({ hasText: target.slice(5) })
      .filter({ hasText: pick.label })
      .first()
    await candRow.waitFor()
    await candRow.click()
    const rowCls = (await candRow.getAttribute('class')) || ''
    console.log(`  [断言] 选中行高亮 ${/is-active/.test(rowCls) ? 'PASS' : 'FAIL'}`)
    if (!/is-active/.test(rowCls)) throw new Error('点了一条缺卡但没高亮，选不中就没法提交')
    await dialog.locator('textarea').first().fill('演示：早上忘打卡，当天在工位')
    await dwell(page)

    await step(page, 5, TOTAL, '提交 —— 列表最上面多一行「待审批」，审批人是直属上级', dialog.getByRole('button', { name: '提交' }))
    await dialog.getByRole('button', { name: '提交' }).click()
    // 先等提示条，再等列表出现这一行（`82`：慢机器上直接读表格会读到旧列表）
    const submitMsg = await elMessageText(page)
    console.log(`  [观察] 提交提示：${submitMsg || '（无）'}`)
    if (!/已提交/.test(submitMsg)) throw new Error(`提交补卡失败：${submitMsg || '没有任何提示条'}`)
    const submittedEl = await waitRowVisible(page, target, '我的补卡')
    const submittedRow = (await submittedEl.textContent())?.replace(/\s+/g, ' ').trim() || ''
    console.log(`  [观察] 新提交行：${submittedRow}`)
    console.log(`  [断言] 新行是「待审批」 ${/待审批/.test(submittedRow) ? 'PASS' : 'FAIL'}`)
    await shot(page, 'B77-makeup-submitted-desktop.png')

    // ---------- 主管批准 ----------
    await step(page, 6, TOTAL, `换成主管 ${MANAGER}（孙丽华）登录`)
    await logoutUi(page)
    await loginUi(page, MANAGER)
    await menu.waitFor()
    await page.waitForTimeout(600)

    await step(page, 7, TOTAL, '「考勤管理」→「补卡审批」：待办里有王子涵这张')
    await openMenu(page, '考勤管理', '补卡审批')
    await page.locator('.el-table').first().waitFor()
    await page.waitForTimeout(900)
    const pendingRow = tableRow(target)
    const pendingText = (await pendingRow.textContent({ timeout: 10_000 }).catch(() => ''))?.replace(/\s+/g, ' ').trim() || ''
    console.log(`  [观察] 待办行：${pendingText}`)
    console.log(`  [断言] 姓名/部门/日期都在 ${/王子涵/.test(pendingText) && /人事组/.test(pendingText) ? 'PASS' : 'FAIL'}`)

    await step(page, 8, TOTAL, '点「同意」，填一句审批意见', pendingRow.getByRole('button', { name: '同意' }))
    await pendingRow.getByRole('button', { name: '同意' }).click()
    const box = page.locator('.el-message-box')
    await box.waitFor()
    await page.waitForTimeout(300)
    const boxTip = (await box.locator('.el-message-box__message').first().textContent())?.trim() || ''
    console.log(`  [观察] 审批弹窗：${boxTip}`)
    await box.locator('textarea, input').first().fill('同意补卡')
    await box.locator('.el-message-box__btns .el-button--primary').click()
    await elMessageText(page)
    await waitRowGone(page.locator('.el-table__row').filter({ hasText: target }), '补卡审批待办')
    console.log('  [断言] 批完从待办消失 PASS')
    await shot(page, 'B77-makeup-approved-by-manager.png')

    // ---------- 员工视角：状态 + 考勤记录 ----------
    await step(page, 9, TOTAL, `换回 ${STAFF}：「我的补卡」里这张已经是「已通过」`, page.locator('.header-user'))
    await logoutUi(page)
    await loginUi(page, STAFF)
    await menu.waitFor()
    await openMenu(page, '考勤管理', '补卡申请')
    await page.locator('.el-table').first().waitFor()
    await page.waitForTimeout(900)
    const approvedEl = await waitRowVisible(page, target, '我的补卡')
    const approvedRow = (await approvedEl.textContent())?.replace(/\s+/g, ' ').trim() || ''
    console.log(`  [观察] 员工侧：${approvedRow}`)
    console.log(`  [断言] 已通过 + 审批人孙丽华 ${/已通过/.test(approvedRow) && /孙丽华/.test(approvedRow) ? 'PASS' : 'FAIL'}`)

    await step(page, 10, TOTAL, '「考勤管理」→「考勤记录」，把月份切到补卡那个月', page.locator('.el-table').first())
    await openMenu(page, '考勤管理', '考勤记录')
    await page.locator('.el-table').first().waitFor()
    await page.waitForTimeout(600)
    const monthInput = page.locator('.el-date-editor input').first()
    await monthInput.fill(month)
    await page.keyboard.press('Enter')
    await page.waitForTimeout(1500)

    await step(page, 11, TOTAL, '那一天的记录出现了：补卡生效后就是一条正常的签到记录', page.locator('.el-table').first())
    const hitEl = await waitRowVisible(page, target, '考勤记录')
    const hit = (await hitEl.textContent())?.replace(/\s+/g, ' ').trim() || ''
    console.log(`  [观察] 考勤记录命中：${hit}`)
    console.log('  [断言] 补卡日期已生成记录 PASS')
    await shot(page, 'B77-makeup-record-appeared.png')

    // 月度统计走接口断言（页面上没有「缺勤天数」这一栏，`77` §偏差 2）
    const after = await apiGet(request, token, `/attendance/monthly?month=${month}`)
    const deltaOk = after.checkedDays === before.checkedDays + 1 && after.absentDays === before.absentDays - 1
    console.log(`  [断言] 月度统计 checkedDays ${before.checkedDays}→${after.checkedDays}、absentDays ${before.absentDays}→${after.absentDays} ${deltaOk ? 'PASS' : 'FAIL'}`)

    await step(page, 12, TOTAL, '补卡闭环讲完：员工少一次缺勤、主管少一次催办', page.locator('.el-table').first())
    await dwell(page, 900)

    await finish(page, '忘了打卡能补，批完当月缺勤就少一天')
  } catch (e) {
    await holdOnFailure(page, e)
  } finally {
    if (demoCfg.videoOn) await saveVideo(page, '04-makeup').catch((e) => console.log(`  [WARN] 录屏保存失败: ${e.message}`))
  }
})
