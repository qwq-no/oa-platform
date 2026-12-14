/**
 * 补卡「可补卡清单」（`90` 后端接口 / `91` 弹窗）的纯函数口径。
 *
 * 抽出来的原因：清单要同时喂给「分组列表」「日历禁用」「额度提示」三处，
 * 各写一遍很容易把「同一天两张卡」或「清单为空」写岔；文案也只在这里拼一次，
 * 配套 `makeupCandidate.test.js`。
 *
 * 缺卡规则一律以后端 `items` 为准，**前端不重算**（计划 `91` §三）。
 */

/** `2026-12-11` → `周五`；解析失败给空串，别让整页白屏 */
export function weekdayOf(dateStr) {
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(String(dateStr || ''))
  if (!m) return ''
  const [y, mo, d] = [Number(m[1]), Number(m[2]), Number(m[3])]
  if (mo < 1 || mo > 12 || d < 1 || d > 31) return '' // `new Date` 会把 13 月滚成次年，先挡
  const date = new Date(y, mo - 1, d)
  if (Number.isNaN(date.getTime()) || date.getMonth() !== mo - 1 || date.getDate() !== d) return ''
  return ['周日', '周一', '周二', '周三', '周四', '周五', '周六'][date.getDay()]
}

/** 日历禁用用：清单里出现过的日期集合 */
export function candidateDates(items) {
  const set = new Set()
  for (const item of items || []) {
    if (item?.checkDate) set.add(String(item.checkDate))
  }
  return set
}

/**
 * 按日期分组，同一天两张卡归一组，组内 `check_in` 前置。
 * 日期顺序沿用后端（倒序，最近的缺卡在最上面），不在这里重排。
 * 字段缺失的行直接跳过 —— 宁可少一行，也不能整页渲染失败。
 */
export function groupCandidates(items) {
  const groups = []
  const byDate = new Map()
  for (const item of items || []) {
    if (!item?.checkDate) continue
    const date = String(item.checkDate)
    let group = byDate.get(date)
    if (!group) {
      group = { date, weekday: item.weekday || weekdayOf(date), rows: [] }
      byDate.set(date, group)
      groups.push(group)
    }
    group.rows.push({
      ...item,
      date,
      checkType: item.checkType || '',
      label: item.label || '',
      timeConfigLabel: item.timeConfigLabel || '',
    })
  }
  const rank = (type) => (type === 'check_in' ? 0 : 1)
  for (const group of groups) group.rows.sort((a, b) => rank(a.checkType) - rank(b.checkType))
  return groups
}

/**
 * 把接口里的数字（可能是 `'3'`）转成整数；`null` / `undefined` / `''` / `NaN` 一律当缺失。
 * 不能直接用 `Number()`：`Number(null)` 是 0，会把「上限没给」当成「上限为 0」。
 */
function toCount(value) {
  if (value === null || value === undefined || value === '') return null
  const n = Number(value)
  return Number.isFinite(n) ? n : null
}

/** 额度文案：`本月已补 1/3 次`；上限缺失时退化成 `本月已补 1 次` */
export function quotaText(monthUsed, monthlyLimit) {
  const used = toCount(monthUsed) ?? 0
  const limit = toCount(monthlyLimit)
  if (limit === null) return `本月已补 ${used} 次`
  return `本月已补 ${used}/${limit} 次`
}

/** 额度是否已用完（后端仍是权威，这里只用来提前禁按钮） */
export function quotaExceeded(monthUsed, monthlyLimit) {
  const used = toCount(monthUsed)
  const limit = toCount(monthlyLimit)
  if (used === null || limit === null || limit <= 0) return false
  return used >= limit
}
