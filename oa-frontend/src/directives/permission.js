import { useUserStore } from '@/stores/user'

export default {
  mounted(el, binding) {
    checkPermission(el, binding)
  },
  updated(el, binding) {
    checkPermission(el, binding)
  },
}

function checkPermission(el, binding) {
  const { value } = binding
  if (!value) return

  const userStore = useUserStore()

  let hasAccess = false

  if (Array.isArray(value)) {
    // 数组：任一匹配即可
    hasAccess = value.some((p) => userStore.permissions.includes(p))
  } else if (typeof value === 'object' && value.all) {
    // { all: [...] }：必须全部拥有
    hasAccess = value.all.every((p) => userStore.permissions.includes(p))
  } else if (typeof value === 'string') {
    // 字符串：精确匹配
    hasAccess = userStore.permissions.includes(value)
  }

  if (!hasAccess) {
    // 隐藏而非移除 DOM：避免干扰 Vue 渲染期间的虚拟 DOM 协调
    // 面试叙事：前端隐藏不是安全边界，后端 @RequirePermission 才是真正的防线
    el.style.display = 'none'
  }
}
