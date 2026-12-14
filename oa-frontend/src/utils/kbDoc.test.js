import { describe, expect, it } from 'vitest'
import {
  MAX_KB_FILE_BYTES,
  categoryOptions,
  formatKbTime,
  scopeText,
  validateKbFile,
} from './kbDoc'

describe('validateKbFile', () => {
  it('没有文件时提示选择', () => {
    expect(validateKbFile(null)).toBe('请选择要上传的文件')
    expect(validateKbFile({ name: '', size: 10 })).toBe('请选择要上传的文件')
  })

  it('只收 .md（大小写都认）', () => {
    expect(validateKbFile({ name: '制度.pdf', size: 10 })).toBe('只支持 Markdown（.md）文件')
    expect(validateKbFile({ name: '制度.md', size: 10 })).toBe('')
    expect(validateKbFile({ name: '制度.MD', size: 10 })).toBe('')
  })

  it('空文件与超过 5 MB 都拦下', () => {
    expect(validateKbFile({ name: '制度.md', size: 0 })).toBe('文件是空的')
    expect(validateKbFile({ name: '制度.md', size: MAX_KB_FILE_BYTES + 1 }))
      .toBe('文件超过 5 MB，请拆分后再上传')
    // 边界：正好 5 MB 放行
    expect(validateKbFile({ name: '制度.md', size: MAX_KB_FILE_BYTES })).toBe('')
  })
})

describe('scopeText', () => {
  it('两个范围都空 = 全员', () => {
    expect(scopeText(null, null)).toBe('全员')
    expect(scopeText('', '  ')).toBe('全员')
  })

  it('有范围就按 部门:/角色: 原样展示，不换算', () => {
    expect(scopeText('d1,d2', null)).toBe('部门:d1,d2')
    expect(scopeText(null, 'r1')).toBe('角色:r1')
    expect(scopeText('d1', 'r1,r2')).toBe('部门:d1 / 角色:r1,r2')
    expect(scopeText(' d1 ', ' r1 ')).toBe('部门:d1 / 角色:r1')
  })
})

describe('formatKbTime', () => {
  it('空值与非法值不吞信息', () => {
    expect(formatKbTime(null)).toBe('-')
    expect(formatKbTime('')).toBe('-')
    expect(formatKbTime('不是时间')).toBe('不是时间')
  })

  it('ISO 与空格分隔都能格式化到分钟', () => {
    expect(formatKbTime('2026-12-14T19:20:31')).toBe('2026-12-14 19:20')
    expect(formatKbTime('2026-12-14 09:05:00')).toBe('2026-12-14 09:05')
  })
})

describe('categoryOptions', () => {
  it('去重、去空、按中文排序', () => {
    expect(categoryOptions([
      { category: '制度' },
      { category: '系统说明' },
      { category: '制度' },
      { category: '' },
      { category: null },
      {},
    ])).toEqual(['系统说明', '制度'])
  })

  it('空列表不报错', () => {
    expect(categoryOptions()).toEqual([])
    expect(categoryOptions([])).toEqual([])
  })
})
