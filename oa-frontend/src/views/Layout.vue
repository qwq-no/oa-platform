<script setup>
import { ref, computed, provide, watch, onMounted, onUnmounted } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import {
  DataBoard, User, OfficeBuilding, Key, Menu, Avatar,
  Clock, Document, Bell, SwitchButton, Fold, Expand,
  Search, Plus, Edit, Delete, DocumentAdd, Checked, Files, Collection,
} from '@element-plus/icons-vue'
import { logout } from '@/api/system/auth'
import { getUnreadCount } from '@/api/business/notification'
import { useUserStore } from '@/stores/user'
import { useWatermark } from '@/composables/useWatermark'
import { usePolling } from '@/composables/usePolling'

const router = useRouter()
const route = useRoute()
const userStore = useUserStore()

const isCollapsed = ref(false)

// —— 手机档（<768）抽屉：桌面折叠逻辑完全不动 ——
const mq = window.matchMedia('(max-width: 767px)')
const isMobile = ref(mq.matches)
const drawerOpen = ref(false)
const asideWidth = computed(() => (isMobile.value ? '220px' : isCollapsed.value ? '64px' : '220px'))

function onMqChange(e) {
  isMobile.value = e.matches
  if (!e.matches) drawerOpen.value = false
}

// 路由切换自动收起，手机点完菜单不该停在遮罩上
watch(() => route.path, () => { drawerOpen.value = false })

watch([drawerOpen, isMobile], ([open, mobile]) => {
  document.body.style.overflow = open && mobile ? 'hidden' : ''
})

// —— 通知轮询 ——
const unreadCount = ref(0)
const unreadDetail = ref({ notice: 0, announcement: 0 })
const { start: startPolling } = usePolling(async () => {
  try {
    const res = await getUnreadCount()
    const d = res.data ?? {}
    unreadCount.value = d.total ?? 0
    unreadDetail.value = { notice: d.notice ?? 0, announcement: d.announcement ?? 0 }
  } catch { /* ignore */ }
}, 30000)
startPolling()

// 供子页面在一键已读后立即消红点
function updateUnreadBadge(total, notice, announcement) {
  unreadCount.value = total
  unreadDetail.value = { notice, announcement }
}
provide('updateUnreadBadge', updateUnreadBadge)

// —— 水印（工号 + 姓名） ——
const watermarkText = `${userStore.username || ''}  ${userStore.realName || userStore.username || ''}`
const { create: createWatermark } = useWatermark(watermarkText)
createWatermark()

// 图标字符串 → 组件映射
const iconMap = {
  DataBoard, User, OfficeBuilding, Key, Menu, Avatar,
  Clock, Document, Bell, Search, Plus, Edit, Delete,
  // `81`：补卡申请 / 补卡审批 / 档案台账（`80` 写入的 icon 值）
  // `88`：知识库管理（Collection）
  DocumentAdd, Checked, Files, Collection,
}

function getIcon(iconName) {
  return iconMap[iconName] || Menu
}

// 从 store 取菜单树，过滤 button + invisible，扁平化单子目录
const menuTree = computed(() => {
  function filterButtons(items) {
    return items
      .filter((m) => m.type !== 'button' && m.visible !== 0)
      .map((m) => ({
        ...m,
        children: m.children ? filterButtons(m.children) : [],
      }))
  }
  // 单子目录扁平化：如果 directory 下只有 1 个可见 menu → 直接提升为顶层菜单项
  function flattenSingle(items) {
    return items.flatMap((item) => {
      const visibleChildren = (item.children || []).filter((c) => c.type === 'menu')
      if (item.type === 'directory' && visibleChildren.length === 1) {
        const child = visibleChildren[0]
        return [{
          ...child,
          name: item.name,       // 用目录名（如"数据看板"而非"首页看板"）
          icon: item.icon || child.icon,
          children: [],
        }]
      }
      if (item.children?.length) {
        return [{ ...item, children: flattenSingle(item.children) }]
      }
      return [item]
    })
  }
  return flattenSingle(filterButtons(userStore.menus))
})

const activeMenu = computed(() => route.path)

function handleMenuClick(path) {
  router.push(path)
}

async function handleLogout() {
  try {
    await ElMessageBox.confirm('确定要退出登录吗？', '提示', {
      type: 'warning',
    })
    await logout().catch(() => {})
    userStore.clearAuth()
    router.push('/login')
  } catch {
    // 取消
  }
}

