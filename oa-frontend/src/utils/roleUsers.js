/**
 * 角色页「关联用户」的纯函数（B95）。
 *
 * 背景：`GET /roles/{id}/users` 返回的每条是 **EmployeeVO**（`id` 是员工 id、`userId` 才是
 * `sys_user` 的 id），而 `PUT /roles/{id}/users` 收的是 `userIds`。两者必须严格区分，
 * 所以这里统一用 `userId` 作为选项值与已选项，`id` 永远不参与提交。
 */

export const USER_SEARCH_LIMIT = 20

/** 下拉底部提示（条数上限写在文案里，改上限时一并改） */
export const USER_SEARCH_HINT = `最多显示 ${USER_SEARCH_LIMIT} 条，请输入关键字缩小范围`

export const NO_USER_TEXT = '该角色暂无用户'

/** `张三（EMP0001）`；缺工号/缺姓名时退化为其中一项，都没有给「未知员工」 */
export function employeeLabel(employee) {
  const name = (employee?.realName || '').trim()
  const no = (employee?.employeeNo || '').trim()
  if (name && no) return `${name}（${no}）`
  return name || no || '未知员工'
}

/** `张三（EMP0001）· 财务部`；没有部门时省略后半段 */
export function employeeOptionLabel(employee) {
  const base = employeeLabel(employee)
  const dept = (employee?.departmentName || '').trim()
  return dept ? `${base} · ${dept}` : base
}

/** 从 `/roles/{id}/users` 的 records 里取 `userId`（去空、统一成字符串） */
export function userIdsOf(records) {
  return (records || [])
    .map((r) => r?.userId)
    .filter((id) => id !== null && id !== undefined && id !== '')
    .map(String)
}

/** `{ userId: '姓名（工号）' }`，用于已选 tag 的文案兜底 */
export function selectedLabelMap(records) {
  const out = {}
  for (const r of records || []) {
    const id = r?.userId
    if (id === null || id === undefined || id === '') continue
    out[String(id)] = employeeLabel(r)
  }
  return out
}

/** 下拉选项文案去掉「· 部门」后作 tag 文案，保证与回显 tag 的写法一致（空值返回 ''，由调用方兜底） */
export function tagLabel(optionLabel) {
  return ((optionLabel || '').split(' · ')[0]).trim()
}

/**
 * 下拉选项 = 当前搜索结果。**不把已选塞进来**：已选 tag 的文案由 `selectedLabels`
 * 经 `el-select` 的 `#label` 插槽兜住，这样搜索结果之外的人也不会显示成 id，
 * 而空关键字搜不到人时下拉确实是空的。
 * 没有 `userId` 的员工没有登录账号、无法分配，直接跳过。
 */
export function searchOptions(results) {
  const seen = new Set()
  const out = []
  for (const e of results || []) {
    const id = e?.userId
    if (id === null || id === undefined || id === '') continue
    const key = String(id)
    if (seen.has(key)) continue
    seen.add(key)
    out.push({ id: key, label: employeeOptionLabel(e) })
  }
  return out
}

/** 提交前的覆盖确认文案（`PUT /roles/{id}/users` 是全量覆盖，这条提示必须出现） */
export function assignConfirmText(roleName, nextCount, originCount) {
  return `将角色「${roleName}」的用户设为已选的 ${nextCount} 人（原 ${originCount} 人）？未被选中的用户会被移出该角色。`
}
