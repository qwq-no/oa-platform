<script setup>
import { ref, computed, inject } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getNotificationList, getUnreadCount, markRead, markAllRead } from '@/api/business/notification'
import { approveLeave, getLeaveDetail } from '@/api/business/leave'
import { useTable } from '@/composables/useTable'
import { useUserStore } from '@/stores/user'
import ProTable from '@/components/ProTable.vue'
import { notificationBiz } from '@/utils/notificationBiz'
import { notificationTypeMeta } from '@/utils/notificationType'
import { approvalHint, leaveTypeText, statusText, statusTagType } from '@/utils/leaveStatus'

const router = useRouter()
const userStore = useUserStore()
const updateUnreadBadge = inject('updateUnreadBadge', () => {})
const canApproveLeave = computed(() => userStore.hasPermission('leave:approve'))

const columns = [
  { prop: 'isRead', label: '状态', width: '70', slot: 'isRead' },
  { prop: 'title', label: '标题', minWidth: '200', slot: 'title' },
  { prop: 'type', label: '类型', width: '90', slot: 'type' },
  { prop: 'targetInfo', label: '可见范围', minWidth: '140', slot: 'targetInfo' },
  { prop: 'publisherName', label: '发布人', width: '100' },
  { prop: 'publishTime', label: '发布时间', width: '170' },
]

const { data, loading, pagination, searchForm, search, fetch, handleSizeChange, handlePageChange } =
  useTable(getNotificationList, { defaultSearch: { type: 'all' } })

function handleTypeChange() {
  search()
}

async function refreshUnreadBadge() {
  try {
    const res = await getUnreadCount()
    const d = res.data ?? {}
    updateUnreadBadge(d.total ?? 0, d.notice ?? 0, d.announcement ?? 0)
  } catch { /* 拦截器已提示；红点由下一次轮询兜底 */ }
}

async function handleMarkRead(id) {
  try {
    await markRead(id)
    const item = data.value.find((n) => n.id === id)
    if (item) item.isRead = true
    await refreshUnreadBadge()
  } catch { /* handled */ }
}

async function handleMarkAllRead() {
  try {
    await ElMessageBox.confirm('确定将所有通知公告标记为已读吗？', '提示', { type: 'info' })
    const res = await markAllRead()
    const d = res.data ?? {}
    updateUnreadBadge(d.total ?? 0, d.notice ?? 0, d.announcement ?? 0)
    ElMessage.success('已全部标为已读')
    fetch()
  } catch { /* cancel */ }
}

function onRowClick(row) {
  if (!row.isRead) handleMarkRead(row.id)
}

// —— 详情弹窗 ——
const detailVisible = ref(false)
const detailItem = ref(null)
const leaveInfo = ref(null)
const leaveLoading = ref(false)
const leaveError = ref(false)
const approving = ref(false)
let leaveToken = 0

const detailBiz = computed(() => notificationBiz(detailItem.value, {
  canApprove: canApproveLeave.value,
  leave: leaveInfo.value,
}))
const detailTypeMeta = computed(() => notificationTypeMeta(detailItem.value?.type))

function clearLeaveState() {
  leaveToken += 1
  leaveInfo.value = null
  leaveLoading.value = false
  leaveError.value = false
}

function showDetail(row) {
  detailItem.value = row
  detailVisible.value = true
  loadLeaveInfo()
}

async function loadLeaveInfo() {
  clearLeaveState()
  const biz = detailBiz.value
  if (biz.kind !== 'leave_approval') return
  const token = leaveToken
  const stillSame = () => token === leaveToken
    && detailItem.value?.bizType === 'leave_approval'
    && String(detailItem.value?.bizId) === String(biz.bizId)
  leaveLoading.value = true
  try {
    const res = await getLeaveDetail(biz.bizId)
    if (!stillSame()) return
    if (!res?.data) {
      leaveError.value = true
      return
    }
    leaveInfo.value = res.data
  } catch {
    if (!stillSame()) return
    leaveError.value = true
  } finally {
    if (stillSame()) leaveLoading.value = false
  }
}

function handleDetailClosed() {
  clearLeaveState()
  detailItem.value = null
}

