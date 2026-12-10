<script setup>
import { ref, onMounted, onUnmounted } from 'vue'
import { Search, Refresh, Plus, Edit, Delete } from '@element-plus/icons-vue'

// 手机档操作列不固定：否则右滑时它会单独浮在右边，盖住数据
const narrowMq = window.matchMedia('(max-width: 767px)')
const isNarrow = ref(narrowMq.matches)
function onNarrowChange(e) {
  isNarrow.value = e.matches
}
onMounted(() => narrowMq.addEventListener('change', onNarrowChange))
onUnmounted(() => narrowMq.removeEventListener('change', onNarrowChange))

defineProps({
  // 卡片标题
  title: { type: String, default: '' },
  // 表格列配置
  columns: { type: Array, required: true },
  // 表格数据
  data: { type: Array, default: () => [] },
  loading: { type: Boolean, default: false },
  // 分页
  pagination: { type: Object, default: () => ({ page: 1, size: 10, total: 0 }) },
  showPagination: { type: Boolean, default: true },
  pageSizes: { type: Array, default: () => [10, 20, 50] },
  // 表格属性
  rowKey: { type: String, default: 'id' },
  treeProps: { type: Object, default: undefined },
  defaultExpandAll: { type: Boolean, default: false },
  stripe: { type: Boolean, default: true },
  // 搜索
  showSearch: { type: Boolean, default: true },
  // 新增按钮
  showAdd: { type: Boolean, default: true },
  addText: { type: String, default: '新增' },
  addPermission: { type: String, default: '' },
  // 弹窗属性
  dialogVisible: { type: Boolean, default: false },
  dialogTitle: { type: String, default: '' },
  dialogWidth: { type: String, default: '560px' },
  dialogLoading: { type: Boolean, default: false },
  // 行操作是否显示默认编辑/删除按钮
  showEdit: { type: Boolean, default: true },
  showDelete: { type: Boolean, default: true },
  // 操作列宽度：默认 180 保持既有页面不变，按钮多的页面自己加宽
  actionsWidth: { type: [Number, String], default: 180 },
  editPermission: { type: String, default: '' },
  deletePermission: { type: String, default: '' },
})

const emit = defineEmits([
  'search', 'reset', 'size-change', 'page-change',
  'add', 'edit', 'delete',
  'dialog-submit', 'dialog-cancel', 'row-click',
])

function onSearch() { emit('search') }
function onReset() { emit('reset') }
function onSizeChange(size) { emit('size-change', size) }
function onPageChange(page) { emit('page-change', page) }
function onAdd() { emit('add') }
function onEdit(row) { emit('edit', row) }
function onDelete(row) { emit('delete', row) }
function onDialogSubmit() { emit('dialog-submit') }
function onDialogCancel() { emit('dialog-cancel') }
</script>

<template>
  <div>
    <!-- 搜索栏 -->
    <el-card v-if="showSearch && $slots['search-form']" style="margin-bottom: 16px">
      <el-form inline @submit.prevent>
        <slot name="search-form" />
        <el-form-item>
          <el-button type="primary" :icon="Search" @click="onSearch">搜索</el-button>
          <el-button :icon="Refresh" @click="onReset">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 表格卡片 -->
    <el-card>
      <template v-if="title || showAdd || $slots['card-header-extra']" #header>
        <div class="card-header">
          <span>{{ title }}</span>
          <div style="display: flex; gap: 8px">
            <slot name="card-header-extra" />
            <el-button
              v-if="showAdd"
              type="primary"
              :icon="Plus"
              v-permission="addPermission || undefined"
              @click="onAdd"
            >
              {{ addText }}
            </el-button>
          </div>
        </div>
      </template>

      <slot name="table-header" />

      <div v-if="$slots['filter-bar']" class="filter-bar">
        <slot name="filter-bar" />
      </div>

      <div class="table-wrap">
        <el-table
          :data="data"
          v-loading="loading"
          :row-key="rowKey"
          :tree-props="treeProps"
          :default-expand-all="defaultExpandAll"
          :stripe="stripe"
          @row-click="(row) => emit('row-click', row)"
        >
        <!-- 默认列 -->
        <el-table-column
          v-for="col in columns"
          :key="col.prop || col.label"
          v-bind="col"
        >
          <template v-if="col.slot" #default="scope">
            <slot :name="col.slot" v-bind="scope" />
          </template>
        </el-table-column>

        <!-- 操作列 -->
        <el-table-column
          v-if="showEdit || showDelete || $slots.actions"
          label="操作"
          :width="actionsWidth"
          :fixed="isNarrow ? false : 'right'"
        >
          <template #default="scope">
            <slot name="actions" v-bind="scope">
              <el-button
                v-if="showEdit"
                type="primary" link :icon="Edit"
                v-permission="editPermission || undefined"
                @click="onEdit(scope.row)"
              >
                编辑
              </el-button>
              <el-button
                v-if="showDelete"
                type="danger" link :icon="Delete"
                v-permission="deletePermission || undefined"
                @click="onDelete(scope.row)"
              >
                删除
              </el-button>
            </slot>
          </template>
        </el-table-column>
        </el-table>
      </div>

      <!-- 分页 -->
      <el-pagination
        v-if="showPagination"
        :current-page="pagination.page"
        :page-size="pagination.size"
        :total="pagination.total"
        :page-sizes="pageSizes"
        layout="total, sizes, prev, pager, next, jumper"
        style="margin-top: 16px; justify-content: flex-end"
        @size-change="onSizeChange"
        @current-change="onPageChange"
      />
    </el-card>

    <!-- 弹窗 -->
    <el-dialog
      v-if="$slots['dialog-content']"
      :model-value="dialogVisible"
      :title="dialogTitle"
      :width="dialogWidth"
      :close-on-click-modal="false"
      @close="onDialogCancel"
    >
      <slot name="dialog-content" />
      <template #footer>
        <el-button @click="onDialogCancel">取消</el-button>
        <el-button type="primary" :loading="dialogLoading" @click="onDialogSubmit">确定</el-button>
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
.filter-bar {
  display: flex;
  gap: 12px;
  margin-bottom: 12px;
  flex-wrap: wrap;
}
</style>
