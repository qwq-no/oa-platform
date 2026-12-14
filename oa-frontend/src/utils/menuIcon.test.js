import { describe, it, expect } from 'vitest'
import { DataBoard, Bell, OfficeBuilding, ChatDotRound, Menu, User } from '@element-plus/icons-vue'
import { getIcon, hasIcon } from './menuIcon'

describe('menuIcon', () => {
  it('组件名直通：DataBoard → DataBoard', () => {
    expect(getIcon('DataBoard')).toBe(DataBoard)
  })

  it('老格式 el-icon-bell → Bell（剥离前缀）', () => {
    expect(getIcon('el-icon-bell')).toBe(Bell)
  })

  it('空串 / null / undefined → Menu 兜底，不空白不报错', () => {
    expect(getIcon('')).toBe(Menu)
    expect(getIcon(null)).toBe(Menu)
    expect(getIcon(undefined)).toBe(Menu)
    expect(getIcon('   ')).toBe(Menu)
  })

  it('乱串 foo → Menu 兜底', () => {
    expect(getIcon('foo')).toBe(Menu)
    expect(getIcon('el-icon-foo')).toBe(Menu)
  })

  it('旧短名 bell → Bell（别名表）', () => {
    expect(getIcon('bell')).toBe(Bell)
  })

  it('别名表覆盖推不出来的旧名：office → OfficeBuilding', () => {
    expect(getIcon('office')).toBe(OfficeBuilding)
  })

  it('kebab 名：chat-dot-round → ChatDotRound', () => {
    expect(getIcon('chat-dot-round')).toBe(ChatDotRound)
  })

  it('首字母小写能救回（user → User），整体写错仍回退', () => {
    expect(getIcon('user')).toBe(User)
    // 全小写的合成词推成 `Databoard`，库里没有 → 兜底，不会瞎猜成 DataBoard
    expect(getIcon('databoard')).toBe(Menu)
  })

  it('hasIcon：能渲染真图标为 true，兜底为 false', () => {
    expect(hasIcon('Bell')).toBe(true)
    expect(hasIcon('el-icon-bell')).toBe(true)
    expect(hasIcon('foo')).toBe(false)
    expect(hasIcon('')).toBe(false)
    expect(hasIcon(null)).toBe(false)
  })
})
