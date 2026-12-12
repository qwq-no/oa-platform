import { describe, expect, it } from 'vitest'
import {
  NO_BALANCE_TEXT, balanceYears, formatBalance, formatDays, leaveDays, overBalance, yearOf,
} from './leaveBalance'

const five = { leaveType: 'annual', year: 2027, totalDays: 5.0, usedDays: 0.0, remainingDays: 5.0 }
const usedUp = { leaveType: 'annual', year: 2027, totalDays: 5.0, usedDays: 5.0, remainingDays: 0.0 }

// 接口实测返回的是数组（`84`）：有账 `[{…}]`，无账 `[]`
const fiveArr = [five]
const usedUpArr = [usedUp]

describe('年假余额归一（null 不能显示成 0）', () => {
  it('该年未建账（null / 空数组）→ empty，文案是「暂无额度账」', () => {
    const info = formatBalance(null)
    expect(info.empty).toBe(true)
    expect(info.text).toBe(NO_BALANCE_TEXT)
    expect(info.remaining).toBe(0)
    expect(formatBalance(undefined).empty).toBe(true)
    expect(formatBalance([]).empty).toBe(true)
    expect(formatBalance([]).text).toBe(NO_BALANCE_TEXT)
  })

  it('有账 → empty=false，剩余/已用/总额按后端给的值', () => {
    const info = formatBalance(fiveArr)
    expect(info).toEqual({
      remaining: 5, used: 0, total: 5, empty: false, text: '已用 0 / 共 5 天',
    })
    // 兼容直接传对象的老口径
    expect(formatBalance(five)).toEqual(info)
  })

  it('传了年份就按年份选行（不能无脑取 data[0]）', () => {
    const rows = [{ leaveType: 'annual', year: 2026, totalDays: 5, usedDays: 2, remainingDays: 3 },
      { leaveType: 'annual', year: 2027, totalDays: 5, usedDays: 0, remainingDays: 5 }]
    expect(formatBalance(rows, 2027).remaining).toBe(5)
    expect(formatBalance(rows, 2026).remaining).toBe(3)
    expect(formatBalance(rows, 2028).empty).toBe(true)
    expect(formatBalance(rows, '2027').remaining).toBe(5)
    // 行里没有 year 字段时退回第一行（老口径）
    expect(formatBalance([{ totalDays: 5, usedDays: 1, remainingDays: 4 }], 2027).remaining).toBe(4)
    expect(overBalance(4, rows, 2026)).toBe(true)
    expect(overBalance(4, rows, 2027)).toBe(false)
  })

  it('剩余 0 是「0 天」，不是「暂无额度账」', () => {
    const info = formatBalance(usedUpArr)
    expect(info.empty).toBe(false)
    expect(info.remaining).toBe(0)
    expect(info.text).toBe('已用 5 / 共 5 天')
  })

  it('小数 0.5 与 5.0 的显示', () => {
    expect(formatDays(0.5)).toBe('0.5')
    expect(formatDays(5.0)).toBe('5')
    expect(formatDays('2.50')).toBe('2.5')
    expect(formatDays(null)).toBe('0')
    expect(formatBalance([{ totalDays: 3.5, usedDays: 3.0, remainingDays: 0.5 }]).remaining).toBe(0.5)
    expect(formatBalance([{ totalDays: 3.5, usedDays: 3.0, remainingDays: 0.5 }]).text)
      .toBe('已用 3 / 共 3.5 天')
  })
})

describe('超额判定（只提示，不拦提交）', () => {
  it('超过剩余额度 → true', () => {
    expect(overBalance(7, fiveArr)).toBe(true)
    expect(overBalance(1, usedUpArr)).toBe(true)
  })

  it('等于 / 小于余额 → false（边界相等不算超）', () => {
    expect(overBalance(5, fiveArr)).toBe(false)
    expect(overBalance(4, fiveArr)).toBe(false)
    expect(overBalance(0, fiveArr)).toBe(false)
  })

  it('余额为空（该年无账）→ 不提示', () => {
    expect(overBalance(7, null)).toBe(false)
    expect(overBalance(7, undefined)).toBe(false)
    expect(overBalance(7, [])).toBe(false)
  })

  it('天数非法 → 不提示', () => {
    expect(overBalance('', fiveArr)).toBe(false)
    expect(overBalance(undefined, fiveArr)).toBe(false)
    expect(overBalance('abc', fiveArr)).toBe(false)
    expect(overBalance(-3, fiveArr)).toBe(false)
  })
})

describe('年份下拉与日期小工具', () => {
  it('今年 / 明年 / 后年 三个选项', () => {
    expect(balanceYears(2026)).toEqual([
      { value: 2026, label: '2026（今年）' },
      { value: 2027, label: '2027（明年）' },
      { value: 2028, label: '2028（后年）' },
    ])
  })

  it('请假天数含首尾，缺日期或倒序给 0', () => {
    expect(leaveDays('2027-01-04', '2027-01-08')).toBe(5)
    expect(leaveDays('2027-01-04', '2027-01-04')).toBe(1)
    expect(leaveDays('2027-01-08', '2027-01-04')).toBe(0)
    expect(leaveDays('', '2027-01-04')).toBe(0)
    expect(leaveDays('not-a-date', '2027-01-04')).toBe(0)
  })

  it('年份从开始日期取，取不到用今年', () => {
    expect(yearOf('2027-01-04')).toBe(2027)
    expect(yearOf('', 2026)).toBe(2026)
    expect(yearOf(null, 2026)).toBe(2026)
  })
})
