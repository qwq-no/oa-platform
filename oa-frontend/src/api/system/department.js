import request from '@/api/request'

export function getDepartmentTree() {
  return request({ url: '/departments', method: 'get' })
}

export function getDepartmentById(id) {
  return request({ url: `/departments/${id}`, method: 'get' })
}

export function createDepartment(data) {
  return request({ url: '/departments', method: 'post', data })
}

export function updateDepartment(id, data) {
  return request({ url: `/departments/${id}`, method: 'put', data })
}

export function deleteDepartment(id) {
  return request({ url: `/departments/${id}`, method: 'delete' })
}

export function disableDepartment(id) {
  return request({ url: `/departments/${id}/disable`, method: 'put' })
}

export function restoreDepartment(id) {
  return request({ url: `/departments/${id}/restore`, method: 'put' })
}

export function getDisabledDepartments() {
  return request({ url: '/departments/disabled', method: 'get' })
}

/** 获取当前用户所在部门及其子部门树（供通知发布页部门选择器） */
export function getMyDepartmentTree() {
  return request({ url: '/departments/my-tree', method: 'get' })
}
