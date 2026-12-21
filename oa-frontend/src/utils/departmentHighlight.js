/** 部门树表的行样式：只高亮当前用户所属部门，未知部门不高亮。 */
export function departmentRowClassName(rowId, myDepartmentId) {
  return myDepartmentId && rowId === myDepartmentId ? 'my-dept-row' : ''
}
