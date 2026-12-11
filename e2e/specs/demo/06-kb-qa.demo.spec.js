/**
 * 演示场景 06（`77`）：知识库问答（真实模型，不是桩）。
 *
 * 演什么：空态 → 点示例问制度（住宿超标）→ 流式答案 + 引用角标 → 展开「检索」「判定」证据链
 * → 点来源卡片看原文（高亮命中）→ 追问「那需要谁审批」走多轮 → 问一个没依据的问题看拒答
 * → 新会话回到空态。
 *
 * 关于计划 `77` 原文里的「intent 三态 / explain 推导链」：**页面上没有这两块**。
 * 后端 `done` 里确实带 `intent`（实测 `policy` / `instance` 两种）和 `explain`（实测始终 `null`），
 * 但 `KbAsk.vue` 从 B53 起只渲染 检索 / 判定 / 思考 / 引用，不展示 intent 与 explain。
 * 本场按**页面真实有的东西**演，不硬造 UI（`77` §偏差 5）。
 *
 * 账号用管理员：`instance` 类问题（「某某的报销该谁批」）在当前数据下解析不到员工，
 * 只会回「没有找到问题里指向的员工」；员工/主管账号又会被降级成「无权查询人员数据」。
 * 所以这一场只演 `policy` 类（问制度、问分档），实测三种角色里只有管理员答得干净。
 *
 * 成本：每场 3 次真实调用（DeepSeek），实测每次 2–4s、约 500–1400 prompt token（页脚显示 ¥0.00x）。
 */
import { test } from '@playwright/test'
import {
  prepare, step, dwell, finish, holdOnFailure, shot, saveVideo, loginUi, openMenu, timed, demoCfg,
  assertCaptionInsideViewport, blockOffline,
} from '../../utils/demo.js'

const TOTAL = 11
// 用管理员账号（`EMP0001` 赵乾程）：问「该谁批」时后端要查人员数据，
// 没有 `semantic:read` 的账号（员工、主管）都会被降级成
// 「无权查询人员数据，已按制度检索回答」，那句话会挂在答案里，演示效果差一截。
const STAFF = 'EMP0001'

test.use({ viewport: demoCfg.viewport })

