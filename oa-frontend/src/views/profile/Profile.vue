<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { getProfile, updateProfile, changePassword } from '@/api/system/profile'

// ---------- 个人信息 ----------
const profile = reactive({
  realName: '', employeeNo: '',
  departmentName: '', position: '', phone: '', email: '',
  gender: undefined, hireDate: '', roles: [],
})

const editing = ref(false)
const editForm = reactive({ phone: '', email: '' })

async function fetchProfile() {
  try {
    const res = await getProfile()
    Object.assign(profile, res.data)
  } catch { /* handled */ }
}

function startEdit() {
  editForm.phone = profile.phone || ''
  editForm.email = profile.email || ''
  editing.value = true
}

function cancelEdit() {
  editing.value = false
}

async function saveProfile() {
  try {
    await updateProfile(editForm)
    ElMessage.success('保存成功')
    editing.value = false
    fetchProfile()
  } catch { /* handled */ }
}

// ---------- 修改密码 ----------
const pwdFormRef = ref(null)
const pwdForm = reactive({ oldPassword: '', newPassword: '', confirmPassword: '' })
const pwdLoading = ref(false)

const pwdRules = {
  oldPassword: [{ required: true, message: '请输入原密码', trigger: 'blur' }],
  newPassword: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { min: 6, message: '密码至少 6 位', trigger: 'blur' },
  ],
  confirmPassword: [
    { required: true, message: '请确认新密码', trigger: 'blur' },
    {
      validator: (_rule, value, cb) => {
        if (value !== pwdForm.newPassword) cb(new Error('两次密码不一致'))
        else cb()
      },
      trigger: 'blur',
    },
  ],
}

async function handleChangePassword() {
  const valid = await pwdFormRef.value.validate().catch(() => false)
  if (!valid) return

  pwdLoading.value = true
  try {
    await changePassword({ oldPassword: pwdForm.oldPassword, newPassword: pwdForm.newPassword })
    ElMessage.success('密码修改成功，下次登录请使用新密码')
    Object.assign(pwdForm, { oldPassword: '', newPassword: '', confirmPassword: '' })
    pwdFormRef.value.resetFields()
  } catch { /* handled */ } finally { pwdLoading.value = false }
}

onMounted(fetchProfile)
</script>

<template>
  <div>
    <el-row :gutter="20">
      <!-- 个人信息 -->
      <el-col :span="14">
        <el-card header="个人信息">
          <template #header>
            <div class="card-header">
              <span>个人信息</span>
              <el-button v-if="!editing" type="primary" size="small" @click="startEdit">编辑</el-button>
            </div>
          </template>

          <el-descriptions v-if="!editing" :column="2" border>
            <el-descriptions-item label="姓名">{{ profile.realName }}</el-descriptions-item>
            <el-descriptions-item label="工号">{{ profile.employeeNo }}</el-descriptions-item>
            <el-descriptions-item label="部门">{{ profile.departmentName || '-' }}</el-descriptions-item>
            <el-descriptions-item label="岗位">{{ profile.position || '-' }}</el-descriptions-item>
            <el-descriptions-item label="手机号">{{ profile.phone || '-' }}</el-descriptions-item>
            <el-descriptions-item label="邮箱">{{ profile.email || '-' }}</el-descriptions-item>
            <el-descriptions-item label="性别">
              {{ profile.gender === 1 ? '男' : profile.gender === 0 ? '女' : '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="入职日期">{{ profile.hireDate || '-' }}</el-descriptions-item>
          </el-descriptions>

          <el-form v-else :model="editForm" label-width="80px">
            <el-form-item label="手机号">
              <el-input v-model="editForm.phone" />
            </el-form-item>
            <el-form-item label="邮箱">
              <el-input v-model="editForm.email" />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="saveProfile">保存</el-button>
              <el-button @click="cancelEdit">取消</el-button>
            </el-form-item>
          </el-form>

          <div v-if="!editing" style="margin-top: 16px">
            <el-tag v-for="r in profile.roles" :key="r" style="margin-right: 8px">
              {{ r }}
            </el-tag>
          </div>
        </el-card>
      </el-col>

      <!-- 修改密码 -->
      <el-col :span="10">
        <el-card header="修改密码">
          <el-form ref="pwdFormRef" :model="pwdForm" :rules="pwdRules" label-width="90px">
            <el-form-item label="原密码" prop="oldPassword">
              <el-input v-model="pwdForm.oldPassword" type="password" show-password />
            </el-form-item>
            <el-form-item label="新密码" prop="newPassword">
              <el-input v-model="pwdForm.newPassword" type="password" show-password />
            </el-form-item>
            <el-form-item label="确认密码" prop="confirmPassword">
              <el-input v-model="pwdForm.confirmPassword" type="password" show-password />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="pwdLoading" @click="handleChangePassword">
                修改密码
              </el-button>
            </el-form-item>
          </el-form>
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<style scoped>
.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
</style>
