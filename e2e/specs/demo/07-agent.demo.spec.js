/**
 * 演示场景 07（`75` 起为 `06`，`77` 因新增 `06-kb-qa` 改号）：Agent 方案卡片 —— 一个有表格 + 抽屉的复杂页面。
 *
 * 演什么：审批页「AI 帮我处理待办」→ 方案卡片（原文展开、转人工标记）→
 * 不输「确认」被拦住 → 改判一步（第 2 版）→ 关闭 →
 * 我的请假「让 AI 提交请假」→ 授权并执行 → 撤回。
 *
 * 数据口径（`D-26`，不写 SQL）：
 * - **入口 A 默认不执行**，只走到强确认拦截与改判就关掉：待办里那两张是
 *   演示库的基线单，执行一次就没了。要看真执行加 `-ExecuteApproval`。
 * - **入口 B 会执行再撤回**，净效果为零（多一行「已撤回」记录，与 B73 同口径）。
 */
import { test } from '@playwright/test'
import {
  prepare, step, dwell, finish, holdOnFailure, shot, saveVideo, loginUi, ensureApprovableLeave, timed, demoCfg,
  assertCaptionInsideViewport, blockOffline,
} from '../../utils/demo.js'

const TOTAL = 14
const ACCOUNT = 'EMP0005' // 审批人：待办里有演示基线单；本人也能提请假

test.use({ viewport: demoCfg.viewport })

