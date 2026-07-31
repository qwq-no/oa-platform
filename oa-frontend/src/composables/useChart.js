import { ref, onMounted, onBeforeUnmount } from 'vue'
import * as echarts from 'echarts'

/**
 * ECharts 组合式函数 — 自动处理 init / resize / dispose
 *
 * @returns {{ chartRef, setOption }}
 */
export function useChart() {
  const chartRef = ref(null)
  let instance = null

  function setOption(option) {
    if (!chartRef.value) return
    if (!instance) {
      instance = echarts.init(chartRef.value)
    }
    instance.setOption(option, true) // true = not merge
  }

  function handleResize() {
    instance?.resize()
  }

  onMounted(() => {
    window.addEventListener('resize', handleResize)
  })

  onBeforeUnmount(() => {
    window.removeEventListener('resize', handleResize)
    instance?.dispose()
    instance = null
  })

  return { chartRef, setOption }
}