function onKeydown(e) {
  if (e.key === 'Escape' && drawerOpen.value) drawerOpen.value = false
}

onMounted(() => {
  mq.addEventListener('change', onMqChange)
  window.addEventListener('keydown', onKeydown)
})

onUnmounted(() => {
  mq.removeEventListener('change', onMqChange)
  window.removeEventListener('keydown', onKeydown)
  document.body.style.overflow = ''
})
</script>

<template>
  <el-container class="layout-container">
    <!-- 手机档遮罩：点空白关闭抽屉 -->
    <div v-if="isMobile && drawerOpen" class="drawer-mask" @click="drawerOpen = false" />
    <!-- 侧边栏 -->
    <el-aside :width="asideWidth" class="layout-aside" :class="{ 'is-open': drawerOpen }">
      <div class="aside-header">
        <span v-if="!isCollapsed || isMobile" class="aside-title">OA 办公系统</span>
        <el-button
          v-if="!isMobile"
          class="aside-collapse"
          :icon="isCollapsed ? Expand : Fold"
          text
          @click="isCollapsed = !isCollapsed"
        />
      </div>
      <el-menu
        :default-active="activeMenu"
        :collapse="!isMobile && isCollapsed"
        :collapse-transition="false"
        background-color="#304156"
        text-color="#bfcbd9"
        active-text-color="#ffffff"
        @select="handleMenuClick"
      >
        <!-- 递归渲染菜单树 -->
        <template v-for="item in menuTree" :key="item.id">
          <!-- 有子菜单 → el-sub-menu -->
          <el-sub-menu
            v-if="item.children && item.children.length > 0"
            :index="item.path || String(item.id)"
            popper-class="aside-menu-popup"
          >
            <template #title>
              <el-icon><component :is="getIcon(item.icon)" /></el-icon>
              <span>{{ item.name }}</span>
            </template>
            <template v-for="child in item.children" :key="child.id">
              <el-sub-menu
                v-if="child.children && child.children.length > 0"
                :index="child.path || String(child.id)"
                popper-class="aside-menu-popup"
              >
                <template #title>
                  <el-icon><component :is="getIcon(child.icon)" /></el-icon>
                  <span>{{ child.name }}</span>
                </template>
                <el-menu-item
                  v-for="sub in child.children"
                  :key="sub.id"
                  :index="sub.path"
                >
                  <el-icon><component :is="getIcon(sub.icon)" /></el-icon>
                  <template #title>{{ sub.name }}</template>
                </el-menu-item>
              </el-sub-menu>
              <el-menu-item v-else :index="child.path">
                <el-icon><component :is="getIcon(child.icon)" /></el-icon>
                <template #title>{{ child.name }}</template>
              </el-menu-item>
            </template>
          </el-sub-menu>
          <!-- 无子菜单 → el-menu-item -->
          <el-menu-item v-else :index="item.path">
            <el-icon><component :is="getIcon(item.icon)" /></el-icon>
            <template #title>{{ item.name }}</template>
          </el-menu-item>
        </template>
      </el-menu>
    </el-aside>

    <!-- 右侧 -->
    <el-container>
      <!-- 顶栏 -->
      <el-header class="layout-header">
        <div class="header-left">
          <el-button
            v-if="isMobile"
            class="menu-toggle"
            text
            :icon="Menu"
            aria-label="打开菜单"
            :aria-expanded="drawerOpen"
            @click="drawerOpen = !drawerOpen"
          />
        </div>
        <div class="header-right">
          <!-- 通知铃铛 -->
          <el-popover placement="bottom" :width="200" trigger="hover" :show-after="200">
            <template #reference>
              <el-badge is-dot :hidden="!unreadCount" class="notification-bell">
                <el-button :icon="Bell" circle @click="router.push('/notification/list')" />
              </el-badge>
            </template>
            <div style="font-size: 13px; line-height: 1.8">
              <div v-if="unreadCount === 0" style="color: #909399">暂无未读消息</div>
              <template v-else>
                <div>📢 未读通知：<strong>{{ unreadDetail.notice }}</strong> 条</div>
                <div>📣 未读公告：<strong>{{ unreadDetail.announcement }}</strong> 条</div>
              </template>
            </div>
          </el-popover>
          <el-dropdown trigger="click">
            <span class="header-user">
              <el-avatar :size="32" icon="UserFilled" />
              <span class="header-name">{{ userStore.realName || userStore.username }}</span>
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item @click="router.push('/profile')">
                  <el-icon><Avatar /></el-icon> 个人中心
                </el-dropdown-item>
                <el-dropdown-item divided @click="handleLogout">
                  <el-icon><SwitchButton /></el-icon> 退出登录
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </el-header>

      <!-- 内容区 -->
      <el-main class="layout-main">
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>