test('07 Agent：方案卡片、改判、强确认、执行与撤回', async ({ page, request }) => {
  test.setTimeout(180_000)
  await prepare(page)
  await blockOffline(page)

  // 强确认必须是「真没发请求」，不能只看按钮灰不灰
  let authorizeCalls = 0
  page.on('request', (r) => {
    if (/\/ai\/act\/plan\/[^/]+\/authorize/.test(r.url())) authorizeCalls++
  })
  // 改判那一步会等后端重出方案（`76` 实测 40s+），单独量一下，避免把接口等待算成「页面卡」
  const sent = new Map()
  page.on('request', (r) => sent.set(r, Date.now()))
  page.on('requestfinished', (r) => {
    const t = sent.get(r)
    if (!t) return
    const ms = Date.now() - t
    if (ms > 2000) console.log(`  [耗时] 慢接口 ${r.method()} ${new URL(r.url()).pathname} ${ms}ms`)
  })

  const menu = page.locator('.el-menu').first()
  const openMenu = async (name) => {
    const item = menu.getByText(name, { exact: true }).first()
    if (!(await item.isVisible().catch(() => false))) {
      await menu.getByText('请假管理', { exact: true }).first().click()
      await page.waitForTimeout(400)
    }
    await item.click()
  }

  try {
    // ---------- 入口 A：请假审批 ----------
    await step(page, 1, TOTAL, `用 ${ACCOUNT}（审批人）登录`)
    await loginUi(page, ACCOUNT)
    await menu.waitFor()
    await page.waitForTimeout(600)
    await assertCaptionInsideViewport(page, '第 1 步（登录后）')

    // 演示准备：待办里那张 1 天事假是「能批」的步，没有它强确认与执行都演不出来
    await ensureApprovableLeave(request)

    await step(page, 2, TOTAL, '左侧「请假管理」→「请假审批」')
    await openMenu('请假审批')
    await page.locator('.el-table').first().waitFor()
    await page.waitForTimeout(800)

    await step(page, 3, TOTAL, '点右上角「AI 帮我处理待办」', page.getByRole('button', { name: 'AI 帮我处理待办' }))
    await page.getByRole('button', { name: 'AI 帮我处理待办' }).click()
    await page.locator('.act-plan-drawer').waitFor()
    await page.locator('.act-plan .act-step').first().waitFor({ timeout: 90_000 })
    // 抽屉滑入 700ms 后再量/截，否则拍到动画中间
    await page.waitForTimeout(700)

    await step(page, 4, TOTAL, '方案头部：目标、状态、第几版、倒计时（未授权 30 分钟）', page.locator('.act-head'))
    const head = await page.evaluate(() => {
      const q = (s) => document.querySelector(s)?.textContent?.trim() || ''
      return {
        goal: q('.act-goal'),
        rev: q('.act-rev'),
        countdown: q('.act-countdown'),
        steps: document.querySelectorAll('.act-step').length,
        human: document.querySelectorAll('.act-step-tag').length,
      }
    })
    console.log(`  [观察] 目标=${head.goal} ${head.rev} 倒计时=${head.countdown} 步数=${head.steps} 标签=${head.human}`)
    await shot(page, 'B79-agent-plan-1440.png')

    await step(page, 5, TOTAL, '点「展开原文」：看到请假理由全文，不是 AI 摘要', page.locator('.act-source button').first())
    const firstStep = page.locator('.act-step').first()
    const body = firstStep.locator('.act-source-body').first()
    if (!(await body.isVisible().catch(() => false))) {
      // 转人工/驳回的步默认就是展开的（B73），已经展开就别点，否则点一下会把它收起来
      await firstStep.locator('.act-source button').first().click()
      await page.waitForTimeout(300)
    }
    const reason = await firstStep.locator('.act-reason').first().textContent({ timeout: 2000 }).catch(() => '')
    console.log(`  [观察] 原文区可见=${await body.isVisible().catch(() => false)} 理由="${(reason || '').trim()}"`)
    await dwell(page)

    await step(page, 6, TOTAL, '红标「转人工，未处理」= 需要人决定，不是驳回也不是跳过', page.locator('.act-step-tag').first())
    const tags = await page.locator('.act-step-tag').allTextContents()
    console.log(`  [观察] 状态标签：${tags.join(' / ')}`)

    await step(page, 7, TOTAL, '强确认：不输「确认」直接点执行 —— 必须被拦住', page.locator('.act-actions .el-button--primary').first())
    const mainBtn = page.locator('.act-actions .el-button--primary').first()
    const mainLabel = ((await mainBtn.textContent()) || '').trim()
    if (mainLabel.includes('确认并执行')) {
      const before = authorizeCalls
      await mainBtn.click()
      await page.locator('.el-message').first().waitFor({ timeout: 5000 })
      const warn = (await page.locator('.el-message').first().textContent())?.trim()
      await dwell(page, 900)
      console.log(`  [断言] 强确认拦截 ${warn?.includes('确认') && authorizeCalls === before ? 'PASS' : 'FAIL'} 提示="${warn}" authorize 请求=${authorizeCalls - before}`)
    } else {
      console.log(`  [说明] 这次方案的按钮是「${mainLabel}」（没有「通过」步，无需强确认），跳过点击以免真执行`)
    }

    await step(page, 8, TOTAL, '改判一步：勾「驳回」+ 填原因 → 保存这一步', page.locator('.act-step .act-edit').first())
    // 优先挑「AI 判通过」那步：改判才有意义（转人工的步本来就没定）
    // 注意：不要在**可能为空**的定位器上直接 textContent() —— 空匹配会一直等到 30s 超时，
    // `76` 里那 40s「卡」就是它，不是应用慢。这里一次 evaluate 拿全，零等待。
    const steps = page.locator('.act-step')
    let editIdx = -1
    await timed('量可改判的步', async () => {
      const infos = await page.$$eval('.act-step', (nodes) =>
        nodes.map((n) => ({
          hasEdit: !!n.querySelector('.act-edit'),
          active: (n.querySelector('.el-radio-button.is-active')?.textContent || '').trim(),
        })),
      )
      infos.forEach((x, i) => {
        if (!x.hasEdit) return
        if (editIdx < 0) editIdx = i
        if (x.active === '通过') editIdx = i
      })
      console.log(`  [观察] 可改判步：${infos.map((x, i) => `${i + 1}${x.hasEdit ? `(${x.active || '未选'})` : ''}`).join(' / ')}`)
    })
    if (editIdx < 0) throw new Error('方案里没有可改判的步')
    const editStep = steps.nth(editIdx)
    await timed('勾「驳回」', () => editStep.locator('.el-radio-button').filter({ hasText: '驳回' }).first().click())
    await timed('填改判原因', () => editStep.locator('.act-edit textarea').first().fill('演示：材料不足，改为驳回'))
    await dwell(page)
    await timed('点「保存这一步」', () => editStep.getByRole('button', { name: '保存这一步' }).click())
    await timed('等保存提示', () => page.locator('.el-message').first().waitFor({ timeout: 10_000 }))
    await page.waitForTimeout(900)
    const revText = (await page.locator('.act-rev').first().textContent())?.trim()
    console.log(`  [观察] 保存后版本=${revText}（应为「第 2 版」）`)
    await shot(page, 'B79-agent-edited-1440.png')

    await step(page, 9, TOTAL, demoCfg.execApproval
      ? '真执行：输「确认」→ 确认并执行（会处理演示待办）'
      : '演示不动待办，点「关闭」——执行链路在入口 B 演一遍', page.locator('.act-actions button', { hasText: '关闭' }).first())
    if (demoCfg.execApproval) {
      // 改判之后方案里可能已经没有「通过」步，强确认输入框就不渲染了——有才填
      const confirmInput = page.locator('.act-confirm-input input').first()
      if (await confirmInput.isVisible().catch(() => false)) await confirmInput.fill('确认')
      await page.locator('.act-actions .el-button--primary').first().click()
      await page.locator('.act-result').waitFor({ timeout: 90_000 })
      await page.waitForTimeout(900)
      console.log(`  [观察] 执行结果：${(await page.locator('.act-result-title').first().textContent())?.trim()}`)
      await shot(page, 'B79-agent-executed-1440.png')
    }
    await page.locator('.act-actions button', { hasText: '关闭' }).first().click()
    await page.waitForTimeout(600)

    // ---------- 入口 B：我的请假 ----------
    await step(page, 10, TOTAL, '左侧「请假管理」→「我的请假」')
    await openMenu('我的请假')
    await page.locator('.el-table').first().waitFor()
    await page.waitForTimeout(600)

    await step(page, 11, TOTAL, '点「让 AI 提交请假」，填一张事假（AI 只出方案，不直接建单）', page.getByRole('button', { name: '让 AI 提交请假' }))
    await page.getByRole('button', { name: '让 AI 提交请假' }).click()
    const dialog = page.locator('.el-dialog')
    await dialog.waitFor()
    await page.waitForTimeout(400)
    await dialog.locator('.el-form-item').filter({ hasText: '类型' }).locator('.el-select').first().click()
    await page.locator('.el-select-dropdown__item').filter({ hasText: '事假' }).first().click()
    await dialog.locator('.el-form-item').filter({ hasText: '开始日期' }).locator('input').first().fill('2027-06-10')
    await page.keyboard.press('Enter')
    await dialog.locator('.el-form-item').filter({ hasText: '结束日期' }).locator('input').first().fill('2027-06-11')
    await page.keyboard.press('Enter')
    await dialog.locator('.el-form-item').filter({ hasText: '理由' }).locator('textarea').first().fill('演示：家里有点事，需要请两天')
    await dwell(page)
    await dialog.getByRole('button', { name: '生成方案' }).click()
    await page.locator('.act-plan .act-step').first().waitFor({ timeout: 90_000 })
    await page.waitForTimeout(700)
    console.log(`  [观察] 入口 B 方案：${(await page.locator('.act-step-summary').first().textContent())?.trim()}`)
    await shot(page, 'B79-agent-entryB-plan-1440.png')

    await step(page, 12, TOTAL, '读方案 → 授权并执行（要输「确认」就输）', page.locator('.act-actions .el-button--primary').first())
    const bBtn = page.locator('.act-actions .el-button--primary').first()
    const bLabel = ((await bBtn.textContent()) || '').trim()
    if (bLabel.includes('确认')) await page.locator('.act-confirm-input input').first().fill('确认')
    await bBtn.click()
    await page.locator('.act-result').waitFor({ timeout: 90_000 })
    await page.waitForTimeout(900)
    const bResult = (await page.locator('.act-result-title').first().textContent())?.trim()
    console.log(`  [观察] 入口 B 执行结果：${bResult}`)
    await shot(page, 'B79-agent-entryB-executed-1440.png')

    await step(page, 13, TOTAL, '不想要了就点「撤回」——已执行的请假可以撤回', page.locator('.act-step-foot button', { hasText: '撤回' }).first())
    await page.locator('.act-step-foot button', { hasText: '撤回' }).first().click()
    const box = page.locator('.el-message-box')
    await box.waitFor()
    await page.waitForTimeout(400)
    await box.locator('.el-message-box__btns .el-button--primary').click()
    await page.locator('.act-message, .el-message').first().waitFor({ timeout: 15_000 }).catch(() => {})
    await page.waitForTimeout(1000)
    const stepTags = await page.locator('.act-step-tag').allTextContents()
    console.log(`  [观察] 撤回后步骤状态：${stepTags.join(' / ')}`)
    await shot(page, 'B79-agent-withdrawn-1440.png')

    await step(page, 14, TOTAL, '关掉方案，回列表看这张单已经是「已撤回」', page.locator('.act-actions button', { hasText: '关闭' }).first())
    await page.locator('.act-actions button', { hasText: '关闭' }).first().click()
    await page.waitForTimeout(1000)
    const row = page.locator('.el-table__row').filter({ hasText: '演示：家里有点事' }).first()
    const rowText = (await row.textContent({ timeout: 10_000 }).catch(() => ''))?.replace(/\s+/g, ' ').trim()
    console.log(`  [断言] 列表可见撤回单 ${rowText.includes('已撤回') ? 'PASS' : 'FAIL'} 行="${rowText.slice(0, 80)}"`)
    await shot(page, 'B79-agent-list-withdrawn-1440.png')

    await finish(page, '方案看得懂、改判留痕、没确认不让执行、执行能撤回')
  } catch (e) {
    await holdOnFailure(page, e)
  } finally {
    if (demoCfg.videoOn) await saveVideo(page, '07-agent').catch((e) => console.log(`  [WARN] 录屏保存失败: ${e.message}`))
  }
})
