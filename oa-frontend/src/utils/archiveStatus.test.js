import { describe, expect, it } from 'vitest'
import {
  archiveCategoryText, archiveStatusTag, archiveStatusText, dueDateText,
  dueSoonCount, formatDateTime, generatorText, retentionText, templateCategory,
  templateCategoryText, thisYearCount,
} from './archiveStatus'

const now = new Date('2026-12-11T10:00:00')

const row = (patch = {}) => ({
  status: 'archived', generatedByName: '赵乾程', generatedBy: 'e1', dueDate: '2036-12-09', ...patch,
})

describe('档案状态 / 类别 / 保管期', () => {
  it('两态文案与标签色', () => {
    expect(archiveStatusText('archived')).toBe('已归档')
    expect(archiveStatusText('void')).toBe('已撤销')
    expect(archiveStatusTag('archived')).toBe('success')
    expect(archiveStatusTag('void')).toBe('info')
    expect(archiveStatusTag('other')).toBe('info')
  })

  it('类别 GW/DJ，未知原样透出', () => {
    expect(archiveCategoryText('GW')).toBe('公文')
    expect(archiveCategoryText('DJ')).toBe('单证')
    expect(archiveCategoryText('ZZ')).toBe('ZZ')
    expect(archiveCategoryText(null)).toBe('-')
  })

  it('保管期 0 或空 = 永久', () => {
    expect(retentionText(10)).toBe('10 年')
    expect(retentionText('30')).toBe('30 年')
    expect(retentionText(0)).toBe('永久')
    expect(retentionText(null)).toBe('永久')
  })

  it('到期日 null 显示永久', () => {
    expect(dueDateText('2036-12-09')).toBe('2036-12-09')
    expect(dueDateText(null)).toBe('永久')
  })

  it('时间两种形态都归一成 yyyy-MM-dd HH:mm:ss', () => {
    expect(formatDateTime('2026-12-09T18:30:44')).toBe('2026-12-09 18:30:44')
    expect(formatDateTime('2026-12-09 18:30:44')).toBe('2026-12-09 18:30:44')
    expect(formatDateTime(null)).toBe('-')
  })
})

describe('生成人显示口径（80 §二.3）', () => {
  it('有姓名用姓名', () => {
    expect(generatorText(row())).toBe('赵乾程')
  })

  it('system 解析成 null → 显示「系统」', () => {
    expect(generatorText(row({ generatedByName: null, generatedBy: 'system' }))).toBe('系统')
  })

  it('解析不到姓名但原始值是员工号 → 退回原始值，不冒充「系统」', () => {
    expect(generatorText(row({ generatedByName: null, generatedBy: 'EMP0001' }))).toBe('EMP0001')
  })

  it('两者都空给 -', () => {
    expect(generatorText({})).toBe('-')
    expect(generatorText(null)).toBe('-')
  })
})

describe('台账顶部卡片', () => {
  it('近 30 天到期只数已归档且落在窗口内的', () => {
    const rows = [
      row({ id: 1, dueDate: '2026-12-11' }), // 今天，算
      row({ id: 2, dueDate: '2027-01-10' }), // 第 30 天，算
      row({ id: 3, dueDate: '2027-01-11' }), // 第 31 天，不算
      row({ id: 4, dueDate: '2026-12-01' }), // 已过期，不算
      row({ id: 5, dueDate: '2026-12-20', status: 'void' }), // 已撤销，不算
      row({ id: 6, dueDate: null }), // 永久，不算
    ]
    expect(dueSoonCount(rows, 30, now)).toBe(2)
  })

  it('空集合 / 非数组不炸', () => {
    expect(dueSoonCount([], 30, now)).toBe(0)
    expect(dueSoonCount(null, 30, now)).toBe(0)
  })

  it('本年度新增取 byYear 当年计数', () => {
    expect(thisYearCount([{ label: 2026, count: 4 }, { label: 2025, count: 9 }], now)).toBe(4)
    expect(thisYearCount([{ label: 2025, count: 9 }], now)).toBe(0)
    expect(thisYearCount(null, now)).toBe(0)
  })
})

describe('模板 docType 类别口径（104，对齐 ArchiveCategory.of）', () => {
  it('GW / GW_* / GONGWEN / 含公文 → 公文，其余 → 单证', () => {
    expect(templateCategory('GW')).toBe('GW')
    expect(templateCategory('GW_通知')).toBe('GW')
    expect(templateCategory('gw_请示')).toBe('GW')
    expect(templateCategory('GONGWEN')).toBe('GW')
    expect(templateCategory('gongwen')).toBe('GW')
    expect(templateCategory('关于公文')).toBe('GW')
    expect(templateCategory('CONTRACT')).toBe('DJ')
    expect(templateCategory('BL')).toBe('DJ')
    expect(templateCategory('FOO')).toBe('DJ')
    expect(templateCategory(null)).toBe('DJ')
    expect(templateCategory(undefined)).toBe('DJ')
    expect(templateCategory('')).toBe('DJ')
  })

  it('显示文案为 公文 / 单证', () => {
    expect(templateCategoryText('GW_通知')).toBe('公文')
    expect(templateCategoryText('CONTRACT')).toBe('单证')
    expect(templateCategoryText('BL')).toBe('单证')
    expect(templateCategoryText(null)).toBe('单证')
  })
})