<style scoped>
.layout-container {
  height: 100vh;
}

.layout-aside {
  background-color: #304156;
  overflow-y: auto;
  overflow-x: hidden;
  transition: width 0.3s;
}

.aside-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 16px;
  color: #fff;
  white-space: nowrap;
}

.aside-title {
  font-size: 16px;
  font-weight: 600;
}

.el-menu {
  border-right: none;
}

.layout-header {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  background: #fff;
  border-bottom: 1px solid #e4e7ed;
  padding: 0 20px;
  height: 56px;
}

.header-right {
  display: flex;
  align-items: center;
  gap: 12px;
}

.header-left {
  display: flex;
  align-items: center;
}

.notification-bell {
  margin-right: 4px;
}

.header-user {
  display: flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
}

.header-name {
  font-size: 14px;
  color: #303133;
  max-width: 160px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.layout-main {
  background: #f0f2f5;
  min-height: 0;
}

/* ---- `97` 侧栏选中态：白字 + 深一档底色 + 左侧 3px 蓝条 ---- */
/* 原 `active-text-color="#409eff"` 蓝字配 #304156 深底 ≈2:1，几乎读不出来 */

.layout-aside :deep(.el-menu-item),
.layout-aside :deep(.el-sub-menu__title) {
  position: relative;
}

.layout-aside :deep(.el-menu-item.is-active) {
  background-color: #263445;
  color: #fff;
  font-weight: 600;
}

.layout-aside :deep(.el-menu-item.is-active::before) {
  content: '';
  position: absolute;
  left: 0;
  top: 0;
  bottom: 0;
  width: 3px;
  background-color: #409eff;
}

.layout-aside :deep(.el-menu-item:not(.is-active):hover),
.layout-aside :deep(.el-sub-menu__title:hover) {
  background-color: #2b3a4d;
  color: #fff;
}

/* 子项选中时一级分组标题也转白：折叠成 64px 只剩图标时能判断当前在哪个分组 */
.layout-aside :deep(.el-sub-menu.is-active > .el-sub-menu__title) {
  color: #fff;
}

/* 手机档：侧栏改成抽屉，桌面（≥768）行为不变 */
@media (max-width: 767px) {
  .layout-container {
    height: 100dvh;
  }

  .layout-aside {
    position: fixed;
    top: 0;
    left: 0;
    bottom: 0;
    z-index: 2001;
    width: 220px !important;
    transform: translateX(-100%);
    transition: transform 0.25s ease;
    box-shadow: 0 0 24px rgba(0, 0, 0, 0.35);
  }

  .layout-aside.is-open {
    transform: translateX(0);
  }

  .drawer-mask {
    position: fixed;
    inset: 0;
    z-index: 2000;
    background: rgba(0, 0, 0, 0.45);
  }

  .layout-header {
    justify-content: space-between;
    padding: 0 12px;
  }

  .menu-toggle {
    width: 44px;
    height: 44px;
  }

  :deep(.el-menu-item),
  :deep(.el-sub-menu__title) {
    height: 44px;
    line-height: 44px;
  }
}
</style>

<!--
  `97`：折叠态的下级菜单是 teleport 到 body 的弹出层，scoped 样式够不到，
  所以用 `popper-class="aside-menu-popup"` 收口，颜色与侧栏内保持一致。
-->
<style>
.aside-menu-popup .el-menu--popup {
  background-color: #304156;
}

.aside-menu-popup .el-menu-item {
  position: relative;
  color: #bfcbd9;
  background-color: #304156;
}

.aside-menu-popup .el-menu-item:not(.is-active):hover {
  background-color: #2b3a4d;
  color: #fff;
}

.aside-menu-popup .el-menu-item.is-active {
  background-color: #263445;
  color: #fff;
  font-weight: 600;
}

.aside-menu-popup .el-menu-item.is-active::before {
  content: '';
  position: absolute;
  left: 0;
  top: 0;
  bottom: 0;
  width: 3px;
  background-color: #409eff;
}
</style>
