import request from '@/api/request'

export function publishNotification(data) {
  return request({ url: '/notifications', method: 'post', data })
}

export function getNotificationList(params) {
  return request({ url: '/notifications', method: 'get', params })
}

export function getUnreadCount() {
  return request({ url: '/notifications/unread-count', method: 'get' })
}

export function markRead(id) {
  return request({ url: `/notifications/${id}/read`, method: 'put' })
}

export function markAllRead() {
  return request({ url: '/notifications/read-all', method: 'put' })
}
