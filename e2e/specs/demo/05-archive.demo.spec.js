/**
 * 演示场景 05（`77`）：归档闭环（生成即归档 → 台账检索 → 详情/下载 → 到期扫描 → 撤销）。
 *
 * 演什么：档案台账的三张统计卡 → 真生成一份文档（`POST /document/generate`，工作台用的就是它）
 * → 台账立刻多一行、档案号自动取号 → 按关键字/类别/年份检索 → 详情抽屉（生成人/保管期/签名）
 * → 下载 PDF → 到期扫描（90 天窗口）→ 撤销这次生成的档案，台账回到原样。
 *
 * 两个口径说明（报告 §偏差 3、4）：
 * 1. **生成动作走接口准备**，不点工作台：工作台要按模板填十几项占位符，现场演容易卡；
 *    调的是同一个 `POST /document/generate`，成功即归档（`63` 的 `AFTER_COMMIT` 消费者），
 *    所以台账多一行是真的，只是「填表—生成」那几步没在画面上走。
 * 2. **到期扫描当前必然返回 0 份**：现有档案的到期日都在 2036 年（保管期 10 年），
 *    90 天窗口扫不到。镜头保留，用来演示「扫描是幂等的、窗口可调」，真正 1 份到期要造数据（需数据层）。
 */
import { test } from '@playwright/test'
import {
  prepare, step, dwell, finish, holdOnFailure, shot, saveVideo, loginUi, openMenu, timed, demoCfg,
  assertCaptionInsideViewport, blockOffline, apiToken, apiGet, apiSend,
} from '../../utils/demo.js'

const TOTAL = 12
const ADMIN = 'EMP0001'

test.use({ viewport: demoCfg.viewport })

