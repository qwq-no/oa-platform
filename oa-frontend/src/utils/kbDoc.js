/**
 * 知识库管理页的展示与校验纯函数（B88）。
 *
 * 为什么单独抽出来：
 * - 「只收 .md / ≤ 5MB」前后端各校验一次，前端这份要能单测（后端那份见
 *   `KbManageService.validateUpload`，两边的文案刻意一致）；
 * - 「空范围显示全员」「时间怎么显示」是展示口径，写在模板里就没法测了。
 */

/** 与服务端 `KbManageService.MAX_UPLOAD_BYTES` 保持一致。 */
export const MAX_KB_FILE_BYTES = 5 * 1024 * 1024

/**
 * 上传前置校验。
 *
 * @param {{ name?: string, size?: number } | null} file el-upload 的 raw file
 * @returns {string} 错误文案；空字符串 = 通过
 */
export function validateKbFile(file) {
  if (!file || !file.name) return '请选择要上传的文件'
  if (!/\.md$/i.test(file.name)) return '只支持 Markdown（.md）文件'
  if (!file.size) return '文件是空的'
  if (file.size > MAX_KB_FILE_BYTES) return '文件超过 5 MB，请拆分后再上传'
  return ''
}

/**
 * 可见范围：两个字段都空 = 全员，否则 `部门:xxx / 角色:yyy`（plan 89 §二-2 的展示口径）。
 *
 * 后端存的是逗号串（`dept_scope`/`role_scope`），这里**不做任何解析与换算**，
 * 原样展示——管理员填什么就显示什么，前端猜错比不显示更糟。
 */
export function scopeText(deptScope, roleScope) {
  const parts = []
  const dept = (deptScope || '').trim()
  const role = (roleScope || '').trim()
  if (dept) parts.push(`部门:${dept}`)
  if (role) parts.push(`角色:${role}`)
  return parts.length ? parts.join(' / ') : '全员'
}

/**
 * `updated_at` → `YYYY-MM-DD HH:mm`。
 *
 * 后端返回的是 `2026-12-14T19:20:31`（Jackson 默认 ISO），直接交给 `new Date` 在
 * Safari 上也能解析；解析不出来就原样显示，不吞掉信息。
 */
export function formatKbTime(value) {
  if (!value) return '-'
  const date = value instanceof Date ? value : new Date(String(value).replace(' ', 'T'))
  if (Number.isNaN(date.getTime())) return String(value)
  const pad = (n) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} `
    + `${pad(date.getHours())}:${pad(date.getMinutes())}`
}

/**
 * 分类下拉的选项：从**当前页**的记录里取，空分类不出现。
 *
 * 没有单独的分类接口（plan 88 只要求列表接口），22 篇的量级下这样够用；
 * 若以后语料多到一页装不下，再把分类做成独立端点，而不是在这里猜。
 */
export function categoryOptions(records) {
  const seen = new Set()
  for (const row of records || []) {
    const category = (row?.category || '').trim()
    if (category) seen.add(category)
  }
  return [...seen].sort((a, b) => a.localeCompare(b, 'zh-Hans-CN'))
}
