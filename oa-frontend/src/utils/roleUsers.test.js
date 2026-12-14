import { describe, it, expect } from 'vitest'
import {
  employeeLabel,
  employeeOptionLabel,
  userIdsOf,
  selectedLabelMap,
  searchOptions,
  tagLabel,
  assignConfirmText,
  USER_SEARCH_LIMIT,
  USER_SEARCH_HINT,
  NO_USER_TEXT,
} from './roleUsers'

describe('employeeLabel', () => {
  it('姓名 + 工号', () => {
    expect(employeeLabel({ realName: '张三', employeeNo: 'EMP0001' })).toBe('张三（EMP0001）')
  })
  it('只有姓名 / 只有工号 / 都没有', () => {
    expect(employeeLabel({ realName: '张三' })).toBe('张三')
    expect(employeeLabel({ employeeNo: 'EMP0001' })).toBe('EMP0001')
    expect(employeeLabel({})).toBe('未知员工')
    expect(employeeLabel(null)).toBe('未知员工')
  })
})

describe('employeeOptionLabel', () => {
  it('有部门时带部门', () => {
    expect(employeeOptionLabel({ realName: '张三', employeeNo: 'EMP0001', departmentName: '财务部' }))
      .toBe('张三（EMP0001） · 财务部')
  })
  it('部门为空时省略后半段', () => {
    expect(employeeOptionLabel({ realName: '张三', employeeNo: 'EMP0001', departmentName: '  ' }))
      .toBe('张三（EMP0001）')
  })
})

describe('userIdsOf', () => {
  it('取 userId 而非员工 id，并跳过缺失', () => {
    const records = [
      { id: 'e1', userId: 'u1' },
      { id: 'e2', userId: null },
      { id: 'e3' },
      { id: 'e4', userId: 42 },
    ]
    expect(userIdsOf(records)).toEqual(['u1', '42'])
    expect(userIdsOf(null)).toEqual([])
  })
})

describe('selectedLabelMap', () => {
  it('userId → 姓名（工号）', () => {
    expect(selectedLabelMap([{ userId: 'u1', realName: '张三', employeeNo: 'EMP0001' }]))
      .toEqual({ u1: '张三（EMP0001）' })
    expect(selectedLabelMap([])).toEqual({})
  })
})

describe('searchOptions', () => {
  const emp = (id, userId, realName, employeeNo, departmentName) => ({ id, userId, realName, employeeNo, departmentName })

  it('用 userId 作选项值，文案带部门', () => {
    const opts = searchOptions([emp('e1', 'u1', '张三', 'EMP0001', '财务部')])
    expect(opts).toEqual([{ id: 'u1', label: '张三（EMP0001） · 财务部' }])
  })

  it('没有 userId 的员工（无账号）不出现在选项里', () => {
    expect(searchOptions([emp('e1', null, '张三', 'EMP0001', '财务部')])).toEqual([])
  })

  it('同一 userId 只出现一次', () => {
    const opts = searchOptions([emp('e1', 'u1', '张三', 'EMP0001'), emp('e2', 'u1', '张三', 'EMP0001')])
    expect(opts).toHaveLength(1)
  })

  it('空结果时是空数组（下拉确实为空）', () => {
    expect(searchOptions([])).toEqual([])
    expect(searchOptions(null)).toEqual([])
  })
})

describe('tagLabel', () => {
  it('去掉「· 部门」，与回显 tag 写法一致', () => {
    expect(tagLabel('陈雅琴（EMP0004） · 行政人事部')).toBe('陈雅琴（EMP0004）')
    expect(tagLabel('陈雅琴（EMP0004）')).toBe('陈雅琴（EMP0004）')
    expect(tagLabel('')).toBe('')
    expect(tagLabel(undefined)).toBe('')
  })
})

describe('已选文案的兜底链路', () => {
  it('搜索结果换掉后，selectedLabels 仍能给出 tag 文案', () => {
    const first = selectedLabelMap([{ userId: 'u1', realName: '张三', employeeNo: 'EMP0001' }])
    const second = searchOptions([{ userId: 'u2', realName: '李四', employeeNo: 'EMP0002' }])
    expect(second.map((o) => o.id)).toEqual(['u2'])
    expect(first.u1).toBe('张三（EMP0001）')
  })
})

describe('assignConfirmText', () => {
  it('写明覆盖语义与新/原人数', () => {
    expect(assignConfirmText('财务负责人', 2, 1))
      .toBe('将角色「财务负责人」的用户设为已选的 2 人（原 1 人）？未被选中的用户会被移出该角色。')
  })
})

describe('常量', () => {
  it('提示文案与上限一致', () => {
    expect(USER_SEARCH_LIMIT).toBe(20)
    expect(USER_SEARCH_HINT).toContain('20')
    expect(NO_USER_TEXT).toBe('该角色暂无用户')
  })
})
