<script setup>
import { ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import ProTable from '@/components/ProTable.vue'
import { useTable } from '@/composables/useTable'
import { useDialog } from '@/composables/useDialog'
import {
  getEmployeeList, getEmployeeRoleOptions, getEmployeeById,
  createEmployee, updateEmployee, deleteEmployee,
} from '@/api/system/employee'
import { getDepartmentTree } from '@/api/system/department'
import { getRoleList } from '@/api/system/role'
import { EMPLOYEE_RELATION_OPTIONS } from '@/utils/employeeFilters'
import { useUserStore } from '@/stores/user'

// —— 选项数据 ——
const userStore = useUserStore()
const canListRoles = computed(() => userStore.hasPermission('role:list'))
const deptOptions = ref([])
const roleOptions = ref([])
const filterRoleOptions = ref([])
const employeeOptions = ref([])

function flattenDeptTree(tree, prefix = '') {
  const result = []
  for (const node of tree) {
    result.push({ id: node.id, name: prefix + node.name })
    if (node.children?.length) result.push(...flattenDeptTree(node.children, prefix + '　'))
  }
  return result
}

// —— 列表 ——
const { data, loading, pagination, searchForm, fetch, search, reset, handleSizeChange, handlePageChange } =
  useTable(getEmployeeList, { defaultSearch: { keyword: '', departmentId: '', roleId: '', relation: '' } })

// —— 弹窗 ——
const formDefaults = {
  realName: '', departmentId: '', roleIds: [], roleNames: [], superiorId: '',
  gender: undefined, phone: '', email: '', position: '',
}
const dialog = useDialog(formDefaults)

const formRules = computed(() => ({
  realName: [{ required: true, message: '请输入姓名', trigger: 'blur' }],
  departmentId: [{ required: true, message: '请选择部门', trigger: 'change' }],
  ...(canListRoles.value
    ? { roleIds: [{ required: true, message: '请选择角色', trigger: 'change' }] }
    : {}),
  gender: [{ required: true, message: '请选择性别', trigger: 'change' }],
}))

// —— 操作 ——
async function openEdit(row) {
  const res = await getEmployeeById(row.id)
  // 详情接口只回 roleIds，不回 roleNames；无角色权限时用列表行里的角色名做只读展示
  dialog.open('edit', { ...res.data, id: row.id, roleNames: row.roleNames || [] })
}

async function handleSubmit() {
  if (!await dialog.validate()) return
  dialog.loading.value = true
  try {
    const f = dialog.form
    const payload = {
      realName: f.realName, departmentId: f.departmentId,
      // 无 role:list 时不传 roleIds：后端 roleIds=[] 会把已有角色清空
      ...(canListRoles.value ? { roleIds: f.roleIds } : {}),
      superiorId: f.superiorId || undefined,
      gender: f.gender,
      phone: f.phone || undefined, email: f.email || undefined,
      position: f.position || undefined,
    }
    if (dialog.isEdit.value) {
      await updateEmployee(dialog.editId.value, payload)
    } else {
      await createEmployee(payload)
    }
    ElMessage.success(dialog.isEdit.value ? '更新成功' : '创建成功')
    dialog.close()
    fetch()
  } catch { /* handled */ } finally {
    dialog.loading.value = false
  }
}

async function handleDelete(row) {
  try {
    await ElMessageBox.confirm(
      `确定要将「${row.realName}」设为离职状态吗？`, '提示', { type: 'warning' },
    )
    await deleteEmployee(row.id)
    ElMessage.success('操作成功')
    fetch()
  } catch { /* cancel or error */ }
}

// —— 列配置 ——
const columns = [
  { prop: 'employeeNo', label: '工号', width: 110 },
  { prop: 'realName', label: '姓名', width: 100 },
  { prop: 'superiorName', label: '直属上级', width: 100 },
  { prop: 'departmentName', label: '部门', minWidth: 120 },
  { prop: 'position', label: '岗位', minWidth: 120 },
  { label: '角色', width: 160, slot: 'roles' },
  { prop: 'phone', label: '手机号', width: 130 },
  { label: '状态', width: 80, slot: 'status' },
]

async function fetchOptions() {
  const [deptRes, roleRes, filterRoleRes, empRes] = await Promise.all([
    getDepartmentTree().catch(() => ({ data: [] })),
    canListRoles.value ? getRoleList().catch(() => ({ data: [] })) : Promise.resolve({ data: [] }),
    getEmployeeRoleOptions().catch(() => ({ data: [] })),
    getEmployeeList({ page: 1, pageSize: 999, status: 1 }).catch(() => ({ data: { records: [] } })),
  ])
  deptOptions.value = flattenDeptTree(deptRes.data)
  roleOptions.value = (roleRes.data || []).map((r) => ({ id: r.id, name: r.name }))
  filterRoleOptions.value = (filterRoleRes.data || []).map((r) => ({ id: r.id, name: r.name }))
  employeeOptions.value = (empRes.data?.records || []).map((e) => ({ id: e.id, employeeNo: e.employeeNo, realName: e.realName }))
}

onMounted(fetchOptions)
</script>

<template>
  <ProTable
    title="员工列表"
    :columns="columns"
    :data="data"
    :loading="loading"
    :pagination="pagination"
    :dialog-visible="dialog.visible.value"
    :dialog-title="dialog.title.value"
    :dialog-loading="dialog.loading.value"
    add-permission="employee:list"
    edit-permission="employee:list"
    delete-permission="employee:list"
    @search="search"
    @reset="reset"
    @size-change="handleSizeChange"
    @page-change="handlePageChange"
    @add="dialog.open('add')"
    @edit="openEdit"
    @delete="handleDelete"
    @dialog-submit="handleSubmit"
    @dialog-cancel="dialog.close"
  >
    <!-- 搜索表单 -->
    <template #search-form>
      <el-form-item label="关键词">
        <el-input v-model="searchForm.keyword" placeholder="姓名/工号" clearable />
      </el-form-item>
      <el-form-item label="部门">
        <el-select v-model="searchForm.departmentId" placeholder="全部" clearable style="width: 180px">
          <el-option v-for="d in deptOptions" :key="d.id" :label="d.name" :value="d.id" />
        </el-select>
      </el-form-item>
      <el-form-item label="角色">
        <el-select
          v-model="searchForm.roleId"
          placeholder="全部"
          clearable
          style="width: 180px"
          @change="search"
        >
          <el-option v-for="r in filterRoleOptions" :key="r.id" :label="r.name" :value="r.id" />
        </el-select>
      </el-form-item>
      <el-form-item label="关系">
        <el-select
          v-model="searchForm.relation"
          placeholder="全部"
          clearable
          style="width: 180px"
          @change="search"
        >
          <el-option
            v-for="option in EMPLOYEE_RELATION_OPTIONS"
            :key="option.value"
            :label="option.label"
            :value="option.value"
          />
        </el-select>
      </el-form-item>
    </template>

    <!-- 表格自定义列 -->
    <template #roles="{ row }">
      <span v-if="!row.roleNames?.length" style="color: #999">-</span>
      <el-tag v-for="name in row.roleNames" :key="name" size="small" style="margin-right: 4px">{{ name }}</el-tag>
    </template>
    <template #status="{ row }">
      <el-tag :type="row.status === 1 ? 'success' : 'danger'" size="small">
        {{ row.status === 1 ? '在职' : '离职' }}
      </el-tag>
    </template>

    <!-- 弹窗内容 -->
    <template #dialog-content>
      <el-form ref="dialog.formRef" :model="dialog.form" :rules="formRules" label-width="80px">
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="姓名" prop="realName">
              <el-input v-model="dialog.form.realName" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="手机号">
              <el-input v-model="dialog.form.phone" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="部门" prop="departmentId">
          <el-select v-model="dialog.form.departmentId" style="width: 100%">
            <el-option v-for="d in deptOptions" :key="d.id" :label="d.name" :value="d.id" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="canListRoles" label="角色" prop="roleIds">
          <el-select v-model="dialog.form.roleIds" multiple style="width: 100%">
            <el-option v-for="r in roleOptions" :key="r.id" :label="r.name" :value="r.id" />
          </el-select>
        </el-form-item>
        <el-form-item v-else label="角色">
          <div style="line-height: 1.6">
            <div v-if="dialog.form.roleNames?.length">{{ dialog.form.roleNames.join('、') }}</div>
            <div v-else style="color: #999">-</div>
            <div style="color: #999; font-size: 12px">无角色查看/分配权限</div>
          </div>
        </el-form-item>
        <el-form-item label="直属上级">
          <el-select v-model="dialog.form.superiorId" clearable filterable style="width: 100%" placeholder="请选择（可为空）">
            <el-option
              v-for="e in employeeOptions"
              :key="e.id"
              :label="`${e.realName} (${e.employeeNo})`"
              :value="e.id"
            />
          </el-select>
        </el-form-item>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="性别">
              <el-select v-model="dialog.form.gender" style="width: 100%">
                <el-option :value="1" label="男" />
                <el-option :value="0" label="女" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="邮箱">
              <el-input v-model="dialog.form.email" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="岗位">
              <el-input v-model="dialog.form.position" />
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>
    </template>
  </ProTable>
</template>
