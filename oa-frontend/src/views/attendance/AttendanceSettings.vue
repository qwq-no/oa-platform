<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Edit, Delete, Remove, RefreshRight } from '@element-plus/icons-vue'
import { useDialog } from '@/composables/useDialog'
import { getTimeConfigs, createTimeConfig, updateTimeConfig, disableTimeConfig, restoreTimeConfig, deleteTimeConfig } from '@/api/business/attendance'

// —— 表格 ——
const tableData = ref([])
const loading = ref(false)
async function fetchList() {
  loading.value = true
  try {
    const res = await getTimeConfigs()
    tableData.value = res.data || []
  } catch { /* handled */ } finally { loading.value = false }
}

// —— 弹窗 ——
const dialog = useDialog({
  label: '', type: 'check_in', startTime: '', endTime: '', sortOrder: 1,
})

async function openEdit(id) {
  const item = tableData.value.find((r) => r.id === id)
  if (!item) return
  dialog.open('edit', item)
}

async function handleSubmit() {
  if (!await dialog.validate()) return
  dialog.loading.value = true
  try {
    const f = dialog.form
    const payload = {
      label: f.label, type: f.type,
      startTime: f.startTime, endTime: f.endTime,
      sortOrder: f.sortOrder,
    }
    if (dialog.isEdit.value) {
      await updateTimeConfig(dialog.editId.value, payload)
    } else {
      await createTimeConfig(payload)
    }
    ElMessage.success(dialog.isEdit.value ? '更新成功' : '创建成功')
    dialog.close()
    fetchList()
  } catch { /* handled */ } finally {
    dialog.loading.value = false
  }
}

async function handleDisable(id, label) {
  try {
    await ElMessageBox.confirm(`停用后「${label}」将不在签到窗口列表中显示，可随时恢复。确定停用？`, '提示', { type: 'warning' })
    await disableTimeConfig(id)
    ElMessage.success('已停用')
    fetchList()
  } catch { /* cancel */ }
}

async function handleRestore(id, label) {
  try {
    await ElMessageBox.confirm(`确定恢复「${label}」吗？`, '提示', { type: 'info' })
    await restoreTimeConfig(id)
    ElMessage.success('已恢复')
    fetchList()
  } catch { /* cancel */ }
}

async function handleDelete(id, label) {
  try {
    await ElMessageBox.confirm(`删除后「${label}」将不可恢复，30 天后自动清除。确定删除？`, '提示', { type: 'error' })
    await deleteTimeConfig(id)
    ElMessage.success('已删除')
    fetchList()
  } catch { /* cancel */ }
}

const typeMap = { check_in: '签到', check_out: '签退' }

onMounted(fetchList)
</script>

<template>
  <div class="page-fill">
    <el-card>
      <template #header>
        <div class="card-header">
          <span>考勤时间段</span>
          <el-button type="primary" :icon="Plus" v-permission="'attendance:config'" @click="dialog.open('add')">新增时段</el-button>
        </div>
      </template>

      <el-table :data="tableData" v-loading="loading" stripe height="100%">
        <el-table-column prop="label" label="标签" width="140" />
        <el-table-column label="类型" width="80">
          <template #default="{ row }">
            <el-tag :type="row.type === 'check_in' ? 'success' : 'warning'" size="small">
              {{ typeMap[row.type] || row.type }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="startTime" label="开始时间" width="120" />
        <el-table-column prop="endTime" label="结束时间" width="120" />
        <el-table-column prop="sortOrder" label="排序" width="60" />
        <el-table-column label="状态" width="80">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">
              {{ row.status === 1 ? '启用' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="260" fixed="right">
          <template #default="{ row }">
            <el-button type="primary" link :icon="Edit" v-permission="'attendance:config'" @click="openEdit(row.id)">编辑</el-button>
            <template v-if="row.status === 1">
              <el-button type="warning" link :icon="Remove" v-permission="'attendance:config'" @click="handleDisable(row.id, row.label)">停用</el-button>
            </template>
            <template v-else-if="row.status === 0">
              <el-button type="success" link :icon="RefreshRight" v-permission="'attendance:config'" @click="handleRestore(row.id, row.label)">恢复</el-button>
            </template>
            <el-button type="danger" link :icon="Delete" v-permission="'attendance:config'" @click="handleDelete(row.id, row.label)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 弹窗 -->
    <el-dialog v-model="dialog.visible.value" :title="dialog.title.value" width="480px" :close-on-click-modal="false">
      <el-form ref="dialog.formRef" :model="dialog.form" label-width="80px">
        <el-form-item label="标签" prop="label" :rules="[{ required: true, message: '请输入标签', trigger: 'blur' }]">
          <el-input v-model="dialog.form.label" placeholder="如 上午签到" />
        </el-form-item>
        <el-form-item label="类型" prop="type" :rules="[{ required: true, message: '请选择类型', trigger: 'change' }]">
          <el-select v-model="dialog.form.type" style="width: 100%">
            <el-option value="check_in" label="签到" />
            <el-option value="check_out" label="签退" />
          </el-select>
        </el-form-item>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="开始时间" prop="startTime" :rules="[{ required: true, message: '必填', trigger: 'blur' }]">
              <el-time-picker v-model="dialog.form.startTime" value-format="HH:mm" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="结束时间" prop="endTime" :rules="[{ required: true, message: '必填', trigger: 'blur' }]">
              <el-time-picker v-model="dialog.form.endTime" value-format="HH:mm" style="width: 100%" />
            </el-form-item>
          </el-col>
        </el-row>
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
</style>
