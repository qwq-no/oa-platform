import request from '@/api/request'

export function getEmployeeList(params) {
  return request({ url: '/employees', method: 'get', params })
}

export function getEmployeeRoleOptions() {
  return request({ url: '/employees/role-options', method: 'get' })
}

export function getEmployeeById(id) {
  return request({ url: `/employees/${id}`, method: 'get' })
}

export function createEmployee(data) {
  return request({ url: '/employees', method: 'post', data })
}

export function updateEmployee(id, data) {
  return request({ url: `/employees/${id}`, method: 'put', data })
}

export function deleteEmployee(id) {
  return request({ url: `/employees/${id}`, method: 'delete' })
}

export function getSubordinates() {
  return request({ url: '/employees/subordinates', method: 'get' })
}