async function reloadAfterApproval() {
  await Promise.allSettled([loadLeaveInfo(), fetch(), refreshUnreadBadge()])
}

async function handleApproval(approved) {
  const biz = detailBiz.value
  if (biz.kind !== 'leave_approval' || !biz.showApproval) return
  const leave = leaveInfo.value
  const action = approved ? '同意' : '拒绝'
  const who = leave?.employeeName || '-'
  let comment = ''
  try {
    const res = await ElMessageBox.prompt(
      `${approvalHint(leave)}请输入${action}「${who}」的请假意见`,
      `${action}请假申请`,
      { inputType: 'textarea', inputPlaceholder: '可选' },
    )
    comment = res?.value ?? ''
  } catch {
    return
  }
  if (approving.value) return
  approving.value = true
  try {
    await approveLeave(biz.bizId, { approved, comment: comment || undefined })
    ElMessage.success(`已${action}`)
    await reloadAfterApproval()
  } catch {
    // 拦截器已提示；重新拉摘要与列表，让状态/已读跟后端一致
    await reloadAfterApproval()
  } finally {
    approving.value = false
  }
}

function goApproval() {
  detailVisible.value = false
  router.push('/leave/approval')
}

function goMyLeaves() {
  detailVisible.value = false
  router.push('/leave/my')
}
</script>

