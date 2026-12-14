<script setup>
import { ref, computed, onMounted, onUnmounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Edit, Delete, Remove, RefreshRight, User, ArrowRight } from '@element-plus/icons-vue'
import { useDialog } from '@/composables/useDialog'
import { getRoleList, getRoleById, createRole, updateRole, disableRole, restoreRole, deleteRole, assignRoleUsers, getRoleUsers } from '@/api/system/role'
import { getMenuTree } from '@/api/system/menu'
import { getEmployeeList } from '@/api/system/employee'
import {
  employeeLabel, userIdsOf, selectedLabelMap, searchOptions, tagLabel,
  assignConfirmText, USER_SEARCH_LIMIT, USER_SEARCH_HINT, NO_USER_TEXT,
} from '@/utils/roleUsers'

// —— 表格 ——
const tableData = ref([])
const loading = ref(false)
async function fetchList() {
  loading.value = true
  try {
    const res = await getRoleList()
    tableData.value = res.data || []
  } catch { /* handled */ } finally { loading.value = false }
}

// —— 菜单树 ——
const menuTree = ref([])

function buildMenuTree(flatList, parentId = null) {
  return flatList
    .filter((m) => (m.parentId || null) === parentId && m.visible !== 0)
    .sort((a, b) => (a.sortOrder || 0) - (b.sortOrder || 0))
    .map((m) => ({ ...m, children: buildMenuTree(flatList, m.id) }))
}

// 单子目录扁平化：directory 下只有 1 个可见 menu → 提升为单个勾选节点（与导航栏一致）
function flattenSingle(items) {
  return items.flatMap((item) => {
    const visibleChildren = (item.children || []).filter((c) => c.type === 'menu')
    if (item.type === 'directory' && visibleChildren.length === 1) {
      return [{
        ...visibleChildren[0],
        id: item.id,          // 用目录 id 保证回显
        name: item.name,       // 用目录名
        children: [],
      }]
    }
    if (item.children?.length) {
      return [{ ...item, children: flattenSingle(item.children) }]
    }
    return [item]
  })
}

async function fetchMenuTree() {
  try {
    const res = await getMenuTree()
    const tree = buildMenuTree(res.data || [])
    menuTree.value = flattenSingle(tree)
  } catch { /* ignore */ }
}

// —— 弹窗 ——
const dialog = useDialog({ name: '', description: '', menuIds: [], scope: 1 })

const editCode = ref('')
async function openEdit(id) {
  const res = await getRoleById(id)
  editCode.value = res.data.code
  dialog.open('edit', { ...res.data, menuIds: res.data.menuIds || [], id })
}

async function handleSubmit() {
  if (!await dialog.validate()) return
  dialog.loading.value = true
  try {
    const f = dialog.form
    const payload = { name: f.name, description: f.description, menuIds: f.menuIds, scope: f.scope }
    if (dialog.isEdit.value) {
      await updateRole(dialog.editId.value, payload)
    } else {
      await createRole(payload)
    }
    ElMessage.success(dialog.isEdit.value ? '更新成功' : '创建成功')
    dialog.close()
    fetchList()
  } catch { /* handled */ } finally {
    dialog.loading.value = false
  }
}

// —— 展开行：该角色的员工（按角色 id 缓存，避免反复请求）——
const roleTable = ref()
const expandedKeys = ref([])
const roleUsersCache = ref({})       // roleId -> EmployeeVO[]
const roleUsersLoading = ref({})     // roleId -> boolean
const roleUsersError = ref({})       // roleId -> boolean

async function loadRoleUsers(roleId, { force = false } = {}) {
  if (!force && roleUsersCache.value[roleId]) return
  roleUsersLoading.value = { ...roleUsersLoading.value, [roleId]: true }
  roleUsersError.value = { ...roleUsersError.value, [roleId]: false }
  try {
    const res = await getRoleUsers(roleId)
    roleUsersCache.value = { ...roleUsersCache.value, [roleId]: res?.data?.records || [] }
  } catch {
    roleUsersError.value = { ...roleUsersError.value, [roleId]: true }
  } finally {
    roleUsersLoading.value = { ...roleUsersLoading.value, [roleId]: false }
  }
}

function onExpandChange(row, expandedRows) {
  expandedKeys.value = (expandedRows || []).map((r) => r.id)
  if (expandedKeys.value.includes(row.id)) loadRoleUsers(row.id)
}

