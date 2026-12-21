import { describe, expect, it } from 'vitest'
import { EMPLOYEE_RELATION_OPTIONS } from './employeeFilters'

describe('员工列表关系筛选（B118）', () => {
  it('关系下拉只提供我的上级 / 我的下属，值符合接口契约', () => {
    expect(EMPLOYEE_RELATION_OPTIONS).toEqual([
      { label: '我的上级', value: 'superior' },
      { label: '我的下属', value: 'subordinate' },
    ])
  })

  it('关系值唯一且不为空，避免筛选参数歧义', () => {
    const values = EMPLOYEE_RELATION_OPTIONS.map((option) => option.value)
    expect(new Set(values).size).toBe(values.length)
    expect(values.every(Boolean)).toBe(true)
  })
})
