<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Edit, Delete, Remove, RefreshRight, User } from '@element-plus/icons-vue'
import { useDialog } from '@/composables/useDialog'
import { getRoleList, getRoleById, createRole, updateRole, disableRole, restoreRole, deleteRole, assignRoleUsers } from '@/api/system/role'
import { getMenuTree } from '@/api/system/menu'
import { getEmployeeList } from '@/api/system/employee'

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

// —— 分配用户 ——
const userDialogVisible = ref(false)
const userDialogRoleId = ref('')
const userDialogRoleName = ref('')
const userOptions = ref([])
const selectedUserIds = ref([])

async function openAssignUsers(id, name) {
  userDialogRoleId.value = id
  userDialogRoleName.value = name
  selectedUserIds.value = []
  try {
    const res = await getEmployeeList({ page: 1, size: 200 })
    userOptions.value = (res.data?.records || []).map((e) => ({
      id: e.id, name: `${e.realName} (${e.employeeNo})`,
    }))
  } catch { /* ignore */ }
  userDialogVisible.value = true
}

async function handleAssignUsers() {
  try {
    await assignRoleUsers(userDialogRoleId.value, selectedUserIds.value)
    ElMessage.success('分配成功')
    userDialogVisible.value = false
    fetchList()
  } catch { /* handled */ }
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

onMounted(() => {
  fetchList()
  fetchMenuTree()
})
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

      <el-table :data="tableData" v-loading="loading" stripe height="100%">
        <el-table-column prop="name" label="角色名称" width="160" />
        <el-table-column prop="description" label="描述" min-width="200" />
        <el-table-column prop="userCount" label="关联用户数" width="100" />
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
              <el-button type="primary" link :icon="User" v-permission="'role:list'" @click="openAssignUsers(row.id, row.name)">分配用户</el-button>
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
    <el-dialog v-model="dialog.visible.value" :title="dialog.title.value" width="560px" :close-on-click-modal="false">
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

    <!-- 分配用户弹窗 -->
    <el-dialog v-model="userDialogVisible" :title="`分配用户 — ${userDialogRoleName}`" width="500px">
      <el-select v-model="selectedUserIds" multiple style="width: 100%" placeholder="请选择用户">
        <el-option v-for="u in userOptions" :key="u.id" :label="u.name" :value="u.id" />
      </el-select>
      <template #footer>
        <el-button @click="userDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="handleAssignUsers">确定</el-button>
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
</style>
