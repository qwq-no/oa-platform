<script setup>
import { ref, inject } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getNotificationList, markRead, markAllRead } from '@/api/business/notification'
import { useTable } from '@/composables/useTable'
import ProTable from '@/components/ProTable.vue'

const updateUnreadBadge = inject('updateUnreadBadge', () => {})

const columns = [
  { prop: 'isRead', label: '状态', width: '70', slot: 'isRead' },
  { prop: 'title', label: '标题', minWidth: '200', slot: 'title' },
  { prop: 'type', label: '类型', width: '90', slot: 'type' },
  { prop: 'targetInfo', label: '可见范围', minWidth: '140', slot: 'targetInfo' },
  { prop: 'publisherName', label: '发布人', width: '100' },
  { prop: 'publishTime', label: '发布时间', width: '170' },
]

const { data, loading, pagination, fetch, handleSizeChange, handlePageChange } =
  useTable(getNotificationList)

async function handleMarkRead(id) {
  try {
    await markRead(id)
    const item = data.value.find((n) => n.id === id)
    if (item) item.isRead = true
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
function showDetail(row) {
  detailItem.value = row
  detailVisible.value = true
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
      <template #isRead="{ row }">
        <el-tag :type="row.isRead ? 'info' : 'danger'" size="small">
          {{ row.isRead ? '已读' : '未读' }}
        </el-tag>
      </template>
      <template #title="{ row }">
        <span :style="{ fontWeight: row.isRead ? 'normal' : 'bold' }">{{ row.title }}</span>
      </template>
      <template #type="{ row }">
        <el-tag :type="row.type === 'announcement' ? 'warning' : ''" size="small">
          {{ row.type === 'notice' ? '通知' : row.type === 'announcement' ? '公告' : row.type }}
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
    <el-dialog v-model="detailVisible" title="通知详情" width="600px" top="8vh">
      <template v-if="detailItem">
        <div style="margin-bottom: 12px">
          <el-tag :type="detailItem.type === 'announcement' ? 'warning' : ''" size="small">
            {{ detailItem.type === 'notice' ? '通知' : '公告' }}
          </el-tag>
          <span style="margin-left: 8px; color: #909399; font-size: 13px">
            {{ detailItem.publisherName }} · {{ detailItem.publishTime }}
          </span>
        </div>
        <h3 style="margin: 0 0 16px 0">{{ detailItem.title }}</h3>
        <div style="padding: 16px; background: #f5f7fa; border-radius: 6px; white-space: pre-wrap; line-height: 1.8; color: #303133">
          {{ detailItem.content }}
        </div>
      </template>
    </el-dialog>
  </div>
</template>
