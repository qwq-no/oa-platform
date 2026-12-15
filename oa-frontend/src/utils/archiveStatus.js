/**
 * 档案台账（`63`/`64` 后端 / `81` 页面）的状态、类别、保管期口径。
 *
 * `generatedByName` 的两种空值（`80` §二.3）：`system` 来源解析成 `null` → 显示「系统」；
 * 员工 id 没解析出来 → 退回原始 `generatedBy`，别把「不知道是谁」也显示成「系统」。
 */

export const ARCHIVE_STATUS_TEXT = {
  archived: '已归档',
  void: '已撤销',
}

export const ARCHIVE_STATUS_TAG = {
  archived: 'success',
  void: 'info',
}

/** `doc_template.doc_type` 映射：GW 公文 / DJ 单证（`63` §二） */
export const ARCHIVE_CATEGORY_TEXT = {
  GW: '公文',
  DJ: '单证',
}

export function archiveStatusText(status) {
  return ARCHIVE_STATUS_TEXT[status] || status || '-'
}

export function archiveStatusTag(status) {
  return ARCHIVE_STATUS_TAG[status] || 'info'
}

export function archiveCategoryText(category) {
  return ARCHIVE_CATEGORY_TEXT[category] || category || '-'
}

/**
 * 模板 `docType` → 归档类别，与后端 `ArchiveCategory.of` 同口径：
 * `GW` / `GW_*` / `GONGWEN`（忽略大小写）/ 含「公文」→ 公文，其余（含 null）→ 单证。
 */
export function templateCategory(docType) {
  if (docType === null || docType === undefined) return 'DJ'
  const raw = String(docType)
  const upper = raw.toUpperCase()
  if (upper === 'GW' || upper.startsWith('GW_') || upper === 'GONGWEN' || raw.includes('公文')) {
    return 'GW'
  }
  return 'DJ'
}

export function templateCategoryText(docType) {
  return archiveCategoryText(templateCategory(docType))
}

/** 生成人列：姓名 → 系统 → 原始值 → `-` */
export function generatorText(row) {
  if (!row) return '-'
  if (row.generatedByName) return row.generatedByName
  const raw = row.generatedBy
  if (!raw) return '-'
  return raw === 'system' ? '系统' : String(raw)
}

/** 保管期：`0` / `null` = 永久（`63` §二） */
export function retentionText(years) {
  const n = Number(years)
  return n > 0 ? `${n} 年` : '永久'
}

/** 到期日：`null` = 永久归档 */
export function dueDateText(dueDate) {
  return dueDate || '永久'
}

/** 后端时间字段有两种形态：`2026-12-09T18:30:44`（详情）与 `2026-12-09 18:30:44`（列表） */
export function formatDateTime(value) {
  if (!value) return '-'
  return String(value).replace('T', ' ').slice(0, 19)
}

function startOfDay(date) {
  const d = new Date(date)
  d.setHours(0, 0, 0, 0)
  return d
}

/**
 * 「近 N 天到期」卡片：只数**已归档**且到期日落在 [今天, 今天+N 天] 的档案。
 * 纯函数，`now` 可注入，配套单测（不在模板里算日期）。
 */
export function dueSoonCount(rows, days = 30, now = new Date()) {
  const today = startOfDay(now)
  const limit = new Date(today)
  limit.setDate(limit.getDate() + days)
  return (Array.isArray(rows) ? rows : []).filter((row) => {
    if (!row || row.status !== 'archived' || !row.dueDate) return false
    const due = startOfDay(`${String(row.dueDate).slice(0, 10)}T00:00:00`)
    return due >= today && due <= limit
  }).length
}

/** 本年度新增：`stats.byYear` 里当前年份的计数（后端没给就是 0，不在前端跨接口凑） */
export function thisYearCount(byYear, now = new Date()) {
  const year = now.getFullYear()
  const hit = (Array.isArray(byYear) ? byYear : []).find((x) => Number(x?.label) === year)
  return Number(hit?.count) || 0
}