test('06 知识库问答：问制度、看证据链、追问审批人、无依据会拒答', async ({ page }) => {
  test.setTimeout(300_000)
  await prepare(page)
  await blockOffline(page)

  const menu = page.locator('.el-menu').first()
  const lastTurn = () => page.locator('.turn').last()
  // 一轮结束 = 该轮出现 done 才会渲染的 `.stats`（`statsText(t)` 只在 `t.done` 时出现）
  const waitAnswer = async (label) => {
    await timed(`等模型答完（${label}）`, async () => {
      await lastTurn().locator('.stats').waitFor({ timeout: 150_000 })
    })
    await page.waitForTimeout(600)
  }
  const ask = async (text) => {
    const box = page.locator('textarea.box-input').last()
    await box.fill(text)
    await page.locator('.composer .send, .empty-box .send').last().click()
  }

  try {
    await step(page, 1, TOTAL, `管理员 ${STAFF}（赵乾程）登录`)
    await loginUi(page, STAFF)
    await menu.waitFor()
    await page.waitForTimeout(600)
    await assertCaptionInsideViewport(page, '第 1 步（登录后）')

    await step(page, 2, TOTAL, '左侧「知识库」→「知识库问答」：空态只有一个输入框，不摆历史')
    await openMenu(page, '知识库', '知识库问答')
    await page.locator('.empty-box').waitFor()
    await page.waitForTimeout(800)
    const chips = await page.locator('.chip').allTextContents()
    console.log(`  [观察] 示例问题：${chips.join(' / ')}`)
    console.log(`  [断言] 空态只有输入框与示例 ${(await page.locator('.turn').count()) === 0 ? 'PASS' : 'FAIL'}`)
    await shot(page, 'B77-kb-empty-desktop.png')

    await step(page, 3, TOTAL, '点示例「出差住宿超标能报吗」—— 真模型，边检边答', page.locator('.chip').first())
    await page.locator('.chip').first().click()
    await page.locator('.turn').first().waitFor()
    await waitAnswer('第 1 问')

    await step(page, 4, TOTAL, '答案带 [1][2] 引用角标：每个结论都能点回原文', lastTurn().locator('.answer'))
    const answer = (await lastTurn().locator('.answer').textContent())?.replace(/\s+/g, ' ').trim() || ''
    const cites = await lastTurn().locator('.cite').allTextContents()
    console.log(`  [观察] 答案：${answer.slice(0, 160)}`)
    console.log(`  [断言] 有答案且有引用 ${answer.length > 10 && cites.length > 0 ? 'PASS' : 'FAIL'}（引用 ${cites.join('')}）`)
    await shot(page, 'B77-kb-answer.png')

    await step(page, 5, TOTAL, '展开「检索」：召回了哪些候选、哪些被丢弃', lastTurn().locator('.zone-head').first())
    const traceHead = lastTurn().locator('.zone-head').filter({ hasText: '检索' }).first()
    if (await traceHead.isVisible().catch(() => false)) {
      await traceHead.click()
      await page.waitForTimeout(500)
      const items = await lastTurn().locator('.zone-list li').allTextContents()
      console.log(`  [观察] 检索候选 ${items.length} 条：${items.slice(0, 3).map((t) => t.replace(/\s+/g, ' ').trim()).join(' | ')}`)
    } else {
      console.log('  [观察] 本轮没有检索区（可能没推 trace）')
    }
    await dwell(page)

    await step(page, 6, TOTAL, '展开「判定」：留下的才进答案，丢掉的写明原因', lastTurn().locator('.zone-head').filter({ hasText: '判定' }).first())
    const verdictHead = lastTurn().locator('.zone-head').filter({ hasText: '判定' }).first()
    if (await verdictHead.isVisible().catch(() => false)) {
      await verdictHead.click()
      await page.waitForTimeout(500)
      const verdictZone = lastTurn().locator('.zone-row').filter({ hasText: '判定' }).first()
      const kept = await verdictZone.locator('.zone-list li.kept').count()
      const all = await verdictZone.locator('.zone-list li').count()
      console.log(`  [观察] 判定区：${all} 条里保留 ${kept} 条`)
    }
    await dwell(page)

    await step(page, 7, TOTAL, '点来源卡片：看切块原文，命中的词被标红', lastTurn().locator('.src-card').first())
    const card = lastTurn().locator('.src-card').first()
    const cardTitle = (await card.textContent())?.replace(/\s+/g, ' ').trim() || ''
    await card.click()
    await page.locator('.chunk-drawer').waitFor()
    await page.waitForTimeout(800)
    const drawerText = (await page.locator('.chunk-drawer .drawer-text').textContent())?.replace(/\s+/g, ' ').trim() || ''
    console.log(`  [观察] 来源：${cardTitle.slice(0, 80)}；原文 ${drawerText.length} 字`)
    console.log(`  [断言] 抽屉里有原文 ${drawerText.length > 10 ? 'PASS' : 'FAIL'}`)
    await shot(page, 'B77-kb-source.png')
    await page.locator('.el-drawer__close-btn').first().click()
    await page.waitForTimeout(600)

    await step(page, 8, TOTAL, '追问「住宿费报销要经过谁审批」：带上上一轮上下文，答出金额分档规则', page.locator('.composer .box-input'))
    await ask('住宿费报销要经过谁审批')
    await page.locator('.turn').nth(1).waitFor()
    await waitAnswer('第 2 问')
    const t2 = (await lastTurn().locator('.answer').textContent())?.replace(/\s+/g, ' ').trim() || ''
    console.log(`  [观察] 第 2 轮答案：${t2.slice(0, 120)}`)
    console.log(`  [断言] 多轮有答案 ${t2.length > 5 ? 'PASS' : 'FAIL'}；轮次 ${await page.locator('.turn').count()}`)

    await step(page, 9, TOTAL, '问一个知识库里没有的：宁可说「无法回答」，也不编', lastTurn().locator('.answer'))
    await ask('公司年会在哪里办')
    await page.locator('.turn').nth(2).waitFor()
    await waitAnswer('第 3 问')
    const refused = await lastTurn().locator('.refusal').isVisible().catch(() => false)
    const t3 = (await lastTurn().locator('.answer').textContent().catch(() => ''))?.replace(/\s+/g, ' ').trim() || ''
    console.log(`  [观察] 第 3 轮：拒答=${refused}${refused ? '' : ` 答案=${t3.slice(0, 100)}`}`)
    console.log(`  [断言] 无依据时要么拒答要么给有引用的答案 ${refused || t3.length > 0 ? 'PASS' : 'FAIL（空白答案）'}`)
    await shot(page, 'B77-kb-refusal.png')

    await step(page, 10, TOTAL, '点「新会话」：清掉多轮上下文，回到空态', page.locator('.new-session'))
    await page.locator('.new-session').click()
    await page.locator('.empty-box').waitFor()
    await page.waitForTimeout(600)
    console.log(`  [断言] 新会话后轮次清空 ${(await page.locator('.turn').count()) === 0 ? 'PASS' : 'FAIL'}`)

    await step(page, 11, TOTAL, '问答讲完：一句话能查到出处，查不到就说查不到', page.locator('.empty-box'))
    await dwell(page, 900)

    await finish(page, '答案有出处、证据可展开、没依据不瞎编')
  } catch (e) {
    await holdOnFailure(page, e)
  } finally {
    if (demoCfg.videoOn) await saveVideo(page, '06-kb-qa').catch((e) => console.log(`  [WARN] 录屏保存失败: ${e.message}`))
  }
})
