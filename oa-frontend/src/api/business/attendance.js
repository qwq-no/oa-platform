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

// ---------- 补卡（`62` 后端 / `81` 页面）----------

/**
 * 可补卡清单（`90`）：`days` 默认 30，后端夹在 1~90。
 * 返回 `{ monthUsed, monthlyLimit, days, items[] }`，`items` 已按日期倒序。
 */
export function getMakeupCandidates(params = {}) {
  return request({ url: '/attendance/makeup/candidates', method: 'get', params: { days: 30, ...params } })
}

/** 我的补卡：`status` 可空；分页参数是 `page` / `pageSize` */
export function getMyMakeup(params) {
  return request({ url: '/attendance/makeup/my', method: 'get', params })
}

/** 提交补卡：`checkType` 只有 check_in / check_out；`source=manual` 表示自行发起 */
export function applyMakeup(data) {
  return request({
    url: '/attendance/makeup',
    method: 'post',
    data: { source: 'manual', ...data },
  })
}

/** 撤回补卡：只有 `pending` 能撤（`reason` 可空） */
export function cancelMakeup(id, data) {
  return request({ url: `/attendance/makeup/${id}/cancel`, method: 'put', data })
}

/** 待我审批的补卡（直属下属的 pending） */
export function getPendingMakeup(params) {
  return request({ url: '/attendance/makeup/pending', method: 'get', params })
}

/** 审批补卡：`approved=false` 即驳回（此时 `comment` 必填，前端先拦一次，后端仍是权威） */
export function approveMakeup(id, data) {
  return request({ url: `/attendance/makeup/${id}/approve`, method: 'put', data })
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