function toggleExpand(row) {
  roleTable.value?.toggleRowExpansion(row)
}

function usersOf(roleId) {
  return roleUsersCache.value[roleId] || []
}

// —— 分配用户（远程搜索多选，全量覆盖）——
const userDialogVisible = ref(false)
const userDialogRoleId = ref('')
const userDialogRoleName = ref('')
const userDialogOriginCount = ref(0)
const userDialogLoading = ref(false)
const userDialogSubmitLoading = ref(false)
const searchResults = ref([])        // 当前关键字命中的员工（最多 USER_SEARCH_LIMIT 条）
const selectedUserIds = ref([])
const selectedLabels = ref({})       // userId -> 姓名（工号），已选 tag 的文案兜底
const userSearchLoading = ref(false)
let searchSeq = 0

const userSelectOptions = computed(() => searchOptions(searchResults.value))

// 选中/取消时把文案记进 selectedLabels：之后搜索结果被换掉，tag 也不会退化成 userId
function onUsersChange(ids) {
  const labelById = new Map(userSelectOptions.value.map((o) => [o.id, o.label]))
  const next = {}
  for (const id of ids || []) {
    const key = String(id)
    next[key] = selectedLabels.value[key] || tagLabel(labelById.get(key)) || key
  }
  selectedLabels.value = next
}

async function searchUsers(keyword) {
  const kw = (keyword || '').trim()
  const seq = ++searchSeq
  userSearchLoading.value = true
  try {
    const params = { page: 1, pageSize: USER_SEARCH_LIMIT }
    if (kw) params.keyword = kw
    const res = await getEmployeeList(params)
    if (seq !== searchSeq) return                    // 后到的旧请求丢弃
    searchResults.value = res?.data?.records || []
  } catch {
    if (seq === searchSeq) searchResults.value = []
  } finally {
    if (seq === searchSeq) userSearchLoading.value = false
  }
}

async function openAssignUsers(id, name, originCount) {
  userDialogRoleId.value = id
  userDialogRoleName.value = name
  userDialogOriginCount.value = Number(originCount) || 0
  selectedUserIds.value = []
  selectedLabels.value = {}
  searchResults.value = []
  userDialogVisible.value = true
  userDialogLoading.value = true
  // 先回显该角色已有用户（不回显就会在「全量覆盖」语义下被误清空），再给一屏默认候选
  try {
    const res = await getRoleUsers(id)
    const records = res?.data?.records || []
    selectedUserIds.value = userIdsOf(records)
    selectedLabels.value = selectedLabelMap(records)
  } catch { /* 回显失败则保持空选，提交前还有覆盖确认兜住 */ } finally {
    userDialogLoading.value = false
  }
  searchUsers('')
}

async function handleAssignUsers() {
  try {
    await ElMessageBox.confirm(
      assignConfirmText(userDialogRoleName.value, selectedUserIds.value.length, userDialogOriginCount.value),
      '确认覆盖用户',
      { type: 'warning', confirmButtonText: '确定覆盖', cancelButtonText: '取消' },
    )
  } catch { return }                                 // 取消
  userDialogSubmitLoading.value = true
  try {
    await assignRoleUsers(userDialogRoleId.value, selectedUserIds.value)
    ElMessage.success('分配成功')
    userDialogVisible.value = false
    // 展开缓存与列表人数都要更新
    const id = userDialogRoleId.value
    const nextCache = { ...roleUsersCache.value }
    delete nextCache[id]                               // 缓存失效，展开时重新取
    roleUsersCache.value = nextCache
    await fetchList()
    if (expandedKeys.value.includes(id)) loadRoleUsers(id, { force: true })
  } catch { /* handled */ } finally {
    userDialogSubmitLoading.value = false
  }
}

async function handleDisable(id, name) {
  try {
    await ElMessageBox.confirm(`停用后「${name}」将不在角色选择列表中显示，可随时恢复。确定停用？`, '提示', { type: 'warning' })
    await disableRole(id)
    ElMessage.success('已停用')
    fetchList()
  } catch { /* cancel */ }
}

async function handleRestore(id, name) {
  try {
    await ElMessageBox.confirm(`确定恢复「${name}」吗？`, '提示', { type: 'info' })
    await restoreRole(id)
    ElMessage.success('已恢复')
    fetchList()
  } catch { /* cancel */ }
}

