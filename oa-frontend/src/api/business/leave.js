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

/**
 * 年假余额（`84`）。**只传 `year`，不传查不到**。
 * 实测口径：该年有账 → `data=[{leaveType:'annual', year, totalDays, usedDays, remainingDays}]`；
 * 未建账 → `data=[]`（细节见 `utils/leaveBalance.js` 的 `formatBalance`）。
 * 这是年假专项（`leaveType=annual`），别拿它算病假/事假。
 */
export function getLeaveBalance(year) {
  return request({ url: '/leaves/balance', method: 'get', params: { year } })
}

/**
 * 撤回（pending）/ 撤销（approved，后端回滚年假额度）。
 * 网关没有单独权限条目，靠登录态 + 业务层校验本人，所以不要加 `v-permission`。
 * `data` 形如 `{ reason }`，可省略（`61` 的接口 body 允许缺省）。
 */
export function cancelLeave(id, data) {
  return request({ url: `/leaves/${id}/cancel`, method: 'put', data })
}
