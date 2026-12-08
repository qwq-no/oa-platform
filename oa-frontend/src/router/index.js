import { createRouter, createWebHistory } from 'vue-router'
import { useUserStore } from '@/stores/user'

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes: [
    {
      path: '/login',
      name: 'Login',
      component: () => import('@/views/Login.vue'),
      meta: { public: true },
    },
    {
      path: '/',
      name: 'Layout',
      component: () => import('@/views/Layout.vue'),
      redirect: '/attendance/checkin',
      children: [], // 动态 addRoute 填充
    },
    // 404 通配（动态路由添加完毕后也会加一条到 Layout 下）
    {
      path: '/:pathMatch(.*)*',
      name: 'NotFound',
      component: () => import('@/views/NotFound.vue'),
    },
  ],
})

// 路由守卫
router.beforeEach(async (to) => {
  const token = localStorage.getItem('accessToken')
  const userStore = useUserStore()

  // 1. 公开页面 → 直接放行；已登录则跳首页
  if (to.meta.public) {
    return token ? '/attendance/checkin' : undefined
  }

  // 2. 无 token → 登录页
  if (!token) return '/login'

  // 3. 已登录但菜单未加载（首次登录或 F5 刷新）→ 拉取菜单 → 动态注册路由
  if (!userStore.menusLoaded) {
    try {
      const menus = await userStore.fetchMenus()
      const dynamicRoutes = userStore.buildRoutesFromMenus(menus)
      // 确保签到页始终注册（所有角色都有签到权限，不依赖后端菜单）
      const hasCheckIn = dynamicRoutes.some((r) => r.path === '/attendance/checkin')
      if (!hasCheckIn) {
        router.addRoute('Layout', {
          path: '/attendance/checkin',
          name: 'CheckIn',
          component: () => import('@/views/attendance/CheckIn.vue'),
          meta: { title: '签到打卡', icon: 'Clock' },
        })
      }
      // 确保个人中心始终注册（右上角头像下拉入口，不出现在侧边菜单）
      const hasProfile = dynamicRoutes.some((r) => r.path === '/profile')
      if (!hasProfile) {
        router.addRoute('Layout', {
          path: '/profile',
          name: 'Profile',
          component: () => import('@/views/profile/Profile.vue'),
          meta: { title: '个人中心', icon: 'Avatar' },
        })
      }
      // 确保知识库问答始终注册（菜单入口由 store 按 kb:ask 权限补，见 B50）
      const hasKbAsk = dynamicRoutes.some((r) => r.path === '/kb/ask')
      if (!hasKbAsk) {
        router.addRoute('Layout', {
          path: '/kb/ask',
          name: 'KbAsk',
          component: () => import('@/views/kb/KbAsk.vue'),
          meta: { title: '知识库问答', icon: 'Search' },
        })
      }
      dynamicRoutes.forEach((route) => {
        router.addRoute('Layout', route)
      })
      // 加一条 404 放到 Layout 下最后
      router.addRoute('Layout', {
        path: '/:pathMatch(.*)*',
        name: 'LayoutNotFound',
        component: () => import('@/views/NotFound.vue'),
      })
      // 用 router.replace 重新导航（next() 在动态路由场景可能无法正确重新解析）
      // 返回目标地址让 vue-router 重新解析（新注册的动态路由才会生效）
      return { path: to.path, query: to.query, hash: to.hash, replace: true }
    } catch {
      userStore.clearAuth()
      return '/login'
    }
  }

  // 4. 已登录访问 /login → 重定向首页
  if (to.path === '/login') return '/attendance/checkin'

  return undefined
})

export default router