async function handleDelete(id, name) {
  try {
    await ElMessageBox.confirm(`删除后「${name}」不可恢复，30 天后自动清除。确定删除？`, '提示', { type: 'error' })
    await deleteRole(id)
    ElMessage.success('已删除')
    fetchList()
  } catch { /* cancel */ }
}

// 手机档弹窗按视口收窄（固定 500/560px 在 375 下会溢出）
const narrowMq = window.matchMedia('(max-width: 767px)')
const isNarrow = ref(narrowMq.matches)
function onNarrowChange(e) { isNarrow.value = e.matches }
const assignDialogWidth = computed(() => (isNarrow.value ? '94%' : '520px'))
const editDialogWidth = computed(() => (isNarrow.value ? '94%' : '560px'))

onMounted(() => {
  narrowMq.addEventListener('change', onNarrowChange)
  fetchList()
  fetchMenuTree()
})
onUnmounted(() => narrowMq.removeEventListener('change', onNarrowChange))
</script>

<template>
  <div class="page-fill">
    <el-card>
      <template #header>
        <div class="card-header">
          <span>角色列表</span>
          <el-button type="primary" :icon="Plus" v-permission="'role:list'" @click="() => { editCode = ''; dialog.open('add') }">新增角色</el-button>
        </div>
      </template>

      <el-table
        ref="roleTable"
        :data="tableData"
        v-loading="loading"
        row-key="id"
        stripe
        height="100%"
        :expand-row-keys="expandedKeys"
        @expand-change="onExpandChange"
      >
        <el-table-column type="expand">
          <template #default="{ row }">
            <div class="role-users-panel" v-loading="roleUsersLoading[row.id]">
              <div v-if="roleUsersError[row.id]" class="role-users-empty">
                用户加载失败
                <el-button type="primary" link @click="loadRoleUsers(row.id, { force: true })">点击重试</el-button>
              </div>
              <div v-else-if="roleUsersCache[row.id] && !usersOf(row.id).length" class="role-users-empty">
                {{ NO_USER_TEXT }}
              </div>
              <template v-else>
                <div v-if="usersOf(row.id).length" class="role-users-count">
                  共 {{ usersOf(row.id).length }} 人
                </div>
                <ul class="role-users-list">
                  <li v-for="u in usersOf(row.id)" :key="u.userId || u.id" class="role-user-item">
                    <span class="role-user-name">{{ employeeLabel(u) }}</span>
                    <span class="role-user-meta">
                      {{ u.departmentName || '—' }}<template v-if="u.position"> · {{ u.position }}</template>
                      <el-tag v-if="u.status === 0" size="small" type="warning" class="role-user-tag">停用</el-tag>
                    </span>
                  </li>
                </ul>
              </template>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="name" label="角色名称" width="160" />
        <el-table-column prop="description" label="描述" min-width="200" />
        <el-table-column label="关联用户数" width="120">
          <template #default="{ row }">
            <el-button link type="primary" class="count-btn" @click="toggleExpand(row)">
              {{ row.userCount }}
              <el-icon class="count-arrow"><ArrowRight /></el-icon>
            </el-button>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="80">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : 'warning'" size="small">
              {{ row.status === 1 ? '正常' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="340" fixed="right">
          <template #default="{ row }">
            <template v-if="row.status === 1">
              <el-button type="primary" link :icon="Edit" v-permission="'role:list'" @click="openEdit(row.id)">编辑</el-button>
              <el-button type="primary" link :icon="User" v-permission="'role:list'" @click="openAssignUsers(row.id, row.name, row.userCount)">分配用户</el-button>
              <el-button type="warning" link :icon="Remove" v-permission="'role:list'" @click="handleDisable(row.id, row.name)">停用</el-button>
            </template>
            <template v-else>
              <el-button type="success" link :icon="RefreshRight" v-permission="'role:list'" @click="handleRestore(row.id, row.name)">恢复</el-button>
            </template>
            <el-button type="danger" link :icon="Delete" v-permission="'role:list'" @click="handleDelete(row.id, row.name)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 新增/编辑弹窗 -->
    <el-dialog v-model="dialog.visible.value" :title="dialog.title.value" :width="editDialogWidth" :close-on-click-modal="false">
      <!-- 编码只读显示 -->
      <el-form-item v-if="dialog.isEdit.value" label="角色编码" label-width="80px">
        <el-input :model-value="editCode" disabled />
      </el-form-item>
      <el-form ref="dialog.formRef" :model="dialog.form" label-width="80px">
        <el-form-item label="角色名称" prop="name" :rules="[{ required: true, message: '请输入角色名称', trigger: 'blur' }]">
          <el-input v-model="dialog.form.name" />
        </el-form-item>
        <el-form-item label="描述">
          <el-input v-model="dialog.form.description" type="textarea" />
        </el-form-item>
        <el-form-item label="权限范围" prop="scope">
          <el-select v-model="dialog.form.scope" style="width: 100%">
            <el-option :value="1" label="仅个人" />
            <el-option :value="2" label="管辖内" />
            <el-option :value="3" label="整个公司" />
          </el-select>
        </el-form-item>
        <el-form-item label="菜单权限">
          <el-tree
            v-if="dialog.visible.value"
            :data="menuTree"
            :props="{ label: 'name', children: 'children' }"
            show-checkbox node-key="id"
            :default-checked-keys="dialog.form.menuIds"
            @check="(_, { checkedKeys }) => dialog.form.menuIds = checkedKeys"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog.close">取消</el-button>
        <el-button type="primary" :loading="dialog.loading.value" @click="handleSubmit">确定</el-button>
      </template>
    </el-dialog>

    <!-- 分配用户弹窗：远程搜索多选 + 全量覆盖 -->
    <el-dialog v-model="userDialogVisible" :title="`分配用户 — ${userDialogRoleName}`" :width="assignDialogWidth" :close-on-click-modal="false">
      <div class="assign-tip">搜索姓名或工号添加；提交会以当前已选为全量结果，未选中的用户将被移出。</div>
      <el-select
        v-model="selectedUserIds"
        multiple filterable remote reserve-keyword clearable
        :remote-method="searchUsers"
        :loading="userSearchLoading"
        :disabled="userDialogLoading"
        placeholder="输入姓名或工号搜索"
        class="assign-select"
        @change="onUsersChange"
      >
        <el-option v-for="u in userSelectOptions" :key="u.id" :label="u.label" :value="u.id" />
        <template #label="{ value, label }">{{ selectedLabels[value] || label }}</template>
        <template #footer>
          <div class="assign-select-hint">{{ USER_SEARCH_HINT }}</div>
        </template>
      </el-select>
      <div class="assign-summary">
        已选 <strong>{{ selectedUserIds.length }}</strong> 人（原 {{ userDialogOriginCount }} 人）
        <span v-if="userDialogLoading" class="assign-muted">正在读取原有用户…</span>
      </div>
      <template #footer>
        <el-button :disabled="userDialogSubmitLoading" @click="userDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="userDialogSubmitLoading" @click="handleAssignUsers">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.count-btn {
  font-variant-numeric: tabular-nums;
}
.count-arrow {
  margin-left: 2px;
  font-size: 12px;
  color: #909399;
}

.role-users-panel {
  padding: 4px 16px 8px 48px;
  background: #fafbfc;
}
.role-users-count {
  font-size: 12px;
  color: #909399;
  margin-bottom: 6px;
}
.role-users-list {
  margin: 0;
  padding: 0;
  list-style: none;
}
.role-user-item {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 4px 10px;
  padding: 3px 0;
  font-size: 13px;
  color: #303133;
}
.role-user-name {
  font-weight: 500;
  word-break: break-word;
}
.role-user-meta {
  color: #909399;
  font-size: 12px;
  word-break: break-word;
}
.role-user-tag {
  margin-left: 6px;
}
.role-users-empty {
  font-size: 13px;
  color: #909399;
  padding: 4px 0;
}

.assign-tip {
  font-size: 12px;
  color: #909399;
  line-height: 1.5;
  margin-bottom: 10px;
}
.assign-select {
  width: 100%;
}
.assign-select-hint {
  font-size: 12px;
  color: #909399;
  padding: 6px 12px;
  border-top: 1px solid #f0f2f5;
}
.assign-summary {
  margin-top: 12px;
  font-size: 13px;
  color: #606266;
}
.assign-muted {
  margin-left: 8px;
  font-size: 12px;
  color: #909399;
}

@media (max-width: 767px) {
  .role-users-panel {
    padding: 4px 8px 8px;
  }
  .role-user-item {
    font-size: 13px;
  }
}
</style>
