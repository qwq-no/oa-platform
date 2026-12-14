import request from '@/api/request'

export function getRoleList() {
  return request({ url: '/roles', method: 'get' })
}

export function getRoleById(id) {
  return request({ url: `/roles/${id}`, method: 'get' })
}

export function createRole(data) {
  return request({ url: '/roles', method: 'post', data })
}

export function updateRole(id, data) {
  return request({ url: `/roles/${id}`, method: 'put', data })
}

export function disableRole(id) {
  return request({ url: `/roles/${id}/disable`, method: 'put' })
}

export function restoreRole(id) {
  return request({ url: `/roles/${id}/restore`, method: 'put' })
}

export function deleteRole(id) {
  return request({ url: `/roles/${id}`, method: 'delete' })
}

// 该角色下的员工（B94 提供）：data = { records: EmployeeVO[] }，每条的 `userId` 才是 sys_user id
export function getRoleUsers(id) {
  return request({ url: `/roles/${id}/users`, method: 'get' })
}

export function assignRoleUsers(id, userIds) {
  return request({ url: `/roles/${id}/users`, method: 'put', data: { userIds } })
}
