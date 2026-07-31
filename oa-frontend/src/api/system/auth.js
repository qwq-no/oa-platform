import request from '@/api/request'

export function login(data) {
  return request({ url: '/auth/login', method: 'post', data })
}

export function refresh() {
  return request({ url: '/auth/refresh', method: 'post' })
}

export function logout() {
  return request({ url: '/auth/logout', method: 'post' })
}

export function getMenus() {
  return request({ url: '/auth/menus', method: 'get' })
}
