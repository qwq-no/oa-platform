import { onBeforeUnmount } from 'vue'

/**
 * 页面水印 — canvas 绘制 + MutationObserver 防删除
 *
 * @param {string} text  水印文字
 * @param {Object} opts  可选 { fontSize, color, rotate, gap }
 */
export function useWatermark(text, opts = {}) {
  const { fontSize = 16, color = 'rgba(0, 0, 0, 0.07)', rotate = -22, gap = 180 } = opts
  let observer = null
  let container = null

  function create() {
    if (!text) return

    const canvas = document.createElement('canvas')
    const ctx = canvas.getContext('2d')
    ctx.font = `${fontSize}px 'PingFang SC', 'Microsoft YaHei', sans-serif`
    const textWidth = ctx.measureText(text).width
    canvas.width = textWidth + gap
    canvas.height = fontSize * 3 + gap

    ctx.font = `${fontSize}px 'PingFang SC', 'Microsoft YaHei', sans-serif`
    ctx.fillStyle = color
    ctx.textAlign = 'center'
    ctx.textBaseline = 'middle'
    ctx.translate(canvas.width / 2, canvas.height / 2)
    ctx.rotate((rotate * Math.PI) / 180)
    ctx.fillText(text, 0, 0)

    container = document.createElement('div')
    container.id = 'watermark-overlay'
    container.style.cssText = `
      position: fixed; top: 0; left: 0; width: 100%; height: 100%;
      pointer-events: none; z-index: 9999;
      background: url(${canvas.toDataURL()}) repeat;
    `
    document.body.appendChild(container)

    // MutationObserver 防止删除
    observer = new MutationObserver(() => {
      const el = document.getElementById('watermark-overlay')
      if (!el && container) {
        document.body.appendChild(container)
      } else if (el && el !== container && container) {
        // 样式被修改时恢复
        if (el.style.display === 'none') el.style.display = ''
        if (el.style.visibility === 'hidden') el.style.visibility = ''
      }
    })
    observer.observe(document.body, { childList: true, subtree: true, attributes: true })
  }

  function destroy() {
    observer?.disconnect()
    container?.remove()
  }

  onBeforeUnmount(destroy)

  return { create, destroy }
}
