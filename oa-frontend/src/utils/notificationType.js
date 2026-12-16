const TYPE_META = {
  notice: { label: '通知', tagType: '', effect: 'light' },
  announcement: { label: '公告', tagType: 'warning', effect: 'dark' },
  attendance_reminder: { label: '提醒', tagType: 'info', effect: 'light' },
  archive_due: { label: '提醒', tagType: 'info', effect: 'light' },
}

const REMINDER_META = { label: '提醒', tagType: 'info', effect: 'light' }

/**
 * 通知类型统一文案；未知类型也显示「提醒」，原始枚举只放进 title 提示。
 */
export function notificationTypeMeta(type) {
  const rawType = type == null ? '' : String(type)
  return { ...(TYPE_META[type] ?? REMINDER_META), rawType }
}
