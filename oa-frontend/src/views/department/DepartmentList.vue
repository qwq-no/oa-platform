<script setup>
import { ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Edit, Delete, Remove, RefreshRight } from '@element-plus/icons-vue'
import { useDialog } from '@/composables/useDialog'
import { useUserStore } from '@/stores/user'
import { departmentRowClassName } from '@/utils/departmentHighlight'
import {
  getDepartmentTree, getDepartmentById, createDepartment, updateDepartment,
  deleteDepartment, disableDepartment, restoreDepartment,
} from '@/api/system/department'
import { getEmployeeList } from '@/api/system/employee'

const userStore = useUserStore()
const myDepartmentId = computed(() => userStore.departmentId || '')
function rowClassName({ row }) {
  return departmentRowClassName(row.id, myDepartmentId.value)
}

// —— 正常部门树 ——
const treeData = ref([])
const loading = ref(false)
const defaultExpandAll = ref(true)
async function fetchTree() {
  loading.value = true
  try {
    const res = await getDepartmentTree()
    treeData.value = res.data || []
  } catch { /* handled */ } finally { loading.value = false }
}

// —— 员工选项 ——
const employeeOptions = ref([])
async function fetchEmployees() {
  try {
    const res = await getEmployeeList({ page: 1, pageSize: 200 })
    employeeOptions.value = (res.data?.records || []).map((e) => ({
      id: e.id, name: `${e.realName} (${e.employeeNo})`,
    }))
  } catch { /* ignore */ }
}

// —— 弹窗 ——
const dialog = useDialog({ name: '', parentId: '', sortOrder: 1, managerId: '' })

async function openEdit(id) {
  const res = await getDepartmentById(id)
  dialog.open('edit', { ...res.data, id })
}

async function handleSubmit() {
  if (!await dialog.validate()) return
  dialog.loading.value = true
  try {
    const f = dialog.form
    const payload = {
      name: f.name,
      parentId: f.parentId || undefined,
      sortOrder: f.sortOrder,
      managerId: f.managerId || undefined,
    }
    if (dialog.isEdit.value) {
      await updateDepartment(dialog.editId.value, payload)
    } else {
      await createDepartment(payload)
    }
    ElMessage.success(dialog.isEdit.value ? '更新成功' : '创建成功')
    dialog.close()
    fetchTree()
  } catch { /* handled */ } finally {
    dialog.loading.value = false
  }
}

// —— 停用 / 恢复 / 删除 ——
async function handleDisable(id, name) {
  try {
    await ElMessageBox.confirm(
      `停用后「${name}」将不在列表中显示，可随时恢复。确定停用？`, '提示', { type: 'warning' },
    )
    await disableDepartment(id)
    ElMessage.success('已停用')
    fetchTree()
  } catch { /* cancel */ }
}

async function handleRestore(id, name) {
  try {
    await ElMessageBox.confirm(`确定恢复「${name}」吗？`, '提示', { type: 'info' })
    await restoreDepartment(id)
    ElMessage.success('已恢复')
    fetchTree()
  } catch { /* cancel */ }
}

async function handleDelete(id, name) {
  try {
    await ElMessageBox.confirm(
      `删除后「${name}」无法恢复，30 天后自动清除。确定删除？`, '提示', { type: 'error' },
    )
    await deleteDepartment(id)
    ElMessage.success('已删除（30 天后自动清除）')
    fetchTree()
  } catch { /* cancel */ }
}

onMounted(() => {
  fetchTree()
  fetchEmployees()
})
</script>

<template>
  <div class="page-fill">
    <!-- 正常部门 -->
    <el-card>
      <template #header>
        <div class="card-header">
          <span>部门列表</span>
          <el-button type="primary" :icon="Plus" v-permission="'department:list'" @click="dialog.open('add')">新增公司</el-button>
        </div>
      </template>

      <el-table
        class="department-table"
        :data="treeData" v-loading="loading" row-key="id"
        height="100%"
        :default-expand-all="defaultExpandAll"
        :tree-props="{ children: 'children' }" stripe
        :row-class-name="rowClassName"
      >
        <el-table-column prop="name" label="名称" min-width="180" />
        <el-table-column prop="sortOrder" label="排序" width="80" />
        <el-table-column prop="managerName" label="负责人" width="120">
          <template #default="{ row }">
            {{ row.managerName || '-' }}
          </template>
        </el-table-column>
        <el-table-column label="状态" width="80">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : 'warning'" size="small">
              {{ row.status === 1 ? '正常' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="300" fixed="right">
          <template #default="{ row }">
            <template v-if="row.status === 1">
              <el-button type="primary" link :icon="Plus" v-permission="'department:list'" @click="() => { dialog.open('add'); dialog.form.parentId = row.id }">子部门</el-button>
              <el-button type="primary" link :icon="Edit" v-permission="'department:list'" @click="openEdit(row.id)">编辑</el-button>
              <el-button type="warning" link :icon="Remove" v-permission="'department:list'" @click="handleDisable(row.id, row.name)">停用</el-button>
            </template>
            <template v-else>
              <el-button type="success" link :icon="RefreshRight" v-permission="'department:list'" @click="handleRestore(row.id, row.name)">恢复</el-button>
            </template>
            <el-button type="danger" link :icon="Delete" v-permission="'department:list'" @click="handleDelete(row.id, row.name)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 弹窗 -->
    <el-dialog v-model="dialog.visible.value" :title="dialog.title.value" width="500px" :close-on-click-modal="false">
      <el-form ref="dialog.formRef" :model="dialog.form" label-width="80px">
        <el-form-item label="名称" prop="name" :rules="[{ required: true, message: '请输入部门名称', trigger: 'blur' }]">
          <el-input v-model="dialog.form.name" />
        </el-form-item>
        <el-form-item label="上级部门">
          <el-tree-select
            v-model="dialog.form.parentId"
            :data="treeData"
            :props="{ label: 'name', value: 'id', children: 'children' }"
            check-strictly clearable placeholder="留空为顶级部门" style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="负责人">
          <el-select v-model="dialog.form.managerId" clearable style="width: 100%" placeholder="请选择负责人">
            <el-option v-for="e in employeeOptions" :key="e.id" :label="e.name" :value="e.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="dialog.form.sortOrder" :min="1" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog.close">取消</el-button>
        <el-button type="primary" :loading="dialog.loading.value" @click="handleSubmit">确定</el-button>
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

/* 我的部门整行浅绿：同时覆盖 stripe 隔行底色与 hover */
.department-table :deep(.el-table__body tr.my-dept-row > td.el-table__cell) {
  background-color: #f0f9eb !important;
}
.department-table :deep(.el-table__body tr.my-dept-row:hover > td.el-table__cell) {
  background-color: #d9f0dc !important;
}
</style>
