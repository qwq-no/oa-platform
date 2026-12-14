import {
  DataBoard, User, OfficeBuilding, Key, Menu, Avatar,
  Clock, Document, Bell, Search, Plus, Edit, Delete,
  DocumentAdd, Checked, Files, Collection,
  Calendar, AlarmClock, EditPen, Stamp, DataLine, Promotion, Message, ChatDotRound, Setting,
} from '@element-plus/icons-vue'

/**
 * 菜单 icon 字符串 → Element Plus 图标组件。
 * 键就是组件名：`sys_menu.icon` 存的是 `User` / `Clock` 这种名字（`92` 迁移后的口径）。
 */
const iconMap = {
  DataBoard, User, OfficeBuilding, Key, Menu, Avatar,
  Clock, Document, Bell, Search, Plus, Edit, Delete,
  // `81`：补卡申请 / 补卡审批 / 档案台账（`80` 写入的 icon 值）
  // `88`：知识库管理（Collection）
  DocumentAdd, Checked, Files, Collection,
  // `93`：`92` 迁移表用到的其余 9 个名字，缺一个就是方块
  Calendar, AlarmClock, EditPen, Stamp, DataLine, Promotion, Message, ChatDotRound, Setting,
}

/**
 * 老库里的 Element UI 风格短名 → 组件名。
 * 不是纯 kebab 转驼峰能覆盖的（`office` ≠ `OfficeBuilding`、`data-analysis` ≠ `DataBoard`），
 * 所以显式列一张别名表；能靠 `chat-dot-round → ChatDotRound` 推出的也保留，读起来更直白。
 */
const LEGACY_ICON = {
  bell: 'Bell',
  clock: 'Clock',
  user: 'User',
  office: 'OfficeBuilding',
  document: 'Document',
  setting: 'Setting',
  'data-analysis': 'DataBoard',
  'office-building': 'OfficeBuilding',
  'chat-dot-round': 'ChatDotRound',
  // 纯 kebab 推不出来的两个补充别名
  date: 'Calendar',
  dashboard: 'DataBoard',
}

function kebabToPascal(value) {
  return value
    .split(/[-_\s]+/)
    .filter(Boolean)
    .map((w) => w[0].toUpperCase() + w.slice(1))
    .join('')
}

/** 命中返回组件，未命中返回 undefined（getIcon 再回退 Menu） */
function resolve(iconName) {
  if (!iconName) return undefined
  const raw = String(iconName).trim()
  if (!raw) return undefined
  // 老数据 el-icon-bell / 新数据 Bell 都要能解析
  const stripped = raw.replace(/^el-icon-/, '')
  const legacyKey = stripped.toLowerCase().replace(/[\s_]+/g, '-')
  return (
    iconMap[raw]                                              // 'DataBoard'
    || iconMap[stripped]                                      // 'Bell'（前缀已剥）
    || iconMap[LEGACY_ICON[legacyKey]]                        // 'bell' / 'office' / 'data-analysis'
    || iconMap[kebabToPascal(stripped)]                       // 'chat-dot-round' → 'ChatDotRound'
    || undefined
  )
}

/** 兜底：任意字符串（含乱串 / null）都返回 Menu，不空白、不报错 */
export function getIcon(iconName) {
  return resolve(iconName) || Menu
}

/** 是否真能渲染出一个具体图标（`Menu` 兜底不算） */
export function hasIcon(iconName) {
  return Boolean(resolve(iconName))
}

export { iconMap, LEGACY_ICON }
