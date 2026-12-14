import { describe, expect, it } from 'vitest'
import { candidateDates, groupCandidates, quotaExceeded, quotaText, weekdayOf } from './makeupCandidate'

const item = (checkDate, checkType, extra = {}) => ({
  checkDate, checkType, weekday: weekdayOf(checkDate),
  label: checkType === 'check_in' ? '上班卡' : '下班卡',
  timeConfigLabel: checkType === 'check_in' ? '上午签到(07:00-09:30)' : '下午签退(17:00-20:00)',
  ...extra,
})

describe('可补卡清单分组', () => {
  it('空清单不炸，返回空数组', () => {
    expect(groupCandidates([])).toEqual([])
    expect(groupCandidates(undefined)).toEqual([])
  })

  it('同一天两张卡归一组，上班卡在前', () => {
    // 后端按日期倒序、组内顺序不保证，这里故意把下班卡放前面
    const groups = groupCandidates([
      item('2026-12-11', 'check_out'),
      item('2026-12-11', 'check_in'),
      item('2026-12-10', 'check_out'),
    ])
    expect(groups).toHaveLength(2)
    expect(groups[0].date).toBe('2026-12-11')
    expect(groups[0].weekday).toBe('周五')
    expect(groups[0].rows.map((r) => r.label)).toEqual(['上班卡', '下班卡'])
    expect(groups[1].rows).toHaveLength(1)
  })

  it('字段缺失的行跳过，不阻塞其它行', () => {
    const groups = groupCandidates([null, { checkType: 'check_in' }, item('2026-12-09', 'check_out')])
    expect(groups).toHaveLength(1)
    expect(groups[0].rows[0].date).toBe('2026-12-09')
  })

  it('后端没给 weekday 时按日期算，日期非法给空串', () => {
    const groups = groupCandidates([{ checkDate: '2026-12-07', checkType: 'check_out' }])
    expect(groups[0].weekday).toBe('周一')
    expect(weekdayOf('2026-13-01')).toBe('')
    expect(weekdayOf(null)).toBe('')
  })

  it('日历禁用集合取自清单日期', () => {
    const dates = candidateDates([item('2026-12-11', 'check_out'), item('2026-12-11', 'check_in'), item('2026-12-10', 'check_in')])
    expect([...dates].sort()).toEqual(['2026-12-10', '2026-12-11'])
    expect(dates.has('2026-12-12')).toBe(false)
    expect(candidateDates(null).size).toBe(0)
  })
})

describe('补卡额度文案', () => {
  it('本月已补 X/Y 次', () => {
    expect(quotaText(1, 3)).toBe('本月已补 1/3 次')
    expect(quotaText(0, 3)).toBe('本月已补 0/3 次')
  })

  it('上限缺失退化成「已补 X 次」，缺 used 按 0', () => {
    expect(quotaText(2, null)).toBe('本月已补 2 次')
    expect(quotaText(undefined, undefined)).toBe('本月已补 0 次')
    expect(quotaText('2', '3')).toBe('本月已补 2/3 次')
  })

  it('用完才禁用，上限为 0 视为不限', () => {
    expect(quotaExceeded(3, 3)).toBe(true)
    expect(quotaExceeded(4, 3)).toBe(true)
    expect(quotaExceeded(2, 3)).toBe(false)
    expect(quotaExceeded(0, 0)).toBe(false)
    expect(quotaExceeded(null, null)).toBe(false)
    expect(quotaExceeded('3', '3')).toBe(true)
  })
})
