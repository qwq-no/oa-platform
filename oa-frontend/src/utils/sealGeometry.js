/**
 * 印章纸面几何：与后端 `SealSchemeService.rectOf/rectsOf/checkOverlap` 一一对应，
 * 骑缝（ridge）按半块比较：第 page 页右缘露左半、第 page+1 页左缘露右半。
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

/** 骑缝方向：NONE / LEFT / RIGHT；兼容 06 批的 `ridge` 布尔（1 → RIGHT） */
export function ridgeSideOf(item) {
  const side = item?.ridgeSide
  // 新字段优先（含显式 NONE）；没有 ridgeSide 时才回退旧 ridge 布尔
  if (side === 'NONE' || side === 'LEFT' || side === 'RIGHT') return side
  const r = item?.ridge
  return r === true || r === 1 || r === '1' || r === 'true' ? 'RIGHT' : 'NONE'
}

/** 是否骑缝（任一方向） */
export function isRidge(item) {
  return ridgeSideOf(item) !== 'NONE'
}

/** 普通条目的纸面矩形（骑缝条目请用 rectsOf 取可见半块） */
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
 * 纸面矩形集合：普通条目 1 块；骑缝条目 2 块可见半块（两半同 y、同宽、不留缝）：
 * RIGHT = 第 page 页右缘 + 第 page+1 页左缘；LEFT = 第 page 页左缘 + 第 page-1 页右缘。
 * 对应后端 rectsOf。
 */
export function rectsOf(item, aspect) {
  const base = rectOf(item, aspect)
  const side = ridgeSideOf(item)
  if (side === 'NONE') return [base]
  const half = base.wMm / 2
  if (side === 'RIGHT') {
    return [
      { page: base.page, xMm: PAGE_W_MM - half, yMm: base.yMm, wMm: half, hMm: base.hMm },
      { page: base.page + 1, xMm: 0, yMm: base.yMm, wMm: half, hMm: base.hMm },
    ]
  }
  return [
    { page: base.page, xMm: 0, yMm: base.yMm, wMm: half, hMm: base.hMm },
    { page: base.page - 1, xMm: PAGE_W_MM - half, yMm: base.yMm, wMm: half, hMm: base.hMm },
  ]
}

/**
 * 同页两两比较纸面矩形（骑缝按半块展开）；两个方向都超过 0.5mm 才算重叠。
 * @param {Array} items 方案条目
 * @param {Object} aspectsBySealId sealId → 图片高宽比
 * @param {Function} [nameOf] 取印章名（默认用条目上的 sealName 或 id）
 * @returns {Array<{aIndex:number,bIndex:number,names:[string,string]}>}
 */
export function findOverlaps(items, aspectsBySealId, nameOf = (item) => item?.sealName || `印章 ${item?.sealId}`) {
  const list = items || []
  const aspects = aspectsBySealId || {}
  const rects = []
  list.forEach((item, index) => {
    for (const rect of rectsOf(item, aspects[item?.sealId])) {
      rects.push({ ...rect, index })
    }
  })
  const out = []
  for (let i = 0; i < rects.length; i++) {
    for (let j = i + 1; j < rects.length; j++) {
      const a = rects[i]
      const b = rects[j]
      if (a.index === b.index) continue
      if (a.page !== b.page) continue
      const overlapW = Math.min(a.xMm + a.wMm, b.xMm + b.wMm) - Math.max(a.xMm, b.xMm)
      const overlapH = Math.min(a.yMm + a.hMm, b.yMm + b.hMm) - Math.max(a.yMm, b.yMm)
      if (overlapW > TOLERANCE_MM && overlapH > TOLERANCE_MM) {
        out.push({ aIndex: a.index, bIndex: b.index, names: [nameOf(list[a.index]), nameOf(list[b.index])] })
      }
    }
  }
  return out
}
