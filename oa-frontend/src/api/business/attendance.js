import request from '@/api/request'

export function checkIn(data) {
  return request({ url: '/attendance/check-in', method: 'post', data })
}

export function getTodayStatus() {
  return request({ url: '/attendance/today', method: 'get' })
}

export function getRecords(params) {
  return request({ url: '/attendance/records', method: 'get', params })
}

// 考勤时间段配置
export function getTimeConfigs() {
  return request({ url: '/attendance/time-configs', method: 'get' })
}

export function createTimeConfig(data) {
  return request({ url: '/attendance/time-configs', method: 'post', data })
}

export function updateTimeConfig(id, data) {
  return request({ url: `/attendance/time-configs/${id}`, method: 'put', data })
}

export function disableTimeConfig(id) {
  return request({ url: `/attendance/time-configs/${id}/disable`, method: 'put' })
}

export function restoreTimeConfig(id) {
  return request({ url: `/attendance/time-configs/${id}/restore`, method: 'put' })
}

export function deleteTimeConfig(id) {
  return request({ url: `/attendance/time-configs/${id}`, method: 'delete' })
}
