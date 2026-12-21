import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import { getMenus } from '@/api/system/auth'

// 菜单 component 字符串 → Vue 组件映射
// 注意：后端种子数据的 component 字段与前端文件路径不一定一一对应
const componentMap = {
  // 直接映射
  Dashboard: () => import('@/views/Dashboard.vue'),
  'employee/EmployeeList': () => import('@/views/employee/EmployeeList.vue'),
  'department/DepartmentList': () => import('@/views/department/DepartmentList.vue'),
  'role/RoleList': () => import('@/views/role/RoleList.vue'),
  'profile/Profile': () => import('@/views/profile/Profile.vue'),
  // 后端种子数据别名 → 拆分后的独立页面
  'department/DepartmentTree': () => import('@/views/department/DepartmentList.vue'),
  'attendance/CheckIn': () => import('@/views/attendance/CheckIn.vue'),
  'leave/LeaveApply': () => import('@/views/leave/LeaveApply.vue'),
  'leave/MyLeaves': () => import('@/views/leave/MyLeaves.vue'),
  'leave/LeaveApproval': () => import('@/views/leave/LeaveApproval.vue'),
  'leave/LeaveStatus': () => import('@/views/leave/LeaveStatus.vue'),
  'notification/AnnouncementPublish': () => import('@/views/notification/AnnouncementPublish.vue'),
  'notification/NoticePublish': () => import('@/views/notification/NoticePublish.vue'),
  'notification/NotificationList': () => import('@/views/notification/NotificationList.vue'),
  'attendance/AttendanceRecords': () => import('@/views/attendance/AttendanceRecords.vue'),
  'attendance/AttendanceSettings': () => import('@/views/attendance/AttendanceSettings.vue'),
  // `80` 把补卡/归档的菜单行补成可点，`81` 补上对应组件（缺映射会静默回退 Dashboard）
  'attendance/MakeupApply': () => import('@/views/attendance/MakeupApply.vue'),
  'attendance/MakeupApproval': () => import('@/views/attendance/MakeupApproval.vue'),
  'document/ArchiveLedger': () => import('@/views/document/ArchiveLedger.vue'),
  'system/RoleList': () => import('@/views/role/RoleList.vue'),
  'dashboard/Dashboard': () => import('@/views/Dashboard.vue'),
  'document/DocumentWorkbench': () => import('@/views/document/DocumentWorkbench.vue'),
  'document/DocumentSettings': () => import('@/views/document/DocumentSettings.vue'),
  'kb/KbAsk': () => import('@/views/kb/KbAsk.vue'),
  // `88`：知识库管理（菜单行走 sql/38，缺这个映射会静默回退 Dashboard）
  'kb/KbManage': () => import('@/views/kb/KbManage.vue'),
}

/**
 * 前端补的本地菜单（B50）。
 * 后端种子里只有隐藏父菜单 `m-kb-1`（`visible=0`）+ `kb:ask`/`kb:manage` 两个按钮权限，
 * 没有可见的页面入口；加菜单要改库、不在前端范围内，所以按权限在这里补一条。
 */
const LOCAL_MENUS = [
  {
    id: 'local-kb-ask',
    name: '知识库问答',
    path: '/kb/ask',
    type: 'menu',
    icon: 'Search',
    component: 'kb/KbAsk',
    permission: 'kb:ask',
    visible: 1,
  },
]

export const useUserStore = defineStore('user', () => {
  // 从 localStorage 恢复状态（F5 刷新不丢失）
  const stored = JSON.parse(localStorage.getItem('user') || 'null')

  const accessToken = ref(localStorage.getItem('accessToken') || '')
  const username = ref(stored?.username ?? '')
  const realName = ref(stored?.realName ?? '')
  const roles = ref(stored?.roles ?? [])
  const permissions = ref(stored?.permissions ?? [])
  const scope = ref(stored?.scope ?? 1)
  const departmentId = ref(stored?.departmentId ?? '')

  // 动态菜单
  const menus = ref([])
  const menusLoaded = ref(false)

  const isLoggedIn = computed(() => !!accessToken.value)

  function setAuth(token, user) {
    accessToken.value = token
    username.value = user.username
    realName.value = user.realName
    roles.value = user.roles || []
    permissions.value = user.permissions || []
    scope.value = user.scope ?? 1
    departmentId.value = user.departmentId ?? ''
    // 登录后需要重新加载菜单（不同角色菜单不同）
    menus.value = []
    menusLoaded.value = false

    localStorage.setItem('accessToken', token)
    localStorage.setItem('user', JSON.stringify({
      username: user.username,
      realName: user.realName,
      roles: user.roles || [],
      permissions: user.permissions || [],
      scope: user.scope ?? 1,
      departmentId: user.departmentId ?? '',
    }))
  }

  function clearAuth() {
    accessToken.value = ''
    username.value = ''
    realName.value = ''
    roles.value = []
    permissions.value = []
    scope.value = 1
    departmentId.value = ''
    menus.value = []
    menusLoaded.value = false

    localStorage.removeItem('accessToken')
    localStorage.removeItem('user')
  }

  function hasPermission(perm) {
    return permissions.value.includes(perm)
  }

  function hasRole(roleCode) {
    return roles.value.includes(roleCode)
  }

  function setAccessToken(token) {
    accessToken.value = token
    localStorage.setItem('accessToken', token)
  }

  /** 把本地菜单并进后端菜单树：已有同路径就不重复加，权限不够就不加 */
  function withLocalMenus(list) {
    const extra = LOCAL_MENUS.filter(
      (m) => hasPermission(m.permission) && !list.some((x) => x.path === m.path),
    )
    if (!extra.length) return list
    return [...list, ...extra.map((m) => ({ ...m, children: [] }))]
  }

  async function fetchMenus() {
    try {
      const res = await getMenus()
      menus.value = withLocalMenus(res.data || [])
      menusLoaded.value = true
      return menus.value
    } catch {
      menus.value = []
      menusLoaded.value = false
      throw new Error('获取菜单失败')
    }
  }

  // 菜单 → 路由配置（仅 type=menu 创建路由，目录项递归处理子节点）
  function buildRoutesFromMenus(menuTree) {
    const routes = []
    for (const m of menuTree) {
      // type=menu → 创建路由
      if (m.type === 'menu' && m.visible !== 0) {
        routes.push({
          path: m.path,
          name: m.name || m.path?.replace(/\//g, '_'),
          component: componentMap[m.component] || (() => import('@/views/Dashboard.vue')),
          meta: { title: m.name, icon: m.icon, permission: m.permission },
        })
      }
      // 递归处理子节点（目录和菜单都可能嵌套）
      if (m.children?.length) {
        routes.push(...buildRoutesFromMenus(m.children))
      }
    }
    return routes
  }

  return {
    accessToken, username, realName, roles, permissions, scope, departmentId,
    menus, menusLoaded,
    isLoggedIn, setAuth, clearAuth, hasPermission, hasRole, setAccessToken,
    fetchMenus, buildRoutesFromMenus,
  }
})

