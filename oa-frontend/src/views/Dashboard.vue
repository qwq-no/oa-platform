<script setup>
import { ref, onMounted } from 'vue'
import { User, OfficeBuilding, Clock, Document } from '@element-plus/icons-vue'
import { getDashboardSummary } from '@/api/business/dashboard'
import { useChart } from '@/composables/useChart'

const summary = ref({
  employeeCount: 0,
  departmentCount: 0,
  todayAttendance: { total: 0, attended: 0, onLeave: 0, rate: 0 },
  pendingLeaveCount: 0,
  trend: [],
  leaveDistribution: { pending: 0, approved: 0, rejected: 0 },
  recentNotices: [],
})

const cards = [
  { key: 'employeeCount', title: '在职员工', icon: User, color: '#409eff' },
  { key: 'departmentCount', title: '所辖部门', icon: OfficeBuilding, color: '#67c23a' },
  { key: 'attendanceRate', title: '今日出勤率', icon: Clock, color: '#e6a23c', suffix: '%' },
  { key: 'pendingLeaveCount', title: '待审批请假', icon: Document, color: '#f56c6c' },
]

function getCardValue(card) {
  if (card.key === 'attendanceRate') return summary.value.todayAttendance?.rate ?? 0
  return summary.value[card.key] ?? 0
}

// —— ECharts ——
const { chartRef: trendRef, setOption: setTrend } = useChart()
const { chartRef: leaveRef, setOption: setLeave } = useChart()

function renderTrendChart() {
  const trend = summary.value.trend || []
  const dates = trend.map((d) => d.date)
  const rates = trend.map((d) => d.rate)
  setTrend({
    tooltip: { trigger: 'axis', formatter: (p) => `${p[0].axisValue}<br/>出勤率: ${p[0].value}%` },
    grid: { left: '3%', right: '4%', bottom: '8%', containLabel: true },
    xAxis: { type: 'category', data: dates, boundaryGap: false },
    yAxis: { type: 'value', min: 0, max: 100, axisLabel: { formatter: '{value}%' } },
    series: [{
      name: '出勤率', type: 'line', data: rates, smooth: true,
      color: '#409eff', symbol: 'circle', symbolSize: 8,
      markLine: { silent: true, data: [{ yAxis: 80, label: { formatter: '达标线' }, lineStyle: { color: '#e6a23c', type: 'dashed' } }] },
    }],
  })
}

function renderLeaveChart() {
  const dist = summary.value.leaveDistribution || { pending: 0, approved: 0, rejected: 0 }
  setLeave({
    tooltip: { trigger: 'item' },
    legend: { orient: 'vertical', right: '5%', top: 'center' },
    series: [{
      name: '请假状态',
      type: 'pie',
      radius: ['45%', '70%'],
      center: ['40%', '50%'],
      avoidLabelOverlap: false,
      label: { show: false },
      emphasis: { label: { show: true, fontSize: 16, fontWeight: 'bold' } },
      data: [
        { value: dist.pending || 0, name: '待审批', itemStyle: { color: '#e6a23c' } },
        { value: dist.approved || 0, name: '已通过', itemStyle: { color: '#67c23a' } },
        { value: dist.rejected || 0, name: '已拒绝', itemStyle: { color: '#f56c6c' } },
      ],
    }],
  })
}

onMounted(async () => {
  try {
    const res = await getDashboardSummary()
    summary.value = res.data
  } catch { /* handled */ }
  renderTrendChart()
  renderLeaveChart()
})
</script>

<template>
  <div>
    <!-- 统计卡片 -->
    <el-row :gutter="20">
      <el-col
        v-for="card in cards"
        :key="card.key"
        :xs="24" :sm="12" :lg="6"
        style="margin-bottom: 20px"
      >
        <el-card shadow="hover">
          <div class="card-content">
            <div class="card-left">
              <div class="card-title">{{ card.title }}</div>
              <div class="card-value">
                {{ getCardValue(card) }}<small v-if="card.suffix">{{ card.suffix }}</small>
              </div>
            </div>
            <el-icon :size="48" :color="card.color">
              <component :is="card.icon" />
            </el-icon>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <!-- ECharts 图表 -->
    <el-row :gutter="20">
      <el-col :xs="24" :lg="12" style="margin-bottom: 20px">
        <el-card header="近7天出勤趋势">
          <div ref="trendRef" style="height: 320px" />
        </el-card>
      </el-col>
      <el-col :xs="24" :lg="12" style="margin-bottom: 20px">
        <el-card header="直属下属请假分布">
          <div ref="leaveRef" style="height: 320px" />
        </el-card>
      </el-col>
    </el-row>

    <!-- 今日考勤明细 + 最近通知 -->
    <el-row :gutter="20">
      <el-col :xs="24" :lg="14" style="margin-bottom: 20px">
        <el-card header="今日考勤">
          <el-descriptions :column="2" border>
            <el-descriptions-item label="应出勤人数">
              {{ summary.todayAttendance?.total ?? 0 }}
            </el-descriptions-item>
            <el-descriptions-item label="出勤达标">
              {{ summary.todayAttendance?.attended ?? 0 }}
            </el-descriptions-item>
            <el-descriptions-item label="请假中">
              {{ summary.todayAttendance?.onLeave ?? 0 }}
            </el-descriptions-item>
            <el-descriptions-item label="出勤率">
              <span :style="{ color: (summary.todayAttendance?.rate ?? 0) >= 80 ? '#67c23a' : '#f56c6c', fontWeight: 'bold' }">
                {{ summary.todayAttendance?.rate ?? 0 }}%
              </span>
            </el-descriptions-item>
          </el-descriptions>
        </el-card>
      </el-col>

      <el-col :xs="24" :lg="10" style="margin-bottom: 20px">
        <el-card header="最近通知">
          <div v-if="summary.recentNotices?.length">
            <div
              v-for="notice in summary.recentNotices"
              :key="notice.id"
              class="notice-item"
            >
              <span class="notice-title">{{ notice.title }}</span>
              <span class="notice-time">{{ notice.publishTime }}</span>
            </div>
          </div>
          <el-empty v-else description="暂无通知" />
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<style scoped>
.card-content {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.card-title {
  font-size: 14px;
  color: #909399;
  margin-bottom: 8px;
}

.card-value {
  font-size: 28px;
  font-weight: 600;
  color: #303133;
}

.card-value small {
  font-size: 16px;
}

.notice-item {
  display: flex;
  justify-content: space-between;
  padding: 10px 0;
  border-bottom: 1px solid #ebeef5;
}

.notice-item:last-child {
  border-bottom: none;
}

.notice-title {
  color: #303133;
}

.notice-time {
  color: #909399;
  font-size: 13px;
}
</style>
