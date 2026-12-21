import { describe, it, expect } from 'vitest'
import { departmentRowClassName } from './departmentHighlight'

describe('departmentRowClassName', () => {
  it('命中我的部门时返回高亮类名', () => {
    expect(departmentRowClassName('d4', 'd4')).toBe('my-dept-row')
  })

  it('其他部门不高亮', () => {
    expect(departmentRowClassName('d1', 'd4')).toBe('')
  })

  it('部门未知（空串 / null）时不高亮任何行', () => {
    expect(departmentRowClassName('d4', '')).toBe('')
    expect(departmentRowClassName('d4', null)).toBe('')
  })
})
