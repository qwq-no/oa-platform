/**
 * 年假余额的展示口径（`84`）。
 *
 * 铁律：**额度一律用后端 `remainingDays`**，前端不自己 `total - used`（`84` §三）。
 * 这里只做「null 归一 + 数字格式 + 是否超额」三件事，配套 `leaveBalance.test.js`。
 */

/** 该年没有额度账（`GET /leaves/balance` 的 `data` 为 null）时的文案，不能显示成 0。 */
export const NO_BALANCE_TEXT = '该年暂无额度账'

function num(value) {
  const n = Number(value)
  return Number.isFinite(n) ? n : 0
}

/** 天数展示：整数不带小数点（5 而不是 5.0），小数最多两位（0.5 / 1.25）。 */
export function formatDays(value) {
  const n = num(value)
  return Number.isInteger(n) ? String(n) : String(Math.round(n * 100) / 100)
}

/**
 * `{leaveType:'annual', year, totalDays, usedDays, remainingDays}` → 展示用对象。
 * `balance` 为 null / undefined / `[]`（该年未建账）时 `empty: true`，各数字归 0 但**不要拿去显示成 "0 天"**。
 * 注意接口实测（`84`）返回的是**数组**：有账 `[ {…} ]`，无账 `[]`，两种都要吃得下；
 * 传了 `year` 就**按年份选行**（`83` §5.5：`data[0]` 不能无脑取，先选中目标年）。
 */
export function formatBalance(balance, year = null) {
  const item = pickItem(balance, year)
  if (!item) {
    return { remaining: 0, used: 0, total: 0, empty: true, text: NO_BALANCE_TEXT }
  }
  const remaining = num(item.remainingDays)
  const used = num(item.usedDays)
  const total = num(item.totalDays)
  return {
    remaining,
    used,
    total,
    empty: false,
    text: `已用 ${formatDays(used)} / 共 ${formatDays(total)} 天`,
  }
}

/** 数组里按年份挑出目标行；行里根本没有 `year` 字段时退回第一行（老口径兼容）。 */
function pickItem(balance, year) {
  const list = (Array.isArray(balance) ? balance : (balance ? [balance] : [])).filter(Boolean)
  if (!list.length) return null
  if (year === null || year === undefined || year === '') return list[0]
  const dated = list.filter((b) => b.year !== null && b.year !== undefined && b.year !== '')
  if (!dated.length) return list[0]
  return dated.find((b) => Number(b.year) === Number(year)) || null
}

/**
 * 申请天数是否已超出剩余额度（严格大于；相等不算超）。
 * `balance` 为空 → `false`（查不到账就不提示，后端仍然权威）；天数非正 / 非法 → `false`。
 */
export function overBalance(days, balance, year = null) {
  const info = formatBalance(balance, year)
  if (info.empty) return false
  const d = Number(days)
  if (!Number.isFinite(d) || d <= 0) return false
  return d > info.remaining
}

/** 年份下拉：今年 / 明年 / 后年（默认今年，切换重新拉）。 */
export function balanceYears(baseYear = new Date().getFullYear()) {
  const labels = ['今年', '明年', '后年']
  return labels.map((label, i) => ({ value: baseYear + i, label: `${baseYear + i}（${label}）` }))
}

/** 请假天数预览：起止都算，含首尾；缺日期 / 结束早于开始 → 0。 */
export function leaveDays(startDate, endDate) {
  if (!startDate || !endDate) return 0
  const start = new Date(`${startDate}T00:00:00`)
  const end = new Date(`${endDate}T00:00:00`)
  if (Number.isNaN(start.getTime()) || Number.isNaN(end.getTime())) return 0
  const diff = Math.round((end.getTime() - start.getTime()) / 86400000) + 1
  return diff > 0 ? diff : 0
}

/** 从 `YYYY-MM-DD` 取年份；取不到用 `fallback`（默认今年）。 */
export function yearOf(dateText, fallback = new Date().getFullYear()) {
  const matched = /^(\d{4})/.exec(String(dateText || ''))
  return matched ? Number(matched[1]) : fallback
}
