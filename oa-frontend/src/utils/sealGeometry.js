/**
 * 印章纸面几何：与后端 `SealSchemeService.rectOf/checkOverlap` 一一对应，
 * 改这里必须同时改 Java 那一份（两处口径漂移会导致"前端不提示、后端拒绝"）。
 */

export const PAGE_W_MM = 210
export const PAGE_H_MM = 297
/** 贴边不算重叠：两个方向的重叠都要超过这个容差 */
export const TOLERANCE_MM = 0.5

/** 章在页面上的高度百分比：宽 d，页面 210×297，按图片自身比例折算 */
export function dyOf(item, aspect) {
  const d = Number(item?.diameterPct) || 0
  return d * (PAGE_W_MM / PAGE_H_MM) * (Number(aspect) || 1)
}

/** 纸面矩形（毫米）：x/y 为左上角，w 取直径 mm（缺省时按 pct 折算），h = w × 图片比例 */
export function rectOf(item, aspect) {
  const xPct = Number(item?.xPct) || 0
  const yPct = Number(item?.yPct) || 0
  const wMm = item?.diameterMm != null
    ? Number(item.diameterMm)
    : (Number(item?.diameterPct) || 0) * PAGE_W_MM / 100
  return {
    page: Number(item?.page) || 1,
    xMm: xPct * PAGE_W_MM / 100,
    yMm: yPct * PAGE_H_MM / 100,
    wMm,
    hMm: wMm * (Number(aspect) || 1),
  }
}

/**
 * 同页两两比较纸面矩形；两个方向都超过 0.5mm 才算重叠。
 * @param {Array} items 方案条目
 * @param {Object} aspectsBySealId sealId → 图片高宽比
 * @param {Function} [nameOf] 取印章名（默认用条目上的 sealName 或 id）
 * @returns {Array<{aIndex:number,bIndex:number,names:[string,string]}>}
 */
export function findOverlaps(items, aspectsBySealId, nameOf = (item) => item?.sealName || `印章 ${item?.sealId}`) {
  const list = items || []
  const aspects = aspectsBySealId || {}
  const rects = list.map((item) => rectOf(item, aspects[item?.sealId]))
  const out = []
  for (let i = 0; i < rects.length; i++) {
    for (let j = i + 1; j < rects.length; j++) {
      const a = rects[i]
      const b = rects[j]
      if (a.page !== b.page) continue
      const overlapW = Math.min(a.xMm + a.wMm, b.xMm + b.wMm) - Math.max(a.xMm, b.xMm)
      const overlapH = Math.min(a.yMm + a.hMm, b.yMm + b.hMm) - Math.max(a.yMm, b.yMm)
      if (overlapW > TOLERANCE_MM && overlapH > TOLERANCE_MM) {
        out.push({ aIndex: i, bIndex: j, names: [nameOf(list[i]), nameOf(list[j])] })
      }
    }
  }
  return out
}
