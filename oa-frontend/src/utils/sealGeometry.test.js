import { describe, expect, it } from 'vitest'
import { PAGE_H_MM, PAGE_W_MM, dyOf, findOverlaps, isRidge, rectOf, rectsOf } from './sealGeometry'

/** 默认 42mm 方章，左上角 (0,0)，第 1 页 */
const item = (over = {}) => ({
  sealId: 1,
  page: 1,
  xPct: 0,
  yPct: 0,
  diameterPct: 20,
  diameterMm: 42,
  ridge: false,
  ...over,
})

describe('rectOf', () => {
  it('xMm = xPct * 2.1', () => {
    expect(rectOf(item({ xPct: 10 }), 1).xMm).toBeCloseTo(21, 6)
  })

  it('yMm = yPct * 2.97', () => {
    expect(rectOf(item({ yPct: 10 }), 1).yMm).toBeCloseTo(29.7, 6)
  })

  it('wMm 优先取 diameterMm', () => {
    expect(rectOf(item({ diameterMm: 40, diameterPct: 20 }), 1).wMm).toBe(40)
  })

  it('wMm 缺 mm 时按 diameterPct 折算（14% → 29.4mm）', () => {
    expect(rectOf(item({ diameterMm: null, diameterPct: 14 }), 1).wMm).toBeCloseTo(29.4, 6)
  })

  it('hMm = wMm * aspect', () => {
    expect(rectOf(item({ diameterMm: 40 }), 0.5).hMm).toBeCloseTo(20, 6)
  })
})

describe('dyOf', () => {
  it('宽 20%、方章时高度为 20 * 210 / 297', () => {
    expect(dyOf(item({ diameterPct: 20 }), 1)).toBeCloseTo((20 * PAGE_W_MM) / PAGE_H_MM, 6)
  })

  it('aspect=0.5 时高度减半', () => {
    expect(dyOf(item({ diameterPct: 20 }), 0.5)).toBeCloseTo((10 * PAGE_W_MM) / PAGE_H_MM, 6)
  })
})

describe('findOverlaps', () => {
  it('同页相交 → 命中', () => {
    const hits = findOverlaps([item({ xPct: 10, yPct: 10 }), item({ xPct: 15, yPct: 12 })], { 1: 1 })
    expect(hits).toHaveLength(1)
    expect(hits[0]).toMatchObject({ aIndex: 0, bIndex: 1 })
  })

  it('只压住 0.4mm（未超过容差）→ 不算重叠', () => {
    // 第一枚 [0,42]，第二枚从 41.6mm 开始，横向只压 0.4mm < 0.5
    const hits = findOverlaps([item(), item({ xPct: 41.6 / 2.1 })], { 1: 1 })
    expect(hits).toHaveLength(0)
  })

  it('不同页 → 不算重叠', () => {
    const hits = findOverlaps([item({ page: 1 }), item({ page: 2 })], { 1: 1 })
    expect(hits).toHaveLength(0)
  })

  it('骑缝条目展开成两块：第 page 页右缘 + 第 page+1 页左缘', () => {
    const rects = rectsOf(item({ page: 2, xPct: 50, diameterMm: 42, ridge: true }), 1)
    expect(rects).toHaveLength(2)
    expect(rects[0]).toMatchObject({ page: 2, xMm: 189, wMm: 21 })
    expect(rects[1]).toMatchObject({ page: 3, xMm: 0, wMm: 21 })
  })

  it('存量 LEFT 展开成两块：第 page 页左缘 + 第 page-1 页右缘（后端仍兼容）', () => {
    const rects = rectsOf(item({ page: 2, xPct: 50, diameterMm: 42, ridgeSide: 'LEFT' }), 1)
    expect(rects).toHaveLength(2)
    expect(rects[0]).toMatchObject({ page: 2, xMm: 0, wMm: 21 })
    expect(rects[1]).toMatchObject({ page: 1, xMm: 189, wMm: 21 })
  })

  it('ridgeSide 优先于旧 ridge 布尔', () => {
    expect(isRidge({ ridge: 0, ridgeSide: 'RIGHT' })).toBe(true)
    expect(isRidge({ ridge: 1, ridgeSide: 'NONE' })).toBe(false)
  })

  it('骑缝只按可见半块比较：右缘普通章命中，左缘普通章不命中', () => {
    const ridge = item({ page: 2, xPct: 50, ridge: true })
    const rightEdge = item({ page: 2, xPct: 90 })
    const leftEdge = item({ page: 2, xPct: 0 })
    expect(findOverlaps([ridge, rightEdge], { 1: 1 })).toHaveLength(1)
    expect(findOverlaps([ridge, leftEdge], { 1: 1 })).toHaveLength(0)
  })

  it('两枚同名章重叠时 names 返回两个章名', () => {
    const hits = findOverlaps([item(), item({ xPct: 5 })], { 1: 1 }, () => '合同专用章')
    expect(hits[0].names).toEqual(['合同专用章', '合同专用章'])
  })
})

describe('isRidge', () => {
  it('兼容 1 / true / "1"', () => {
    expect(isRidge({ ridge: 1 })).toBe(true)
    expect(isRidge({ ridge: true })).toBe(true)
    expect(isRidge({ ridge: '1' })).toBe(true)
    expect(isRidge({ ridge: 0 })).toBe(false)
  })
})
