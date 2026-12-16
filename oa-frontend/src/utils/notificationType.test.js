import { describe, expect, it } from 'vitest'
import { notificationTypeMeta } from './notificationType'

describe('通知类型中文名（B112）', () => {
  it('通知：蓝色默认标签、非深色', () => {
    expect(notificationTypeMeta('notice')).toEqual({
      label: '通知', tagType: '', effect: 'light', rawType: 'notice',
    })
  })

  it('公告：warning + dark 突出显示', () => {
    expect(notificationTypeMeta('announcement')).toEqual({
      label: '公告', tagType: 'warning', effect: 'dark', rawType: 'announcement',
    })
  })

  it('两种提醒都显示「提醒」（info），不显示英文', () => {
    for (const type of ['attendance_reminder', 'archive_due']) {
      expect(notificationTypeMeta(type)).toEqual({
        label: '提醒', tagType: 'info', effect: 'light', rawType: type,
      })
    }
  })

  it('未知类型同样兜底为「提醒」，原始 type 仅保留在 rawType', () => {
    expect(notificationTypeMeta('some_future_type')).toEqual({
      label: '提醒', tagType: 'info', effect: 'light', rawType: 'some_future_type',
    })
  })

  it('空值兜底为「提醒」，title 不出现 null/undefined', () => {
    for (const type of [null, undefined, '']) {
      expect(notificationTypeMeta(type)).toEqual({
        label: '提醒', tagType: 'info', effect: 'light', rawType: '',
      })
    }
  })
})
