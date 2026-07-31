<script setup>
import { ref, onMounted, onUnmounted } from 'vue'
import { ElMessage } from 'element-plus'
import { checkIn, getTodayStatus } from '@/api/business/attendance'

const state = ref({
  currentWindow: null,
  checkedIn: false,
  record: null,
  nextWindow: null,
  lastRecord: null,
})

const checkingIn = ref(false)
let timer = null

async function fetchToday() {
  try {
    const res = await getTodayStatus()
    state.value = res.data
  } catch { /* handled */ }
}

async function handleCheckIn() {
  checkingIn.value = true
  try {
    const res = await checkIn({})
    const d = res.data
    // 更新当前窗口为已签到状态
    state.value.checkedIn = true
    state.value.record = { checkInTime: d.time, label: d.label }
    ElMessage.success(`签到成功 — ${d.label}`)
  } catch { /* handled */ } finally {
    checkingIn.value = false
  }
}

onMounted(() => {
  fetchToday()
  // 每分钟刷新一次状态
  timer = setInterval(fetchToday, 60000)
})

onUnmounted(() => {
  if (timer) clearInterval(timer)
})
</script>

<template>
  <div>
    <!-- 当前打卡时段 -->
    <el-card v-if="state.currentWindow" header="当前打卡时段">
      <div style="text-align: center; padding: 16px 0">
        <div style="font-size: 18px; margin-bottom: 8px">
          {{ state.currentWindow.label }}
        </div>
        <div style="color: #909399; margin-bottom: 20px; font-size: 14px">
          {{ state.currentWindow.startTime }} — {{ state.currentWindow.endTime }}
        </div>

        <!-- 已打卡 -->
        <div v-if="state.checkedIn && state.record" class="checkin-done">
          <el-tag type="success" size="large">已签到</el-tag>
          <div style="margin-top: 12px; color: #606266">
            签到时间：{{ state.record.checkInTime }}
          </div>
        </div>

        <!-- 未打卡 -->
        <div v-else>
          <el-button type="primary" size="large" :loading="checkingIn" @click="handleCheckIn">
            签 到
          </el-button>
        </div>
      </div>
    </el-card>

    <!-- 非当前窗口状态 -->
    <el-card v-else>
      <div style="text-align: center; padding: 16px 0">
        <template v-if="state.lastRecord">
          <div style="font-size: 16px; margin-bottom: 4px; color: #303133">
            最近打卡：{{ state.lastRecord.label }}
          </div>
          <div style="color: #909399; margin-bottom: 8px">
            {{ state.lastRecord.checkInTime }}
          </div>
          <el-tag type="success" size="small">已签到</el-tag>
        </template>
        <template v-else>
          <div style="color: #909399; font-size: 16px">今日暂无打卡记录</div>
        </template>
      </div>
    </el-card>

    <!-- 下一打卡时段 -->
    <el-card v-if="state.nextWindow" style="margin-top: 16px" header="下一打卡时段">
      <div style="padding: 8px 0; color: #606266">
        <div><strong>{{ state.nextWindow.label }}</strong></div>
        <div style="margin-top: 4px; color: #909399; font-size: 14px">
          {{ state.nextWindow.startTime }} — {{ state.nextWindow.endTime }}
        </div>
        <el-tag size="small" type="info" style="margin-top: 8px">暂未开始</el-tag>
      </div>
    </el-card>
  </div>
</template>
