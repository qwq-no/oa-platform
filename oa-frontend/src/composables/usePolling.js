import { ref, onBeforeUnmount } from 'vue'

/**
 * 通用轮询组合式函数
 *
 * @param {Function} fetchFn    轮询回调
 * @param {number}   intervalMs 间隔（毫秒），默认 30000
 * @returns {{ data, error, start, stop }}
 */
export function usePolling(fetchFn, intervalMs = 30000) {
  const data = ref(null)
  const error = ref(null)
  let timer = null
  let paused = false

  async function execute() {
    if (paused) return
    try {
      const res = await fetchFn()
      data.value = res.data ?? res
      error.value = null
    } catch (e) {
      error.value = e
    }
  }

  function start() {
    stop()
    execute() // 首次立即执行
    timer = setInterval(execute, intervalMs)
  }

  function stop() {
    if (timer) {
      clearInterval(timer)
      timer = null
    }
  }

  function onVisibilityChange() {
    if (document.hidden) {
      paused = true
    } else {
      paused = false
      execute() // 标签页切回时立即刷新
    }
  }

  document.addEventListener('visibilitychange', onVisibilityChange)

  onBeforeUnmount(() => {
    stop()
    document.removeEventListener('visibilitychange', onVisibilityChange)
  })

  return { data, error, start, stop }
}
