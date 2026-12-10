import { describe, expect, it } from 'vitest'
import {
  buildStepPatch, buildStepPatches, canEditStep, countdownText, defaultComment, executedSummary,
  isPlanExpired, needsHumanLabel, parseTime, planDeadline, planStatusText,
  remainingMs, sourceOpenByDefault, stepDecision, stepEditError, stepStatusText,
  stepStatusTagType, stopText,
} from './actPlan'

const NEEDS_HUMAN_STEP = {
  no: 1,
  actionType: 'approval.batch',
  status: 'needs_human',
  summary: '转人工 黄子涵 病假 09-13~09-22（10 天）',
  rationale: '该假期类型需《病假条》，系统没有附件字段、无法核对材料，转人工',
  params: { items: [] },
  preview: { leaveId: 'demo-leave-0114', decision: 'needs_human' },
  source: { reason: '身体不适就医', facts: ['假期类型：病假'] },
}

const APPROVE_STEP = {
  no: 2,
  actionType: 'approval.batch',
  status: 'proposed',
  summary: '通过 王子涵 事假 12-10~12-11（2 天）',
  rationale: '事假无需材料，余额充足',
  preview: { leaveId: 'demo-leave-0200', decision: 'approve' },
  source: { reason: '家中有事', facts: ['假期类型：事假'] },
}

const DONE_STEP = { ...APPROVE_STEP, status: 'executed' }

describe('方案 / 步骤状态文案', () => {
  it('needs_human 显示「转人工，未处理」，不是驳回、不是已跳过', () => {
    expect(stepStatusText('needs_human')).toBe('转人工，未处理')
    expect(stepStatusText('needs_human')).not.toContain('驳回')
  })

  it('步骤与方案的状态都有中文，未知状态原样返回', () => {
    expect(stepStatusText('executed')).toBe('已执行')
    expect(stepStatusText('compensated')).toBe('已撤回')
    expect(stepStatusText('weird')).toBe('weird')
    expect(planStatusText('proposed')).toBe('待授权')
    expect(planStatusText('done')).toBe('已执行')
    expect(planStatusText(null)).toBe('-')
  })

  it('转人工与失败都是红标签，已执行是绿标签', () => {
    expect(stepStatusTagType('needs_human')).toBe('danger')
    expect(stepStatusTagType('failed')).toBe('danger')
    expect(stepStatusTagType('executed')).toBe('success')
  })
})

describe('倒计时与过期', () => {
  const now = parseTime('2026-12-10 21:10:00').getTime()

  it('后端时间串 `yyyy-MM-dd HH:mm:ss` 能解析成本地时间', () => {
    expect(parseTime('2026-12-10 21:10:00')?.getFullYear()).toBe(2026)
    expect(parseTime('')).toBeNull()
    expect(parseTime('不是时间')).toBeNull()
  })

  it('未授权看 expiresAt，已授权改看 authorizeExpiresAt（5 分钟）', () => {
    const plan = {
      status: 'proposed',
      expiresAt: '2026-12-10 21:40:00',
      authorizeExpiresAt: '2026-12-10 21:15:00',
    }
    expect(planDeadline(plan)).toBe('2026-12-10 21:40:00')
    expect(planDeadline({ ...plan, status: 'authorized' })).toBe('2026-12-10 21:15:00')
  })

  it('倒计时 mm:ss，不足一分钟报秒数，到点报「已过期」', () => {
    expect(countdownText('2026-12-10 21:40:00', now)).toBe('30:00')
    expect(countdownText('2026-12-10 21:10:30', now)).toBe('30 秒')
    expect(countdownText('2026-12-10 21:09:59', now)).toBe('已过期')
    expect(remainingMs('2026-12-10 21:09:59', now)).toBe(0)
  })

  it('到点即过期；已执行 / 已取消不算过期', () => {
    const base = { status: 'proposed', expiresAt: '2026-12-10 21:40:00' }
    expect(isPlanExpired(base, now)).toBe(false)
    expect(isPlanExpired(base, now + 31 * 60 * 1000)).toBe(true)
    expect(isPlanExpired({ ...base, status: 'done' }, now + 31 * 60 * 1000)).toBe(false)
    expect(isPlanExpired({ ...base, status: 'expired' }, now)).toBe(true)
  })
})

