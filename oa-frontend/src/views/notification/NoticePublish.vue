<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { publishNotification } from '@/api/business/notification'
import { getSubordinates } from '@/api/system/employee'
import { getMyDepartmentTree } from '@/api/system/department'

const dialogLoading = ref(false)
const formRef = ref(null)

const form = reactive({ title: '', content: '' })

const rules = {
  title: [{ required: true, message: '请输入标题', trigger: 'blur' }],
  content: [{ required: true, message: '请输入内容', trigger: 'blur' }],
}

// 目标模式
const targetMode = ref('subordinates') // 'subordinates' | 'departments'

// 下属列表
const subordinates = ref([])
const selectedUserIds = ref([])

// 部门树
const departmentTree = ref([])
const selectedDeptIds = ref([])
const deptCheckStrictly = false

// 目标描述（展示用）
const targetInfo = computed(() => {
  if (targetMode.value === 'subordinates') {
    const names = subordinates.value
      .filter((s) => selectedUserIds.value.includes(s.userId))
      .map((s) => s.realName)
    if (names.length === 0) return ''
    return '下属: ' + names.join(', ')
  } else {
    const names = getDeptNames(selectedDeptIds.value, departmentTree.value)
    if (names.length === 0) return ''
    return '部门: ' + names.join(', ')
  }
})

function getDeptNames(ids, tree) {
  const result = []
  for (const node of tree) {
    if (ids.includes(node.id)) result.push(node.name)
    if (node.children?.length) result.push(...getDeptNames(ids, node.children))
  }
  return result
}

onMounted(async () => {
  const [subRes, deptRes] = await Promise.all([
    getSubordinates().catch(() => ({ data: [] })),
    getMyDepartmentTree().catch(() => ({ data: [] })),
  ])
  subordinates.value = subRes.data || []
  departmentTree.value = deptRes.data || []
})

// el-tree 的 node-key + check 的值与 check-strictly 相关
// check-strictly=false 时，勾选父节点会自动勾选子节点
function handleDeptCheck(checkedNode, checkedState) {
  selectedDeptIds.value = checkedState.checkedKeys
}

async function handlePublish() {
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return

  const isSubordinates = targetMode.value === 'subordinates'
  if (isSubordinates && selectedUserIds.value.length === 0) {
    ElMessage.warning('请选择至少一个接收人')
    return
  }
  if (!isSubordinates && selectedDeptIds.value.length === 0) {
    ElMessage.warning('请选择至少一个部门')
    return
  }

  dialogLoading.value = true
  try {
    const payload = {
      title: form.title,
      content: form.content,
      type: 'notice',
      targetType: 'specific',
      targetMode: targetMode.value,
      targetInfo: targetInfo.value,
    }
    if (isSubordinates) {
      payload.targetUserIds = [...selectedUserIds.value]
    } else {
      payload.targetDepartmentIds = [...selectedDeptIds.value]
    }
    await publishNotification(payload)
    ElMessage.success('通知发布成功')
    Object.assign(form, { title: '', content: '' })
    selectedUserIds.value = []
    selectedDeptIds.value = []
  } catch { /* handled */ } finally {
    dialogLoading.value = false
  }
}

// 下属全选/取消
const allSubSelected = computed({
  get: () => subordinates.value.length > 0 && selectedUserIds.value.length === subordinates.value.length,
  set: (val) => {
    selectedUserIds.value = val ? subordinates.value.map((s) => s.userId) : []
  },
})
const isIndeterminate = computed(
  () => selectedUserIds.value.length > 0 && selectedUserIds.value.length < subordinates.value.length,
)
</script>

<template>
  <div>
    <el-card header="发布通知">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="80px" style="max-width: 800px">
        <!-- 目标模式 -->
        <el-form-item label="推送方式">
          <el-radio-group v-model="targetMode">
            <el-radio value="subordinates">按下属选择</el-radio>
            <el-radio value="departments">按部门选择</el-radio>
          </el-radio-group>
        </el-form-item>

        <!-- 下属模式 -->
        <el-form-item v-if="targetMode === 'subordinates'" label="选择下属">
          <div v-if="subordinates.length === 0" style="color: #909399">您暂无下属</div>
          <div v-else style="width: 100%">
            <el-checkbox v-model="allSubSelected" :indeterminate="isIndeterminate" style="margin-bottom: 8px">
              全选
            </el-checkbox>
            <el-checkbox-group v-model="selectedUserIds">
              <div v-for="s in subordinates" :key="s.userId" style="margin: 4px 0">
                <el-checkbox :value="s.userId">
                  {{ s.realName }}
                  <span style="color: #909399; font-size: 12px; margin-left: 4px">{{ s.departmentName }} · {{ s.position }}</span>
                </el-checkbox>
              </div>
            </el-checkbox-group>
          </div>
        </el-form-item>

        <!-- 部门模式 -->
        <el-form-item v-if="targetMode === 'departments'" label="选择部门">
          <el-tree
            :data="departmentTree"
            show-checkbox
            node-key="id"
            :props="{ label: 'name', children: 'children' }"
            :check-strictly="deptCheckStrictly"
            :default-expand-all="true"
            style="max-height: 300px; overflow-y: auto"
            @check="handleDeptCheck"
          >
            <template #default="{ data }">
              <span>
                {{ data.name }}
                <el-tag v-if="data.status === 0" size="small" type="warning" style="margin-left: 4px">已停用</el-tag>
              </span>
            </template>
          </el-tree>
          <div v-if="selectedDeptIds.length > 0" style="margin-top: 8px; color: #409eff; font-size: 13px">
            已选 {{ selectedDeptIds.length }} 个部门（含子部门下的员工）
          </div>
        </el-form-item>

        <!-- 目标预览 -->
        <el-form-item v-if="targetInfo" label="推送范围">
          <el-tag type="info" size="small">{{ targetInfo }}</el-tag>
        </el-form-item>

        <el-divider />

        <el-form-item label="标题" prop="title">
          <el-input v-model="form.title" placeholder="请输入通知标题" />
        </el-form-item>
        <el-form-item label="内容" prop="content">
          <el-input v-model="form.content" type="textarea" :rows="8" placeholder="请输入通知内容" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="dialogLoading" @click="handlePublish">发 布</el-button>
        </el-form-item>
      </el-form>
    </el-card>
  </div>
</template>