<template>
  <div>
    <ProTable
      title="通知公告"
      :columns="columns" :data="data" :loading="loading"
      :pagination="pagination"
      :show-search="false" :show-add="false"
      :show-edit="false" :show-delete="false"
      @size-change="handleSizeChange"
      @page-change="handlePageChange"
      @row-click="onRowClick"
    >
      <template #card-header-extra>
        <el-button type="warning" size="small" plain @click="handleMarkAllRead">一键已读</el-button>
      </template>
      <template #table-header>
        <div class="type-tabs">
          <el-radio-group v-model="searchForm.type" aria-label="通知分类" @change="handleTypeChange">
            <el-radio-button value="all">全部</el-radio-button>
            <el-radio-button value="announcement">公告</el-radio-button>
            <el-radio-button value="notice">通知</el-radio-button>
            <el-radio-button value="reminder">提醒</el-radio-button>
          </el-radio-group>
        </div>
      </template>
      <template #isRead="{ row }">
        <el-tag :type="row.isRead ? 'info' : 'danger'" size="small">
          {{ row.isRead ? '已读' : '未读' }}
        </el-tag>
      </template>
      <template #title="{ row }">
        <span :style="{ fontWeight: row.isRead ? 'normal' : 'bold' }">{{ row.title }}</span>
      </template>
      <template #type="{ row }">
        <el-tag
          :type="notificationTypeMeta(row.type).tagType"
          :effect="notificationTypeMeta(row.type).effect"
          :title="notificationTypeMeta(row.type).rawType"
          size="small"
        >
          {{ notificationTypeMeta(row.type).label }}
        </el-tag>
      </template>
      <template #targetInfo="{ row }">
        <span v-if="row.targetType === 'all'" style="color: #909399">全员</span>
        <span v-else style="font-size: 12px">{{ row.targetInfo || '定向推送' }}</span>
      </template>
      <template #actions="{ row }">
        <el-button type="primary" link size="small" @click="showDetail(row)">详情</el-button>
        <el-button v-if="!row.isRead" type="success" link size="small" @click="handleMarkRead(row.id)">
          已读
        </el-button>
      </template>
    </ProTable>

    <!-- 详情弹窗 -->
    <el-dialog v-model="detailVisible" title="通知详情" width="600px" top="8vh" @closed="handleDetailClosed">
      <template v-if="detailItem">
        <div style="margin-bottom: 12px">
          <el-tag
            :type="detailTypeMeta.tagType"
            :effect="detailTypeMeta.effect"
            :title="detailTypeMeta.rawType"
            size="small"
          >
            {{ detailTypeMeta.label }}
          </el-tag>
          <span style="margin-left: 8px; color: #909399; font-size: 13px">
            {{ detailItem.publisherName }} · {{ detailItem.publishTime }}
          </span>
        </div>
        <h3 style="margin: 0 0 16px 0">{{ detailItem.title }}</h3>
        <div style="padding: 16px; background: #f5f7fa; border-radius: 6px; white-space: pre-wrap; line-height: 1.8; color: #303133">
          {{ detailItem.content }}
        </div>

        <div v-if="detailBiz.kind === 'leave_approval'" class="biz-panel">
          <div class="biz-title">关联请假单</div>
          <div v-if="leaveLoading" class="biz-state">请假单信息加载中…</div>
          <div v-else-if="leaveError" class="biz-state biz-error">
            请假单信息获取失败，可去请假审批页查看
          </div>
          <template v-else-if="leaveInfo">
            <div class="summary-row">
              <span class="summary-label">申请人</span>
              <span class="summary-value">{{ leaveInfo.employeeName || '-' }}</span>
            </div>
            <div class="summary-row">
              <span class="summary-label">部门</span>
              <span class="summary-value">{{ leaveInfo.departmentName || '-' }}</span>
            </div>
            <div class="summary-row">
              <span class="summary-label">类型</span>
              <span class="summary-value">{{ leaveTypeText(leaveInfo.leaveType) }}</span>
            </div>
            <div class="summary-row">
              <span class="summary-label">起止日期</span>
              <span class="summary-value">{{ leaveInfo.startDate || '-' }} 至 {{ leaveInfo.endDate || '-' }}</span>
            </div>
            <div class="summary-row">
              <span class="summary-label">天数</span>
              <span class="summary-value">共 {{ leaveInfo.durationDays ?? '-' }} 天</span>
            </div>
            <div class="summary-row">
              <span class="summary-label">状态</span>
              <span class="summary-value">
                <el-tag :type="statusTagType(leaveInfo.status)" size="small">
                  {{ statusText(leaveInfo.status) }}
                </el-tag>
              </span>
            </div>
            <div class="summary-row">
              <span class="summary-label">事由</span>
              <span class="summary-value">{{ leaveInfo.reason || '-' }}</span>
            </div>
          </template>
          <div class="detail-actions">
            <el-button
              v-if="detailBiz.showApproval"
              type="success" size="small" :disabled="approving"
              @click="handleApproval(true)"
            >
              同意
            </el-button>
            <el-button
              v-if="detailBiz.showApproval"
              type="danger" size="small" :disabled="approving"
              @click="handleApproval(false)"
            >
              拒绝
            </el-button>
            <el-button type="primary" link @click="goApproval">去请假审批</el-button>
          </div>
        </div>

        <div v-else-if="detailBiz.kind === 'leave_result'" class="biz-panel biz-result">
          <div class="detail-actions">
            <el-button type="primary" @click="goMyLeaves">查看我的请假</el-button>
          </div>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.type-tabs {
  display: flex;
  flex-wrap: wrap;
  margin-bottom: 12px;
}
.type-tabs :deep(.el-radio-group) {
  display: flex;
  flex-wrap: wrap;
}
@media (max-width: 767px) {
  .type-tabs :deep(.el-radio-button__inner) {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    min-height: 40px;
  }
}
.biz-panel {
  margin-top: 14px;
  padding: 12px;
  border: 1px solid #e4e7ed;
  border-radius: 6px;
  background: #fff;
}
.biz-title {
  margin-bottom: 8px;
  font-size: 13px;
  font-weight: 600;
  color: #606266;
}
.biz-state {
  font-size: 13px;
  line-height: 1.6;
  color: #909399;
}
.biz-error {
  color: #e6a23c;
}
.summary-row {
  display: flex;
  gap: 8px;
  align-items: flex-start;
  font-size: 13px;
  line-height: 1.7;
}
.summary-label {
  flex: 0 0 60px;
  color: #909399;
}
.summary-value {
  flex: 1 1 auto;
  min-width: 0;
  color: #303133;
  overflow-wrap: anywhere;
  white-space: pre-wrap;
}
.detail-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  margin-top: 12px;
  padding-top: 10px;
  border-top: 1px dashed #e4e7ed;
}
.biz-result .detail-actions {
  margin-top: 0;
  padding-top: 0;
  border-top: none;
}
</style>
