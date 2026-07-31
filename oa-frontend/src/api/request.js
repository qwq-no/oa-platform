import axios from 'axios'
import { ElMessage } from 'element-plus'

const request = axios.create({
  baseURL: '/api',
  timeout: 15000,
})

// —— 无感刷新：模块级状态 ——
let isRefreshing = false
let pendingRequests = []

// 专门用于 refresh 的 axios 实例（不走 request 拦截器，避免循环）
const refreshAxios = axios.create({
  baseURL: '/api',
  timeout: 10000,
})

// —— JWT 过期预检测 ——
function isTokenExpiringSoon(token, bufferSeconds = 300) {
  try {
    const payload = JSON.parse(atob(token.split('.')[1]))
    const now = Math.floor(Date.now() / 1000)
    return payload.exp && (payload.exp - now) < bufferSeconds
  } catch {
    return false
  }
}

// —— 请求拦截器 ——
request.interceptors.request.use(
  async (config) => {
    // ═══ 主动预刷新（进阶）═══
    // 如果 token 剩余有效期 < 5 分钟，且当前不是 refresh 请求本身
    let token = localStorage.getItem('accessToken')
    if (token && config.url !== '/auth/refresh' && isTokenExpiringSoon(token)) {
      if (!isRefreshing) {
        isRefreshing = true
        try {
          const res = await refreshAxios.post('/auth/refresh')
          const newToken = res.data?.data?.accessToken || res.data?.accessToken
          const userData = res.data?.data?.user || res.data?.user
          if (newToken) {
            localStorage.setItem('accessToken', newToken)
            token = newToken
            // 同步更新权限
            if (userData) {
              const stored = JSON.parse(localStorage.getItem('user') || 'null')
              localStorage.setItem('user', JSON.stringify({
                ...(stored || {}),
                roles: userData.roles || [],
                permissions: userData.permissions || [],
              }))
            }
          }
        } catch {
          // 预刷新静默失败，不阻塞请求
        } finally {
          isRefreshing = false
        }
      }
    }

    token = localStorage.getItem('accessToken')
    if (token) {
      config.headers.Authorization = `Bearer ${token}`
    }
    return config
  },
  (error) => Promise.reject(error),
)

// —— 响应拦截器 ——
request.interceptors.response.use(
  (response) => {
    const res = response.data
    if (res.code !== undefined && res.code !== 1) {
      ElMessage.error(res.msg || '操作失败')
      return Promise.reject(new Error(res.msg || '操作失败'))
    }
    return res
  },
  async (error) => {
    if (error.response) {
      const { status, config } = error.response

      // ═══ 401 无感刷新 ═══
      if (status === 401 && !config._retry) {
        // refresh 接口自身 401 → 直接跳登录，不重试
        if (config.url === '/auth/refresh') {
          localStorage.removeItem('accessToken')
          localStorage.removeItem('user')
          window.location.href = '/login'
          return Promise.reject(error)
        }

        // 正在刷新中 → 入队挂起
        if (isRefreshing) {
          return new Promise((resolve) => {
            pendingRequests.push((newToken) => {
              config.headers.Authorization = `Bearer ${newToken}`
              resolve(request(config))
            })
          })
        }

        // 第一个 401 → 发起刷新
        isRefreshing = true
        config._retry = true

        try {
          const res = await refreshAxios.post('/auth/refresh')
          const newToken = res.data?.data?.accessToken || res.data?.accessToken
          const userData = res.data?.data?.user || res.data?.user
          if (newToken) {
            localStorage.setItem('accessToken', newToken)
            // 同步更新 Pinia store（token + 权限）
            try {
              const { useUserStore } = await import('@/stores/user')
              const store = useUserStore()
              store.setAccessToken(newToken)
              if (userData) {
                store.roles = userData.roles || []
                store.permissions = userData.permissions || []
                // 同步更新 localStorage 中的 user
                const stored = JSON.parse(localStorage.getItem('user') || 'null')
                localStorage.setItem('user', JSON.stringify({
                  ...(stored || {}),
                  roles: userData.roles || [],
                  permissions: userData.permissions || [],
                }))
              }
            } catch { /* store 尚未初始化 */ }
          }

          // 重放所有排队请求
          const currentToken = localStorage.getItem('accessToken')
          pendingRequests.forEach((cb) => cb(currentToken))
          pendingRequests = []

          // 重放当前请求
          config.headers.Authorization = `Bearer ${currentToken}`
          return request(config)
        } catch (refreshError) {
          // 刷新失败 → 全部失败 + 清除状态
          pendingRequests = []
          localStorage.removeItem('accessToken')
          localStorage.removeItem('user')
          window.location.href = '/login'
          return Promise.reject(refreshError)
        } finally {
          isRefreshing = false
          pendingRequests = []
        }
      }

      // —— 其他 HTTP 错误 ——
      switch (status) {
        case 403:
          ElMessage.error('无操作权限')
          break
        case 500:
          ElMessage.error('服务器内部错误')
          break
        default:
          ElMessage.error(`请求失败 (${status})`)
      }
    } else {
      ElMessage.error('网络异常，请检查连接')
    }
    return Promise.reject(error)
  },
)

export default request
