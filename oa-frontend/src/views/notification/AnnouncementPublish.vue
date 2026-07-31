<script setup>
import { ref, reactive } from 'vue'
import { ElMessage } from 'element-plus'
import { publishNotification } from '@/api/business/notification'

const dialogLoading = ref(false)
const formRef = ref(null)

const form = reactive({ title: '', content: '' })

const rules = {
  title: [{ required: true, message: '请输入标题', trigger: 'blur' }],
  content: [{ required: true, message: '请输入内容', trigger: 'blur' }],
}

async function handlePublish() {
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return

  dialogLoading.value = true
  try {
    await publishNotification({
      title: form.title,
      content: form.content,
      type: 'announcement',
      targetType: 'all',
    })
    ElMessage.success('公告发布成功')
    Object.assign(form, { title: '', content: '' })
  } catch { /* handled */ } finally { dialogLoading.value = false }
}
</script>

<template>
  <div>
    <el-card header="发布公告">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="80px" style="max-width: 600px">
        <el-form-item label="类型">
          <el-tag type="warning">公 告</el-tag>
          <span style="margin-left: 8px; color: #909399; font-size: 13px">全员可见</span>
        </el-form-item>
        <el-form-item label="标题" prop="title">
          <el-input v-model="form.title" placeholder="请输入公告标题" />
        </el-form-item>
        <el-form-item label="内容" prop="content">
          <el-input v-model="form.content" type="textarea" :rows="8" placeholder="请输入公告内容" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="dialogLoading" @click="handlePublish">发 布</el-button>
        </el-form-item>
      </el-form>
    </el-card>
  </div>
</template>