test('05 归档：生成即归档 → 台账检索 → 下载 → 到期扫描 → 撤销', async ({ page, request }) => {
  test.setTimeout(240_000)
  await prepare(page)
  await blockOffline(page)

  // 基线：现有档案号（用来算「多了哪一行」）
  const token = await apiToken(request, ADMIN)
  const before = await apiGet(request, token, '/document/archive?current=1&size=100')
  const beforeNos = new Set((before.records || []).map((r) => r.archiveNo))
  console.log(`  [准备] 台账基线 ${before.total} 份：${[...beforeNos].join(', ')}`)

  const menu = page.locator('.el-menu').first()
  const statValues = async () =>
    (await page.locator('.archive-ledger .stat-value').allTextContents()).map((t) => t.replace(/\s+/g, ' ').trim())
  const rowsText = async () =>
    (await page.locator('.archive-table .el-table__row').allTextContents()).map((t) => t.replace(/\s+/g, ' ').trim())
  const search = async () => {
    await page.getByRole('button', { name: '搜索' }).click()
    await page.waitForTimeout(1200)
  }

  try {
    await step(page, 1, TOTAL, `管理员 ${ADMIN}（赵乾程）登录`)
    await loginUi(page, ADMIN)
    await menu.waitFor()
    await page.waitForTimeout(600)
    await assertCaptionInsideViewport(page, '第 1 步（登录后）')

    await step(page, 2, TOTAL, '左侧「文档处理」→「档案台账」：总数 / 本年度新增 / 近 30 天到期')
    await openMenu(page, '文档处理', '档案台账')
    await page.locator('.archive-ledger').waitFor()
    await page.waitForTimeout(1200)
    console.log(`  [观察] 统计卡：${(await statValues()).join(' | ')}`)
    console.log(`  [断言] 台账行数 = 接口总数 ${(await rowsText()).length} / ${before.total}`)

    await step(page, 3, TOTAL, '演示准备：跑一次真实生成（工作台同一个接口），成功即自动归档', page.locator('.archive-table'))
    const gen = await timed('POST /document/generate', () =>
      apiSend(request, token, 'POST', '/document/generate', {
        templateId: 18,
        values: { 开题报告标题: '演示：生成即归档', 学生姓名: '王子涵' },
        schemeId: null,
        sign: true,
        format: 'pdf',
      }),
    )
    const genSteps = (gen.steps || []).map((s) => `${s.name}${s.skipped ? '(跳过)' : s.ok ? '✓' : '✗'}`).join(' ')
    console.log(`  [观察] 生成结果：${gen.fileName}，五步 ${genSteps}，验签 ${gen.verify?.valid}`)
    console.log(`  [断言] 五步全部成功或跳过 ${(gen.steps || []).every((s) => s.ok) ? 'PASS' : 'FAIL'}`)
    await dwell(page, 900)

    await step(page, 4, TOTAL, '点「搜索」刷新：台账多了一行，档案号是系统自动取的', page.getByRole('button', { name: '搜索' }))
    await search()
    const afterRows = await rowsText()
    const newRow = afterRows.find((t) => {
      const no = /[A-Z]{2}-\d{4}-\d{6}/.exec(t)?.[0]
      return no && !beforeNos.has(no)
    }) || ''
    const newNo = /[A-Z]{2}-\d{4}-\d{6}/.exec(newRow)?.[0] || ''
    console.log(`  [观察] 新行：${newRow}`)
    console.log(`  [断言] 台账多一行、新档案号 ${newNo} ${newNo ? 'PASS' : 'FAIL'}`)
    await shot(page, 'B77-archive-new-row-desktop.png')

    await step(page, 5, TOTAL, '按关键字「开题」检索：档案号与题名都能命中', page.locator('.archive-table'))
    const keyword = page.locator('.archive-table .el-form-item').filter({ hasText: '关键字' }).locator('input').first()
    await keyword.fill('开题')
    await search()
    const kwHits = await rowsText()
    console.log(`  [观察] 关键字「开题」命中 ${kwHits.length} 行`)
    console.log(`  [断言] 每行都含「开题」${kwHits.length > 0 && kwHits.every((t) => t.includes('开题')) ? 'PASS' : 'FAIL'}`)

    await step(page, 6, TOTAL, '类别切「公文」：没有就是没有，给空态而不是空白', page.locator('.archive-table'))
    await page.locator('.archive-table .el-form-item').filter({ hasText: '类别' }).locator('.el-select').first().click()
    await page.locator('.el-select__popper:visible .el-select-dropdown__item').filter({ hasText: '公文' }).first().click()
    await search()
    const gwRows = await rowsText()
    const emptyTip = await page.locator('.archive-table .empty-tip').isVisible().catch(() => false)
    console.log(`  [断言] 公文 0 行 + 空态提示 ${gwRows.length === 0 && emptyTip ? 'PASS' : 'FAIL'}（${gwRows.length} 行，空态=${emptyTip}）`)
    await page.getByRole('button', { name: '重置' }).click()
    await page.waitForTimeout(1200)

    await step(page, 7, TOTAL, '点这一行的「详情」：生成人、保管期、到期日、签名一次看全', page.locator('.archive-table .el-table__row').first())
    const targetRow = page.locator('.archive-table .el-table__row').filter({ hasText: newNo }).first()
    await targetRow.getByRole('button', { name: '详情' }).click()
    const drawer = page.locator('.archive-drawer')
    await drawer.waitFor()
    await page.waitForTimeout(800)
    const desc = (await drawer.locator('.el-descriptions').textContent())?.replace(/\s+/g, ' ').trim() || ''
    console.log(`  [观察] 详情：${desc.slice(0, 240)}`)
    const descOk = /档案号/.test(desc) && /生成人/.test(desc) && /赵乾程/.test(desc) && /保管期/.test(desc) && /到期日/.test(desc)
    console.log(`  [断言] 详情字段齐全（生成人=赵乾程）${descOk ? 'PASS' : 'FAIL'}`)
    await shot(page, 'B77-archive-detail.png')

    await step(page, 8, TOTAL, '点「下载」：PDF 直接落盘（带 token 取流，不是裸链接）', drawer.locator('.el-descriptions'))
    await page.locator('.el-drawer__close-btn').first().click()
    await page.waitForTimeout(600)
    const dl = page.waitForEvent('download', { timeout: 30_000 }).catch(() => null)
    await targetRow.getByRole('button', { name: '下载' }).click()
    const download = await dl
    console.log(`  [断言] 下载到文件 ${download ? 'PASS' : 'FAIL'} name=${download ? download.suggestedFilename() : '-'}`)

    await step(page, 9, TOTAL, '点「到期扫描」：90 天窗口内到期的档案发提醒（幂等，扫过的不会再发）', page.getByRole('button', { name: '到期扫描' }))
    await page.getByRole('button', { name: '到期扫描' }).click()
    // 页面用的是 ElMessageBox.alert（不是 el-alert），文案里带 scanned/notified/skipped/窗口
    const scanBox = page.locator('.el-message-box')
    await scanBox.waitFor({ timeout: 30_000 })
    await page.waitForTimeout(700)
    const scanMsg = (await scanBox.textContent())?.replace(/\s+/g, ' ').trim() || ''
    console.log(`  [观察] 扫描结果：${scanMsg}`)
    console.log(`  [断言] 返回扫描份数与窗口 ${/扫描/.test(scanMsg) && /窗口/.test(scanMsg) ? 'PASS' : 'FAIL'}`)
    await shot(page, 'B77-archive-scan.png')
    await scanBox.locator('.el-message-box__btns .el-button--primary').click()
    await page.waitForTimeout(600)

    await step(page, 10, TOTAL, '撤销这次生成的档案（备注必填）：台账回到原来的份数', page.locator('.archive-table .el-table__row').first())
    await page.getByRole('button', { name: '重置' }).click()
    await page.waitForTimeout(1200)
    const voidRow = page.locator('.archive-table .el-table__row').filter({ hasText: newNo }).first()
    await voidRow.getByRole('button', { name: '撤销' }).click()
    const box = page.locator('.el-message-box')
    await box.waitFor()
    await page.waitForTimeout(300)
    await box.locator('textarea, input').first().fill('演示结束，撤销本次生成的档案')
    await box.locator('.el-message-box__btns .el-button--primary').click()
    await page.locator('.el-message').first().waitFor({ timeout: 15_000 })
    await page.waitForTimeout(1200)
    await page.getByRole('button', { name: '搜索' }).click()
    await page.waitForTimeout(1200)
    const restored = await rowsText()
    const gone = !restored.some((t) => t.includes(newNo))
    console.log(`  [断言] 撤销后默认列表不再有 ${newNo} ${gone ? 'PASS' : 'FAIL'}（${restored.length} 行，基线 ${before.total}）`)
    await shot(page, 'B77-archive-voided.png')

    await step(page, 11, TOTAL, '统计卡也跟着变回来：撤销的档案不算在「档案总数」里', page.locator('.archive-ledger .stat-row'))
    console.log(`  [观察] 撤销后统计卡：${(await statValues()).join(' | ')}`)

    await step(page, 12, TOTAL, '归档闭环讲完：生成即入账、按档案号/题名/类别/年份都查得到', page.locator('.archive-ledger'))
    await dwell(page, 900)

    await finish(page, '生成即归档、四路检索、到期有扫描、撤销留痕')
  } catch (e) {
    await holdOnFailure(page, e)
  } finally {
    if (demoCfg.videoOn) await saveVideo(page, '05-archive').catch((e) => console.log(`  [WARN] 录屏保存失败: ${e.message}`))
  }
})