describe('原文展开与可编辑判定', () => {
  it('转人工 / 驳回默认展开原文，通过默认折叠', () => {
    expect(sourceOpenByDefault(NEEDS_HUMAN_STEP)).toBe(true)
    expect(sourceOpenByDefault(APPROVE_STEP)).toBe(false)
    expect(sourceOpenByDefault({ preview: { decision: 'reject' } })).toBe(true)
  })

  it('只有未执行的 approval.batch 步可改；已执行 / leave.apply 不可改', () => {
    expect(canEditStep(NEEDS_HUMAN_STEP)).toBe(true)
    expect(canEditStep(APPROVE_STEP)).toBe(true)
    expect(canEditStep(DONE_STEP)).toBe(false)
    expect(canEditStep({ actionType: 'leave.apply', status: 'proposed' })).toBe(false)
  })

  it('判定从 preview.decision 取，取不到返回空串', () => {
    expect(stepDecision(APPROVE_STEP)).toBe('approve')
    expect(stepDecision({ preview: {} })).toBe('')
    expect(stepDecision(null)).toBe('')
  })

  it('原因默认用后端 rationale，原样不改', () => {
    expect(defaultComment(NEEDS_HUMAN_STEP)).toBe(NEEDS_HUMAN_STEP.rationale)
    expect(defaultComment(null)).toBe('')
  })
})

describe('改判组装（PATCH /steps）', () => {
  it('通过→驳回：leaveId 从 preview 取，判定映射成 reject，原因进 comment', () => {
    const patch = buildStepPatch(APPROVE_STEP, 'reject', '  材料不足  ')
    expect(patch.stepNo).toBe(2)
    expect(patch.params.items[0]).toEqual({
      leaveId: 'demo-leave-0200', decision: 'reject', comment: '材料不足',
    })
    expect(patch.rationale).toBe('用户改为驳回：材料不足')
  })

  it('转人工→通过：reason 原文不动，rationale 说明是用户改的', () => {
    const patch = buildStepPatch(NEEDS_HUMAN_STEP, 'approve', '病假条已线下核对')
    expect(patch.params.items[0].decision).toBe('approve')
    expect(patch.rationale).toBe('用户改为通过：病假条已线下核对')
    expect(patch.rationale).not.toContain(NEEDS_HUMAN_STEP.source.reason)
  })

  it('必须选通过/驳回且原因非空', () => {
    expect(stepEditError('', 'x')).toBe('请选择通过或驳回')
    expect(stepEditError('approve', '   ')).toBe('请填写原因')
    expect(stepEditError('approve', '有原因')).toBe('')
  })

  it('PATCH 提交整份方案：只有被改的步带 params，其余步只回 stepNo + rationale', () => {
    const steps = [NEEDS_HUMAN_STEP, APPROVE_STEP, { ...APPROVE_STEP, no: 3, status: 'executed' }]
    const body = buildStepPatches(steps, 1, 'approve', '线下核对过了')
    expect(body).toHaveLength(3)
    expect(body[0].params.items[0]).toEqual({
      leaveId: 'demo-leave-0114', decision: 'approve', comment: '线下核对过了',
    })
    // 其余步不能带 params：后端会拿 {items:[]} 报「必须给 items」，也会把整表当成新方案
    expect('params' in body[1]).toBe(false)
    expect(body[1]).toEqual({ stepNo: 2, rationale: APPROVE_STEP.rationale })
    expect(body[2].stepNo).toBe(3)
    expect(buildStepPatches(undefined, 1, 'approve', 'x')).toEqual([])
  })
})

describe('执行结果摘要', () => {
  it('stoppedAt 非空时提示停在第几步', () => {
    expect(stopText({ stoppedAt: 2 })).toBe('第 2 步失败，已停在 2，可修正后继续')
    expect(stopText({ stoppedAt: null })).toBe('')
  })

  it('已处理步数包含转人工与已撤回（都算跑过）', () => {
    const plan = { steps: [NEEDS_HUMAN_STEP, DONE_STEP, { status: 'proposed' }] }
    expect(executedSummary(plan)).toBe('已处理 2 / 3 步')
    expect(executedSummary({ steps: [] })).toBe('')
  })

  it('needsHuman[] 是步号数组：回查方案 summary，查不到写「第 N 步」', () => {
    const steps = [NEEDS_HUMAN_STEP, APPROVE_STEP]
    expect(needsHumanLabel(1, steps)).toBe(NEEDS_HUMAN_STEP.summary)
    expect(needsHumanLabel(9, steps)).toBe('第 9 步')
    expect(needsHumanLabel({ summary: '转人工 杨子涵 年假' })).toBe('转人工 杨子涵 年假')
    expect(needsHumanLabel('demo-leave-0113')).toBe('demo-leave-0113')
    expect(needsHumanLabel(null)).toBe('')
  })
})
