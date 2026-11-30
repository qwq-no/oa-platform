import { onBeforeUnmount } from 'vue'

/** SVG 文本转义，避免水印文字里的 & < > 把标记搞坏 */
function escapeXml(value) {
  return String(value)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
}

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

    // 先量一下文字宽度，决定一个平铺单元的尺寸
    const measure = document.createElement('canvas').getContext('2d')
    measure.font = `${fontSize}px 'PingFang SC', 'Microsoft YaHei', sans-serif`
    const textWidth = Math.ceil(measure.measureText(text).width)
    const cellWidth = textWidth + gap
    const cellHeight = fontSize * 3 + gap

    // 用 SVG 而不是 canvas.toDataURL()：同样效果，体积小一个量级，
    // 而且在开发者工具里也看得懂，不是几 KB 的 base64
    const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="${cellWidth}" height="${cellHeight}">`
      + `<text x="50%" y="50%" text-anchor="middle" dominant-baseline="middle"`
      + ` transform="rotate(${rotate} ${cellWidth / 2} ${cellHeight / 2})"`
      + ` fill="${color}" font-size="${fontSize}"`
      + ` font-family="'PingFang SC','Microsoft YaHei',sans-serif">${escapeXml(text)}</text></svg>`
    const background = `url("data:image/svg+xml;charset=utf-8,${encodeURIComponent(svg)}")`

    container = document.createElement('div')
    container.id = 'watermark-overlay'
    container.style.cssText = `
      position: fixed; top: 0; left: 0; width: 100%; height: 100%;
      pointer-events: none; z-index: 9999;
      background: ${background} repeat;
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
