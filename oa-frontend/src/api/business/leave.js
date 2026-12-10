import request from '@/api/request'

export function applyLeave(data) {
  return request({ url: '/leaves', method: 'post', data })
}

export function getMyLeaves(params) {
  return request({ url: '/leaves/my', method: 'get', params })
}

export function getPendingLeaves(params) {
  return request({ url: '/leaves/pending', method: 'get', params })
}

export function approveLeave(id, data) {
  return request({ url: `/leaves/${id}/approve`, method: 'put', data })
}

export function getApprovedLeaves(params) {
  return request({ url: '/leaves/approved', method: 'get', params })
}

/** 详情：带 currentLevel / totalLevels / currentLabel / chain（`60` 新增） */
export function getLeaveDetail(id) {
  return request({ url: `/leaves/detail/${id}`, method: 'get' })
}
