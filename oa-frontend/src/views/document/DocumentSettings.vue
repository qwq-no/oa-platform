<template>
  <div class="doc-settings">
    <!-- 手机档：模板栏收成按钮 + 抽屉，桌面仍用左侧列表 -->
    <div v-if="isNarrow" class="tpl-trigger-bar">
      <button type="button" class="tpl-trigger" @click="tplOpen = true">
        <span class="tpl-trigger-label">{{ current ? `${current.name}（${current.code}）` : '选择模板' }}</span>
        <span class="tpl-trigger-hint">切换</span>
      </button>
    </div>
    <div v-if="isNarrow && tplOpen" class="tpl-mask" @click="tplOpen = false" />
    <el-row :gutter="16">
      <el-col :span="4" class="tpl-col" :class="{ 'is-open': tplOpen }">
        <el-card shadow="never">
          <template #header>
            <div class="head">
              <span>文档模板</span>
              <el-upload :auto-upload="false" :show-file-list="false" accept=".docx" :on-change="onTemplateFileChange">
                <el-button size="small" type="primary" :loading="uploading">上传</el-button>
              </el-upload>
            </div>
          </template>
          <el-empty v-if="templates.length === 0" description="还没有模板" :image-size="60" />
          <div v-else class="tpl-items">
            <div
              v-for="t in templates"
              :key="t.id"
              class="tpl-item"
              :class="{ active: current && current.id === t.id }"
              @click="selectTemplate(t)"
            >
              <el-button
                class="tpl-del"
                size="small"
                text
                type="danger"
                :icon="Close"
                title="删除模板"
                aria-label="删除模板"
                @click.stop="removeTemplate(t)"
              />
              <div class="name">{{ t.name }}</div>
              <div class="sub" :title="t.docType || 'CONTRACT'">{{ t.code }} · {{ templateCategoryText(t.docType) }}</div>
            </div>
          </div>
        </el-card>
      </el-col>

      <el-col :span="20" class="content-col">
        <el-card v-if="!current" shadow="never">
          <el-empty description="选择左侧模板开始标注" />
        </el-card>

        <el-card v-else shadow="never">
          <template #header>
            <div class="head">
              <span>{{ current.name }}（{{ current.code }}）</span>
              <el-button size="small" :loading="loading" @click="loadAll">刷新</el-button>
            </div>
          </template>

          <el-tabs v-model="tab">
            <el-tab-pane label="字段标注" name="fields" class="pane-fields">
              <el-row :gutter="16">
                <el-col :span="10" class="preview-col">
                  <div class="preview-side">
                  <!-- 未定位 = 结构绑定、没有纸面坐标，预览里本来就没有框；不显示的话像是字段凭空丢了 -->
                  <div v-if="unlocatedRows.length" class="locate-tip">
                    本模板有 {{ unlocatedRows.length }} 个字段未定位（第 {{ unlocatedRows.map((it) => it.no).join('、') }} 行）
                  </div>
                  <PagePreview
                    ref="fieldsPreview"
                    :src="previewUrl"
                    :page="fieldsPage"
                    :total-pages="previewPages"
                    @page-change="onFieldsPageChange"
                  >
                    <template v-for="a in anchorsOnPage" :key="a.key">
                      <div
                        v-if="true"
                        class="anchor-box"
                        :class="{ inactive: !a.fieldKey, active: a.index === selectedIndex, readonly: a.bindType !== 'BOX' }"
                        :style="anchorStyle(a)"
                        :title="boxTitle(a)"
                        @mousedown.stop.prevent="onBoxMouseDown($event, a)"
                        @mousemove="onBoxHover($event)"
                        @click.stop="selectRow(a.index)"
                      >
                        <span class="anchor-no">{{ a.no }}</span>
                        <!-- 命中区在 JS 里按像素算：靠边=改大小，中间=移动 -->
                      </div>
                    </template>
                  </PagePreview>
                  </div>
                </el-col>

                <el-col :span="14" class="fields-col">
                  <div class="fields-side">
                  <div class="toolbar">
                    <el-button size="small" type="primary" :loading="saving" @click="save">保存</el-button>
                    <el-button size="small" @click="addBoxRow">新增字段</el-button>
                    <el-button size="small" :loading="detecting" @click="runDetect">自动识别</el-button>
                    <el-button size="small" :disabled="!canUndo" @click="undo">撤回</el-button>
                    <el-button size="small" @click="openDict">字段字典</el-button>
                    <el-button size="small" @click="resetView">重置视图</el-button>
                  </div>

                  <div class="table-wrap">
                  <el-table
                    :data="rows"
                    border
                    size="small"
                    height="100%"
                    empty-text="暂无数据"
                    :row-class-name="rowClassName"
                    @row-click="onRowClick"
                  >
                    <el-table-column type="index" label="#" width="56" />
                    <el-table-column label="字段键" width="126">
                      <template #default="{ row }">
                        <div class="key-cell">
                          <el-input v-model="row.fieldKey" size="small" placeholder="留空=常量" @input="row.aiSuggested = false" />
                          <span v-if="row.aiSuggested === true" class="ai-tip">AI</span>
                        </div>
                      </template>
                    </el-table-column>

                    <el-table-column label="位置（%）" width="220">
                      <template #default="{ row }">
                        <!-- 没有坐标就不该有四个输入框：那是数据没定位，不是让人随便填 -->
                        <div v-if="!hasCoord(row)" class="pos-unlocated">未定位</div>
                        <template v-else>
                          <div class="box-inputs">
                            <el-input-number v-model="row.xPct" :min="0" :max="100" :controls="false" size="small" />
                            <el-input-number v-model="row.yPct" :min="0" :max="100" :controls="false" size="small" />
                            <el-input-number v-model="row.wPct" :min="1" :max="100" :controls="false" size="small" />
                            <el-input-number v-model="row.hPct" :min="1" :max="100" :controls="false" size="small" />
                          </div>
                          <div class="pos-mini">x / y / 宽 / 高</div>
                        </template>
                      </template>
                    </el-table-column>

                    <el-table-column label="内容（左右可加字，中间是值）" min-width="200">
                      <template #default="{ row }">
                        <div class="content-cell">
                          <el-input v-model="row.leftText" size="small" placeholder="前置" />
                          <span class="token" :class="{ unbound: !row.fieldKey }">字段</span>
                          <el-input v-model="row.rightText" size="small" placeholder="后置" />
                        </div>
                      </template>
                    </el-table-column>

                    <!-- 字号/加粗/对齐/颜色偶尔才调，收进弹层，主表只留常用列 -->
                    <el-table-column label="样式" width="72">
                      <template #default="{ row }">
                        <el-popover trigger="click" :width="250" placement="left">
                          <template #reference>
                            <el-button size="small" link>字号 {{ row.fontSize || 10 }}</el-button>
                          </template>
                          <div class="style-panel">
                            <div class="sp-row">
                              <span>字号</span>
                              <el-input-number v-model="row.fontSize" :min="6" :max="36" size="small" />
                            </div>
                            <div class="sp-row">
                              <span>加粗</span>
                              <el-checkbox v-model="row.bold" :true-value="1" :false-value="0" />
                            </div>
                            <div class="sp-row">
                              <span>对齐</span>
                              <el-select v-model="row.align" size="small">
                                <el-option label="左" value="LEFT" />
                                <el-option label="中" value="CENTER" />
                                <el-option label="右" value="RIGHT" />
                              </el-select>
                            </div>
                            <div class="sp-row">
                              <span>颜色</span>
                              <el-color-picker v-model="row.color" size="small" />
                            </div>
                          </div>
                        </el-popover>
                      </template>
                    </el-table-column>
                    <el-table-column label="" width="52" :fixed="isNarrow ? false : 'right'">
                      <template #default="{ $index }">
                        <el-button link type="danger" size="small" @click="deleteAt($index)">删</el-button>
                      </template>
                    </el-table-column>
                  </el-table>
                  </div>
                  </div>
                </el-col>
              </el-row>
            </el-tab-pane>

            <el-tab-pane label="印章位置" name="seal" class="pane-seal">
              <el-row :gutter="16">
                <el-col :span="10" class="preview-col">
                  <div class="preview-side">
                  <PagePreview
                    ref="sealPreview"
                    :src="sealPreviewUrl"
                    :page="previewPage"
                    :total-pages="previewPages"
                    empty-height="380px"
                    @page-click="placeSeal"
                    @page-change="onPreviewPageChange"
                  >
                    <!-- 页面容器负责裁掉页外部分：骑缝章在相邻页只露出另一半 -->
                    <div class="seal-layer">
                      <img
                        v-for="s in visibleSeals"
                        :key="`${s.index}-${s.half}`"
                        v-show="sealPreviewOf(s.item.sealId)"
                        :src="sealPreviewOf(s.item.sealId)"
                        class="seal-on-page"
                        :class="{ active: s.index === selectedItemIndex, overlap: overlapIndexes.has(s.index) }"
                        :data-seal-index="s.index"
                        :data-seal-half="s.half"
                        draggable="false"
                        :style="itemStyle(s.item, s.offset)"
                        @mousedown.stop.prevent="onSealMouseDown($event, s)"
                        @click.stop="selectItem(s.index)"
                      />
                    </div>
                  </PagePreview>
                  <p v-if="ridgeHint" class="ridge-hint">{{ ridgeHint }}</p>
                  </div>
                </el-col>

                <el-col :span="14" class="fields-col">
                  <div class="seal-side">
                  <div class="toolbar">
                    <el-button type="primary" size="small" :loading="savingSeal" @click="saveSeal">保存方案</el-button>
                  </div>
                  <el-form label-width="90px" size="small">
                    <el-form-item label="印章方案">
                      <el-select v-model="schemeId" placeholder="选择方案" style="width: 190px" @change="onSchemeChange">
                        <el-option
                          v-for="s in schemes"
                          :key="s.id"
                          :label="`${s.name}（${(s.items || []).length} 个章）`"
                          :value="s.id"
                        />
                      </el-select>
                      <el-button size="small" style="margin-left: 8px" @click="newScheme">新建</el-button>
                      <el-button size="small" :disabled="!schemeId" @click="removeScheme">删除</el-button>
                    </el-form-item>
                    <el-form-item label="方案名">
                      <el-input v-model="schemeName" size="small" placeholder="例如：单章·右下" style="width: 220px" />
                    </el-form-item>
                    <el-form-item label="印章">
                      <el-select v-model="sealId" placeholder="选择印章" style="width: 190px">
                        <el-option v-for="s in seals" :key="s.id" :label="s.name" :value="s.id" />
                      </el-select>
                      <el-button size="small" style="margin-left: 8px" @click="addSealToScheme">加入本方案</el-button>
                    </el-form-item>
                    <el-form-item label="规格">
                      <el-select
                        v-model="sealSizeMm"
                        style="width: 190px"
                        :disabled="!selectedItem"
                        @change="onSealSizeChange"
                      >
                        <el-option
                          v-for="opt in SEAL_SIZES"
                          :key="opt.mm"
                          :label="opt.label + '（' + opt.mm + ' mm）'"
                          :value="opt.mm"
                        />
                        <el-option label="自定义" :value="0" />
                      </el-select>
                      <el-input-number
                        v-model="sealSizeMmCustom"
                        :min="10"
                        :max="80"
                        :step="1"
                        :disabled="!selectedItem"
                        size="small"
                        style="margin-left: 8px; width: 120px"
                        @change="applySealDiameter"
                      />
                    </el-form-item>
                    <el-form-item label="位置 %">
                      <div class="seal-xy">
                        <span class="axis-label">X</span>
                        <el-input-number
                          v-model="selectedX"
                          :min="selectedMaxPercent.xMin"
                          :max="selectedMaxPercent.x"
                          :step="0.5"
                          :precision="2"
                          :disabled="!selectedItem || ridgeSideOf(selectedItem) !== 'NONE'"
                          title="跨页章的位置由页缝决定，横向不可改"
                          size="small"
                          controls-position="right"
                          @change="clampSelected"
                        />
                        <span class="axis-label">Y</span>
                        <el-input-number
                          v-model="selectedY"
                          :min="0"
                          :max="selectedMaxPercent.y"
                          :step="0.5"
                          :precision="2"
                          :disabled="!selectedItem"
                          size="small"
                          controls-position="right"
                          @change="clampSelected"
                        />
                        <el-button link type="primary" size="small" :disabled="!selectedItem" @click="moveToBottomRight">
                          右下
                        </el-button>
                      </div>
                    </el-form-item>
                  </el-form>

                  <div class="table-wrap">
                  <el-table
                    ref="schemeTable"
                    :data="schemeItems"
                    size="small"
                    border
                    height="100%"
                    empty-text="暂无数据"
                    highlight-current-row
                    @row-click="onTableRowClick"
                  >
                    <el-table-column label="印章" width="130">
                      <template #default="{ row }">{{ sealName(row.sealId) }}</template>
                    </el-table-column>
                    <el-table-column label="页" width="56" prop="page" />
                    <el-table-column label="位置（%）" width="150">
                      <template #default="{ row }">{{ row.xPct }} , {{ row.yPct }}</template>
                    </el-table-column>
                    <el-table-column label="直径" width="96">
                      <template #default="{ row }">{{ row.diameterMm || '—' }} mm · {{ row.diameterPct }}%</template>
                    </el-table-column>
                    <el-table-column label="跨页" width="132">
                      <template #default="{ row }">
                        <div class="ridge-cell">
                          <el-switch
                            :model-value="ridgeSideOf(row) !== 'NONE'"
                            :disabled="(Number(row.page) || 1) >= previewPages"
                            size="small"
                            title="跨页：这枚章一半在本页右缘、一半在下一页左缘"
                            @update:model-value="(v) => onRidgeToggle(row, v)"
                          />
                          <span v-if="ridgeSideOf(row) !== 'NONE'" class="ridge-pair">{{ ridgePairText(row) }}</span>
                        </div>
                        <div v-if="ridgeWhy(row)" class="ridge-why">{{ ridgeWhy(row) }}</div>
                      </template>
                    </el-table-column>
                    <el-table-column label="" width="56">
                      <template #default="{ $index }">
                        <el-button link type="danger" size="small" @click.stop="removeItem($index)">删</el-button>
                      </template>
                    </el-table-column>
                  </el-table>
                  </div>
                  </div>
                </el-col>
              </el-row>
            </el-tab-pane>
          </el-tabs>
        </el-card>
      </el-col>
    </el-row>
    <el-dialog v-model="dictDialog" :title="dictTitle" width="860px" destroy-on-close>
      <div class="dict-toolbar">
        <span class="dict-note">这里维护"标签 → 字段键"的对应关系；识别时按标签自动匹配，匹配不上才需要手工补别名。</span>
        <el-button size="small" @click="openCopyDialog(current)">从其他模板复制</el-button>
        <el-button size="small" type="primary" @click="addDictRow">新增字段</el-button>
      </div>
      <el-table :data="dictRows" border size="small" max-height="440" empty-text="暂无数据">
        <el-table-column label="字段键" width="150">
          <template #default="{ row }">
            <el-input v-model="row.fieldKey" size="small" placeholder="如 vessel" />
          </template>
        </el-table-column>
        <el-table-column label="显示名" width="140">
          <template #default="{ row }">
            <el-input v-model="row.label" size="small" placeholder="如 船名" />
          </template>
        </el-table-column>
        <el-table-column label="别名（逗号分隔，模板上出现的写法都写上）">
          <template #default="{ row }">
            <el-input v-model="row.aliasText" size="small" placeholder="Ocean Vessel, 船名, Vessel" />
          </template>
        </el-table-column>
        <el-table-column label="" width="60">
          <template #default="{ $index }">
            <el-button link type="danger" size="small" @click="removeDictRow($index)">删</el-button>
          </template>
        </el-table-column>
      </el-table>
      <template #footer>
        <el-button size="small" @click="dictDialog = false">取消</el-button>
        <el-button size="small" type="primary" :loading="dictSaving" @click="saveDict">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="copyDialog" :title="copyTitle" width="780px" destroy-on-close>
      <div class="dict-toolbar">
        <el-select
          v-model="copySourceId"
          placeholder="选择源模板"
          size="small"
          style="width: 260px"
          @change="loadCopySource"
        >
          <el-option v-for="t in copySources" :key="t.id" :label="t.name" :value="t.id" />
        </el-select>
        <span class="dict-note">勾选要复制的条目（别名随条目整条复制）；字段名对不上或键冲突的会被跳过。</span>
      </div>
      <el-table
        :data="copyRows"
        border
        size="small"
        max-height="380"
        empty-text="先选一个源模板"
        @selection-change="onCopySelect"
      >
        <el-table-column type="selection" width="46" />
        <el-table-column label="字段键" prop="fieldKey" width="150" />
        <el-table-column label="显示名" prop="label" width="140" />
        <el-table-column label="别名" prop="aliasText" />
      </el-table>
      <template #footer>
        <el-button size="small" @click="copyDialog = false">取消</el-button>
        <el-button size="small" type="primary" :disabled="copySelected.length === 0" :loading="copying" @click="confirmCopy">
          确认复制（{{ copySelected.length }} 条）
        </el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="uploadDialog"
      title="上传模板"
      width="min(92vw, 460px)"
      :close-on-click-modal="false"
      destroy-on-close
      @closed="onUploadDialogClosed"
    >
      <el-form ref="uploadFormRef" :model="uploadForm" :rules="uploadRules" label-width="96px" @submit.prevent>
        <el-form-item label="模板名称" prop="name">
          <el-input v-model="uploadForm.name" maxlength="60" placeholder="请输入模板名称" clearable />
        </el-form-item>
        <el-form-item label="类别 / 文种" prop="docType">
          <el-select v-model="uploadForm.docType" placeholder="请选择类别" style="width: 100%">
            <el-option v-for="o in TEMPLATE_DOC_TYPES" :key="o.value" :label="o.label" :value="o.value" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button size="small" :disabled="uploading" @click="uploadDialog = false">取消</el-button>
        <el-button size="small" type="primary" :loading="uploading" @click="confirmUploadTemplate">上传</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, defineComponent, h, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import PagePreview from '@/components/PagePreview.vue'
import { ElCheckbox, ElMessage, ElMessageBox } from 'element-plus'
import { Close } from '@element-plus/icons-vue'
import { PAGE_H_MM, PAGE_W_MM, dyOf as dyOfItem, findOverlaps, ridgeSideOf } from '@/utils/sealGeometry'
import { templateCategoryText } from '@/utils/archiveStatus'
import {
  createTemplate,
  detectLayoutFields,
  fetchPreviewBlob,
  getLayoutFields,
  getTemplateGrid,
  getFilePageCount,
  listSeals,
  listTemplates,
  saveLayoutFields,
  listFieldDict,
  saveFieldDict,
  copyTemplateDict,
  deleteFieldDict,
  deleteTemplate,
  listSealSchemes,
  saveSealScheme,
  deleteSealScheme,
  sealImage,
} from '@/api/document'

const templates = ref([])
const current = ref(null)
// —— 手机档：左侧模板栏收成按钮 + 抽屉；桌面保持原两栏 ——
const narrowMq = window.matchMedia('(max-width: 767px)')
const isNarrow = ref(narrowMq.matches)
const tplOpen = ref(false)
function onNarrowChange(e) {
  isNarrow.value = e.matches
  if (!e.matches) tplOpen.value = false
}
const grid = ref([])
const rows = ref([])
const tab = ref('fields')
const previewUrl = ref('')
/** 印章页单独的预览图（按页取图）；字段标注页仍固定第 1 页 */
const sealPreviewUrl = ref('')
const loading = ref(false)
const saving = ref(false)
const detecting = ref(false)
const uploading = ref(false)
const uploadDialog = ref(false)
const uploadFile = ref(null)
const uploadFormRef = ref(null)
const uploadForm = ref({ name: '', docType: 'CONTRACT' })
const uploadRules = {
  name: [{ required: true, message: '请输入模板名称', trigger: 'blur' }],
  docType: [{ required: true, message: '请选择类别', trigger: 'change' }],
}
const TEMPLATE_DOC_TYPES = [
  { label: '单证 · 合同', value: 'CONTRACT' },
  { label: '单证 · 提单', value: 'BL' },
  { label: '公文 · 通知', value: 'GW_通知' },
  { label: '公文 · 请示', value: 'GW_请示' },
  { label: '公文 · 函', value: 'GW_函' },
]
const seals = ref([])
const sealId = ref(null)
const savingSeal = ref(false)
const fieldsPreview = ref(null)
const sealPreview = ref(null)

// 印章规格：实务上就那几种，手拖大小既不直观也容易拖成非标准尺寸
const SEAL_SIZES = [
  { label: '公章', mm: 42 },
  { label: '财务专用章', mm: 40 },
  { label: '合同专用章', mm: 38 },
  { label: '法人章', mm: 20 },
]
const A4_WIDTH_MM = PAGE_W_MM
const A4_HEIGHT_MM = PAGE_H_MM
const sealSizeMm = ref(42)
const sealSizeMmCustom = ref(42)

/** 新加入的章先落在页面中下部，加入后自动选中，可直接拖或点「右下」 */
const DEFAULT_ITEM_POS = { xPct: 44, yPct: 60 }

/** 印章页预览的当前页号与总页数（总页数来自 B12 的 /page-count；未上线时按 1 页） */
const previewPage = ref(1)
const previewPages = ref(1)
/** 字段标注页的当前预览页（与印章页共用 /page-count 的总页数） */
const fieldsPage = ref(1)

const schemeTable = ref(null)
const schemeItems = ref([])
const selectedItemIndex = ref(-1)
const selectedItem = computed(() =>
  selectedItemIndex.value >= 0 ? schemeItems.value[selectedItemIndex.value] || null : null,
)

/** 每个印章图片自身的宽高比（高/宽）：圆/方章约 1，条章不是 */
const sealAspects = ref({})

function aspectOf(id) {
  return sealAspects.value[id] || 1
}

/** 章在页面上的高度百分比：宽 d、页面 210×297，按该章图片自身比例折算（公式在 sealGeometry） */
function dyOf(item) {
  return dyOfItem(item, aspectOf(item?.sealId))
}

/** 右侧 X/Y 绑定选中条目；没有选中时表单禁用，不再有第二份"全局位置" */
const selectedX = computed({
  get: () => Number(selectedItem.value?.xPct) || 0,
  set: (v) => {
    const item = selectedItem.value
    if (item) item.xPct = Number(v) || 0
  },
})
const selectedY = computed({
  get: () => Number(selectedItem.value?.yPct) || 0,
  set: (v) => {
    const item = selectedItem.value
    if (item) item.yPct = Number(v) || 0
  },
})

/**
 * X/Y 输入框的合法范围。
 * 骑缝的 x 范围必须放宽到 [-w/2, 100-w/2]：否则禁用态的数字框会把吸附后的
 * 90 夹回 80（Element Plus 在 modelValue 超过 max 时会回写 max）。
 */
const selectedMaxPercent = computed(() => {
  const item = selectedItem.value
  if (!item) return { x: 100, xMin: 0, y: 100 }
  const d = Number(item.diameterPct) || 0
  const ridge = ridgeSideOf(item) !== 'NONE'
  return {
    x: round2(ridge ? 100 - d / 2 : Math.max(0, 100 - d)),
    xMin: round2(ridge ? -d / 2 : 0),
    y: round2(Math.max(0, 100 - dyOf(item))),
  }
})

/** mm → 页面宽度的百分比 */
function mmToPct(mm) {
  return round2((Number(mm) || 0) / A4_WIDTH_MM * 100)
}

/** 把条目的 mm 规格同步到右侧下拉/输入框 */
function syncSizeFromItem(item) {
  const mm = Number(item.diameterMm) || Math.round(((Number(item.diameterPct) || 0) / 100) * A4_WIDTH_MM)
  sealSizeMmCustom.value = mm
  sealSizeMm.value = SEAL_SIZES.some((o) => o.mm === mm) ? mm : 0
}

function selectItem(idx) {
  const next = Math.min(Number(idx), schemeItems.value.length - 1)
  selectedItemIndex.value = next
  const row = next >= 0 ? schemeItems.value[next] : null
  // 表格高亮和画布描边共用这一个索引
  schemeTable.value?.setCurrentRow?.(row || undefined)
  if (row) syncSizeFromItem(row)
}

function onTableRowClick(row) {
  const idx = schemeItems.value.indexOf(row)
  if (idx >= 0) selectItem(idx)
}

/** 夹取：普通章整枚在页内；骑缝只放宽横向到页缝（松手再吸附） */
function clampItem(item) {
  if (!item) return
  const d = Number(item.diameterPct) || 0
  const dy = dyOf(item)
  if (ridgeSideOf(item) === 'NONE') {
    item.xPct = round2(clampRange(Number(item.xPct) || 0, 0, Math.max(0, 100 - d)))
  } else {
    item.xPct = round2(clampRange(Number(item.xPct) || 0, -d / 2, 100 - d / 2))
  }
  item.yPct = round2(clampRange(Number(item.yPct) || 0, 0, Math.max(0, 100 - dy)))
}

/** 骑缝横向吸附：RIGHT 中心落在右页缝（x = 100 - w/2），LEFT 落在左页缝（x = -w/2） */
function snapRidge(item) {
  if (!item) return
  const side = ridgeSideOf(item)
  if (side === 'NONE') return
  const d = Number(item.diameterPct) || 0
  item.xPct = round2(side === 'RIGHT' ? 100 - d / 2 : -d / 2)
}

function clampSelected() {
  clampItem(selectedItem.value)
}

function onSealSizeChange(mm) {
  if (mm > 0) {
    sealSizeMmCustom.value = mm
    applySealDiameter(mm)
  }
}

function applySealDiameter(mm) {
  const item = selectedItem.value
  if (!item) return
  const value = Number(mm) || Number(sealSizeMmCustom.value) || 42
  item.diameterPct = mmToPct(value)
  item.diameterMm = Math.round(Number(value))
  clampItem(item)
  // 骑缝改大小后仍要贴着页缝
  snapRidge(item)
}

/** 「右下」：A4 页边距 20mm；常量保留全精度，只在落点 round2 一次 */
const RIGHT_MARGIN_PCT = (20 / A4_WIDTH_MM) * 100
const BOTTOM_MARGIN_PCT = (20 / A4_HEIGHT_MM) * 100

function moveToBottomRight() {
  const item = selectedItem.value
  if (!item) return
  const d = Number(item.diameterPct) || 0
  if (ridgeSideOf(item) === 'NONE') {
    item.xPct = round2(100 - d - RIGHT_MARGIN_PCT)
  } else {
    // 骑缝横坐标由吸附决定，这里只把纵坐标放到底部
    snapRidge(item)
  }
  item.yPct = round2(100 - dyOf(item) - BOTTOM_MARGIN_PCT)
  clampItem(item)
}

/** 画布样式：offset 用来把骑缝的另一半画到相邻页（-100 / +100） */
function itemStyle(item, offset = 0) {
  return {
    left: (Number(item.xPct) || 0) + offset + '%',
    top: (Number(item.yPct) || 0) + '%',
    width: (Number(item.diameterPct) || 0) + '%',
    opacity: item.opacity ?? 0.9,
  }
}

function sealPreviewOf(id) {
  return seals.value.find((s) => s.id === id)?.preview || ''
}

/** 方案内同页重叠对：随拖动/改坐标/改规格实时重算（唯一真相仍在后端，这里只是提前提示） */
const overlaps = computed(() =>
  findOverlaps(schemeItems.value, sealAspects.value, (item) => sealName(item.sealId)),
)

/** 红框用：把重叠对摊平成条目下标 */
const overlapIndexes = computed(() => {
  const set = new Set()
  for (const o of overlaps.value) {
    set.add(o.aIndex)
    set.add(o.bIndex)
  }
  return set
})

function overlapMessage(o) {
  const page = Number(schemeItems.value[o.aIndex]?.page) || 1
  return `第 ${page} 页的「${o.names[0]}」和「${o.names[1]}」重叠了，挪开其中一个`
}

/** 画布只画当前页：本页条目 + 骑缝条目在相邻页露出的另一半（±100% 平移，由容器裁掉页外部分） */
const visibleSeals = computed(() => {
  const page = previewPage.value
  const out = []
  schemeItems.value.forEach((item, index) => {
    const p = Number(item.page) || 1
    const side = ridgeSideOf(item)
    if (p === page) out.push({ item, index, offset: 0, half: 'own' })
    if (side === 'RIGHT' && p + 1 === page) out.push({ item, index, offset: -100, half: 'next' })
    if (side === 'LEFT' && p - 1 === page) out.push({ item, index, offset: 100, half: 'prev' })
  })
  return out
})

function onSealMouseDown(event, s) {
  // 本批起两页都能拖：相邻页露出的那半块也参与拖动（只改 y，横坐标仍由页缝决定）
  startMove(event, s.index)
}

/** 开关：开 → 跨页（RIGHT，跨 page 与 page+1）；关 → 普通 */
function onRidgeToggle(row, on) {
  row.ridgeSide = on ? 'RIGHT' : 'NONE'
  row.ridge = on
  const idx = schemeItems.value.indexOf(row)
  if (idx >= 0) selectItem(idx)
  snapRidge(row)
  clampItem(row)
}

/** 表格里的页对区间：第 N–N+1 页 */
function ridgePairText(row) {
  const page = Number(row?.page) || 1
  return `第 ${page}–${page + 1} 页`
}

function ridgeWhy(row) {
  const page = Number(row?.page) || 1
  const last = previewPages.value || 1
  return page >= last ? '最后一页没有下一页，不能跨页' : ''
}

/** 选中跨页条目时的说明：一半在本页右缘，一半在下一页左缘 */
const ridgeHint = computed(() => {
  const item = selectedItem.value
  if (!item) return ''
  if (ridgeSideOf(item) === 'NONE') return ''
  const page = Number(item.page) || 1
  return `跨页：第 ${page} 页右缘 + 第 ${page + 1} 页左缘`
})

/** 量一下印章图片的高/宽，条章不能按 1:1 画 */
function measureAspect(src) {
  return new Promise((resolve) => {
    const img = new Image()
    img.onload = () => resolve(img.naturalWidth > 0 ? img.naturalHeight / img.naturalWidth : 1)
    img.onerror = () => resolve(1)
    img.src = src
  })
}

onMounted(async () => {
  window.addEventListener('keydown', onKeydown)
  narrowMq.addEventListener('change', onNarrowChange)
  await Promise.all([loadTemplates(), loadSeals()])
})

onUnmounted(() => {
  window.removeEventListener('keydown', onKeydown)
  narrowMq.removeEventListener('change', onNarrowChange)
})

async function loadTemplates({ autoSelect = true } = {}) {
  const res = await listTemplates()
  templates.value = res.data || []
  if (autoSelect && templates.value.length && !current.value) {
    await selectTemplate(templates.value[0])
  }
}

// —— 删模板：确认框里带「同时删除底稿文件」复选（默认不勾）——
const delWithFile = ref(false)

// 单独包成组件，勾选态才会跟着 delWithFile 重渲染（直接 h(ElCheckbox) 是一次性 VNode，勾了不变样）
const WithFileCheckbox = defineComponent({
  setup() {
    return () => h(ElCheckbox, {
      modelValue: delWithFile.value,
      'onUpdate:modelValue': (v) => { delWithFile.value = v },
    }, () => '同时删除底稿文件（彻底不可下载）')
  },
})

async function removeTemplate(t) {
  delWithFile.value = false
  try {
    await ElMessageBox.confirm(
      h('div', {}, [
        h('p', { style: 'margin: 0 0 12px; line-height: 1.6' }, `删除模板「${t.name}」？它的用印方案、布局字段、抽取任务会一起删除，不可恢复。`),
        h(WithFileCheckbox),
      ]),
      '删除模板',
      {
        type: 'warning',
        confirmButtonText: '删除',
        cancelButtonText: '取消',
        confirmButtonClass: 'el-button--danger',
      },
    )
  } catch { return }                                     // 取消 / 关闭：不发请求
  try {
    await deleteTemplate(t.id, delWithFile.value)
    ElMessage.success('模板已删除')
    // 删的正好是当前模板 → 右栏回空态，不自动跳到别的模板
    const wasCurrent = current.value?.id === t.id
    if (wasCurrent) current.value = null
    await loadTemplates({ autoSelect: !wasCurrent })
  } catch { /* 拦截器已把后端 msg 原样 toast（如「底稿被其他文件引用」），这里不重复弹 */ }
}

async function loadSeals() {
  const res = await listSeals()
  const list = res.data || []
  seals.value = await Promise.all(
    list.map(async (s) => {
      try {
        const blob = await sealImage(s.id)
        const preview = URL.createObjectURL(blob)
        // 多章画布按各自图片比例落点，量一次存起来
        sealAspects.value[s.id] = await measureAspect(preview)
        return { ...s, preview }
      } catch {
        return { ...s, preview: '' }
      }
    }),
  )
  // 印章下拉默认选第一个，省得每次都要先点开
  if (!sealId.value && seals.value.length) sealId.value = seals.value[0].id
}

async function selectTemplate(t) {
  tplOpen.value = false
  current.value = t
  rows.value = []
  grid.value = []
  previewUrl.value = ''
  sealPreviewUrl.value = ''
  await loadAll()
}

async function loadAll() {
  if (!current.value) return
  loading.value = true
  try {
    const [g, f] = await Promise.all([getTemplateGrid(current.value.id), getLayoutFields(current.value.id)])
    grid.value = g.data || []
    rows.value = (f.data || []).map((r) => splitContent({ ...r, bold: r.bold === 1 }))
    // 重新载入 = 回到已保存的状态，撤销栈清空
    undoStack.value = []
    selectedIndex.value = -1
    await loadPreview()
    await loadSealPageCount()
    await loadSealPreview()
    await loadSchemes()
    // 新模板还没有绑定时，先用规则跑一遍，给出默认字段
    if (rows.value.length === 0 && grid.value.length > 0) {
      await runDetect(true)
    }
  } finally {
    loading.value = false
  }
}

/** 规则识别：不调模型，建模板时跑一次即可 */
async function runDetect(silent = false) {
  if (!current.value) return
  detecting.value = true
  try {
    const res = await detectLayoutFields(current.value.id)
    const detected = (res.data || []).map((r) =>
      splitContent({
        ...r,
        bold: r.bold === 1,
        leftText: '',
        rightText: '',
        literalText: '',
      }),
    )
    if (detected.length === 0) {
      if (!silent) ElMessage.warning('没识别到字段，请手工新增')
      return
    }
    markUndo()
    rows.value = detected
    if (!silent) ElMessage.success('识别到 ' + detected.length + ' 个字段，确认后请点保存')
  } catch (e) {
    if (!silent) ElMessage.error(e?.response?.data?.msg || '识别失败')
  } finally {
    detecting.value = false
  }
}

async function loadPreview(page = fieldsPage.value) {
  try {
    const blob = await fetchPreviewBlob(current.value.docxFileId, page)
    if (previewUrl.value) URL.revokeObjectURL(previewUrl.value)
    previewUrl.value = URL.createObjectURL(blob)
  } catch {
    previewUrl.value = ''
  }
}

/** 字段标注翻页：只换预览图，不清空已填的字段行 */
async function onFieldsPageChange(page) {
  const max = previewPages.value || 1
  const next = Math.min(Math.max(1, Number(page) || 1), max)
  if (next === fieldsPage.value) return
  fieldsPage.value = next
  await loadPreview()
}

/** 总页数来自 B12 的 /page-count；接口未上线时按 1 页处理（翻页条不出现） */
async function loadSealPageCount() {
  previewPage.value = 1
  previewPages.value = 1
  fieldsPage.value = 1
  try {
    const res = await getFilePageCount(current.value.docxFileId)
    const n = Number(res?.data)
    if (Number.isFinite(n) && n > 0) previewPages.value = n
  } catch {
    // 契约为可选增强：失败就按单页
  }
}

/** 印章页预览按当前页取图；切页只换图，不清已配置条目 */
async function loadSealPreview() {
  if (!current.value) return
  try {
    const blob = await fetchPreviewBlob(current.value.docxFileId, previewPage.value)
    if (sealPreviewUrl.value) URL.revokeObjectURL(sealPreviewUrl.value)
    sealPreviewUrl.value = URL.createObjectURL(blob)
  } catch {
    sealPreviewUrl.value = ''
  }
}

async function onPreviewPageChange(page) {
  const max = previewPages.value || 1
  const next = Math.min(Math.max(1, Number(page) || 1), max)
  if (next === previewPage.value) return
  previewPage.value = next
  await loadSealPreview()
}

function tokenOf(row) {
  return row.fieldKey ? '${' + row.fieldKey + '}' : ''
}

/** 内容模板 → 左文字 / 右文字（或常量） */
function splitContent(row) {
  const tpl = row.contentTemplate || ''
  if (!row.fieldKey) {
    row.literalText = tpl
    row.leftText = ''
    row.rightText = ''
    return row
  }
  // 占位符的大小写可能与当前字段键不一致（历史数据存过 ${bookingNo}，字段键已统一小写），
  // 按不区分大小写匹配，否则会被当成"后置文字"再拼一遍，存成 ${a}${A}
  const escaped = row.fieldKey.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
  const pattern = new RegExp('\\$\\{\\s*' + escaped + '\\s*\\}', 'i')
  const hit = pattern.exec(tpl)
  if (!hit) {
    // 老数据或手误：整体当作后置文字，仍保证占位符存在
    row.leftText = ''
    row.rightText = tpl
    return row
  }
  row.leftText = tpl.slice(0, hit.index)
  // 同一字段的占位符只留一个，多出来的直接丢掉
  row.rightText = tpl.slice(hit.index + hit[0].length).replace(new RegExp(pattern.source, 'gi'), '')
  return row
}

/** 左文字 / 右文字 → 内容模板 */
function joinContent(row) {
  if (!row.fieldKey) {
    return row.literalText || ''
  }
  return (row.leftText || '') + tokenOf(row) + (row.rightText || '')
}

// ---------- 字段字典 ----------

const dictDialog = ref(false)
const dictRows = ref([])
const dictSaving = ref(false)
/** B26：本次弹窗里删掉、但还没提交到后端的条目 id */
const dictRemovedIds = ref([])
const dictTitle = computed(() => (current.value ? `字段字典 · ${current.value.name}` : '字段字典'))

async function openDict() {
  if (!current.value) return
  dictDialog.value = true
  dictRows.value = []
  dictRemovedIds.value = []
  try {
    const res = await listFieldDict({ templateId: current.value.id })
    dictRows.value = (res.data || []).map((d) => ({
      id: d.id,
      fieldKey: d.fieldKey,
      label: d.label,
      aliasText: parseAlias(d.synonyms).join(', '),
    }))
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '读取字典失败')
  }
}

function removeDictRow(index) {
  const row = dictRows.value[index]
  if (row?.id) dictRemovedIds.value.push(row.id)
  dictRows.value.splice(index, 1)
}

function parseAlias(json) {
  if (!json) return []
  try {
    const list = JSON.parse(json)
    return Array.isArray(list) ? list : []
  } catch {
    return String(json).split(/[,，;；]/).map((s) => s.trim()).filter(Boolean)
  }
}

function addDictRow() {
  dictRows.value.push({ id: null, fieldKey: '', label: '', aliasText: '' })
}

async function saveDict() {
  const templateId = current.value?.id
  if (!templateId) return
  const rows = dictRows.value.filter((r) => r.fieldKey && r.fieldKey.trim())
  const removed = [...dictRemovedIds.value]
  if (rows.length === 0 && removed.length === 0) {
    ElMessage.warning('至少填一个字段键')
    return
  }
  dictSaving.value = true
  try {
    // 先删（只删有 id 的行）；删除失败整体报错，不静默吞
    for (const id of removed) {
      await deleteFieldDict(id)
    }
    for (const row of rows) {
      const aliases = row.aliasText
        .split(/[,，;；]/)
        .map((s) => s.trim())
        .filter(Boolean)
      await saveFieldDict({
        templateId,
        fieldKey: row.fieldKey.trim(),
        label: row.label || row.fieldKey,
        synonyms: aliases,
      })
    }
    dictRemovedIds.value = []
    ElMessage.success('字典已保存，重新识别即可生效')
    dictDialog.value = false
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '保存失败')
  } finally {
    dictSaving.value = false
  }
}

// ---------- B26：从其他模板复制字典（逐条勾选 + 一次确认）----------

const copyDialog = ref(false)
const copyTarget = ref(null)
const copySourceId = ref(null)
const copySources = ref([])
const copyRows = ref([])
const copySelected = ref([])
const copying = ref(false)
const copyTitle = computed(() => `从其他模板复制字段字典${copyTarget.value ? ` · ${copyTarget.value.name}` : ''}`)

function openCopyDialog(target) {
  if (!target?.id) return
  copyTarget.value = target
  copySourceId.value = null
  copyRows.value = []
  copySelected.value = []
  copySources.value = templates.value.filter((t) => t.id !== target.id)
  copyDialog.value = true
}

async function loadCopySource(sourceId) {
  copyRows.value = []
  copySelected.value = []
  if (!sourceId) return
  try {
    const res = await listFieldDict({ templateId: sourceId })
    copyRows.value = (res.data || []).map((d) => ({
      id: d.id,
      fieldKey: d.fieldKey,
      label: d.label,
      aliasText: parseAlias(d.synonyms).join(', '),
    }))
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '读取源模板字典失败')
  }
}

function onCopySelect(rows) {
  copySelected.value = rows || []
}

async function confirmCopy() {
  const target = copyTarget.value
  const sourceId = copySourceId.value
  if (!target?.id || !sourceId || copySelected.value.length === 0) return
  const count = copySelected.value.length
  try {
    await ElMessageBox.confirm(
      `将把 ${count} 条字段字典复制到「${target.name}」，确定继续？`,
      '复制字段字典',
      { type: 'warning', confirmButtonText: '确认', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  copying.value = true
  try {
    const res = await copyTemplateDict(target.id, sourceId, {
      selectedIds: copySelected.value.map((r) => r.id),
      confirm: true,
    })
    const r = res.data || {}
    const skipped = Number(r.skipped) || 0
    const extra = skipped > 0 ? '（跳过的条目：字段名对不上或键冲突）' : ''
    ElMessage.success(`新增 ${Number(r.copied) || 0} 条 / 并入 ${Number(r.merged) || 0} 条 / 跳过 ${skipped} 条${extra}`)
    copyDialog.value = false
    if (current.value?.id === target.id) await openDict()
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '复制失败')
  } finally {
    copying.value = false
  }
}
// ---------- 预览（缩放/平移交给 PagePreview 组件） ----------

/** 有纸面坐标才算能画框：四项齐全。拿不到位置的锚点后端退回结构绑定（CELL），坐标为空 */
function hasCoord(row) {
  return row.xPct != null && row.yPct != null && row.wPct != null && row.hPct != null
}

/** 当前预览页上要画的锚点：有纸面坐标的才算 */
const anchorsOnPage = computed(() =>
  rows.value
    .map((r, i) => ({ ...r, index: i, no: i + 1, key: r.id || 'row-' + i }))
    .filter((r) => hasCoord(r))
    .filter((r) => (r.page == null ? 1 : r.page) === fieldsPage.value),
)

/** 未定位的行（1 起的行号 + 行）：表格里标出来、预览上方计数，绝不伪造坐标 */
const unlocatedRows = computed(() =>
  rows.value
    .map((r, i) => ({ no: i + 1, row: r }))
    .filter((it) => !hasCoord(it.row)),
)

const selectedIndex = ref(-1)

// ---------- 撤销：以"保存"为基准 ----------
// 保存 = 落盘，之后栈清空，所以最多只能退回上一次保存时的样子；
// 不做重做，撤回去就回不来了（用户明确要求"不能撤回撤回"）。
const undoStack = ref([])
const UNDO_LIMIT = 50

function snapshotRows() {
  return JSON.parse(JSON.stringify(rows.value))
}

/** 改动发生之前调用一次，压入改动前的快照 */
function markUndo() {
  undoStack.value.push(snapshotRows())
  if (undoStack.value.length > UNDO_LIMIT) {
    undoStack.value.shift()
  }
}

const canUndo = computed(() => undoStack.value.length > 0)

function undo() {
  if (!undoStack.value.length) {
    ElMessage.info('没有可撤回的操作：已经退回到上次保存的状态')
    return
  }
  rows.value = undoStack.value.pop()
  if (selectedIndex.value >= rows.value.length) {
    selectedIndex.value = rows.value.length - 1
  }
}

/** 删除一条；后面的序号自动继承（序号按数组顺序生成） */
function deleteAt(index) {
  if (index < 0 || index >= rows.value.length) return
  markUndo()
  const [removed] = rows.value.splice(index, 1)
  selectedIndex.value = rows.value.length ? Math.min(index, rows.value.length - 1) : -1
  ElMessage.success(`已删除「${removed.fieldKey || removed.label || '未命名字段'}」`)
}

function deleteSelected() {
  if (selectedIndex.value < 0) {
    ElMessage.info('先点一个框或一行，再按 Delete')
    return
  }
  deleteAt(selectedIndex.value)
}

/** 焦点在输入框里时交给浏览器自己处理，别抢 Ctrl+Z 和退格 */
function isTypingTarget(target) {
  if (!target) return false
  const tag = target.tagName
  return tag === 'INPUT' || tag === 'TEXTAREA' || target.isContentEditable
}

function onKeydown(e) {
  if (e.key === 'Escape' && tplOpen.value) {
    tplOpen.value = false
    return
  }
  const ctrl = e.ctrlKey || e.metaKey
  const key = (e.key || '').toLowerCase()
  if (ctrl && key === 's') {
    e.preventDefault()
    if (!saving.value) save()
    return
  }
  if (ctrl && key === 'z' && !e.shiftKey) {
    if (isTypingTarget(e.target)) return
    e.preventDefault()
    undo()
    return
  }
  if ((e.key === 'Delete' || e.key === 'Backspace') && !isTypingTarget(e.target)) {
    if (selectedIndex.value < 0) return
    e.preventDefault()
    deleteSelected()
  }
}

function anchorStyle(a) {
  return {
    left: a.xPct + '%',
    top: a.yPct + '%',
    width: a.wPct + '%',
    height: a.hPct + '%',
  }
}

function boxTitle(a) {
  const name = (a.fieldKey || '未指定字段') + ' · ' + (a.label || '')
  return a.bindType === 'BOX'
    ? name + '（按此位置绘制，可拖动 / 右下角缩放）'
    : name + '（结构锚点：生成按文档结构走，拖动只移动预览框）'
}

/** 结构锚点第一次被拖动时提示一次，避免"拖了以为生成变了" */
let structureWarningShown = false

function selectRow(index) {
  selectedIndex.value = index
}

function rowClassName({ row }) {
  const cls = []
  if (rows.value.indexOf(row) === selectedIndex.value) cls.push('row-active')
  if (!hasCoord(row)) cls.push('row-unlocated')
  return cls.join(' ')
}

/** 点表格行 = 定位预览：有坐标就跳到该行所在页并滚到框，没有坐标只选中并说清原因 */
async function onRowClick(row) {
  const index = rows.value.indexOf(row)
  selectedIndex.value = index
  if (!hasCoord(row)) {
    ElMessage.info(`第 ${index + 1} 行没有纸面位置（结构绑定），无法在预览中定位`)
    return
  }
  const page = row.page == null ? 1 : row.page
  if (page !== fieldsPage.value) await onFieldsPageChange(page)
  await nextTick()
  const box = document.querySelector('.preview-side .anchor-box.active')
  if (box) box.scrollIntoView({ block: 'center' })
}

/** 边缘判定：像素阈值，且不超过框的 1/3，保证小框中间还留得住"移动" */
const EDGE_PX = 6

function edgeDir(rect, clientX, clientY) {
  const px = clientX - rect.left
  const py = clientY - rect.top
  const ex = Math.min(EDGE_PX, rect.width / 3)
  const ey = Math.min(EDGE_PX, rect.height / 3)
  let dir = ''
  if (py <= ey) dir += 'n'
  else if (py >= rect.height - ey) dir += 's'
  if (px <= ex) dir += 'w'
  else if (px >= rect.width - ex) dir += 'e'
  return dir
}

const CURSORS = {
  n: 'ns-resize', s: 'ns-resize', w: 'ew-resize', e: 'ew-resize',
  nw: 'nwse-resize', se: 'nwse-resize', ne: 'nesw-resize', sw: 'nesw-resize',
}

/** 悬停时按位置换光标，代替可见手柄 */
function onBoxHover(event) {
  const el = event.currentTarget
  const dir = edgeDir(el.getBoundingClientRect(), event.clientX, event.clientY)
  el.style.cursor = CURSORS[dir] || 'move'
}

/** 靠边=改大小（单边/角），中间=整体移动 */
function onBoxMouseDown(event, a) {
  if (a.bindType !== 'BOX' && !structureWarningShown) {
    structureWarningShown = true
    ElMessage.warning('这是结构锚点：拖动只移动预览框，生成位置仍由文档结构决定')
  }
  const dir = edgeDir(event.currentTarget.getBoundingClientRect(), event.clientX, event.clientY)
  if (dir) {
    startResize(event, a, dir)
  } else {
    startDrag(event, a)
  }
}

function startDrag(event, a) {
  selectRow(a.index)
  const row = rows.value[a.index]
  const preview = fieldsPreview.value
  // 用"指针在页面坐标系里的百分比"做基准：自动滚屏时画布在动，这个值也会变，
  // 框才会跟着画面一起长，而不是被屏幕落下
  const from = (preview && preview.toPercent(event)) || { xPct: 0, yPct: 0 }
  const ox = Number(row.xPct) || 0
  const oy = Number(row.yPct) || 0
  const w = Number(row.wPct) || 10
  const h = Number(row.hPct) || 2

  // 真动了才记快照：只点一下不该占一格撤销
  let marked = false
  const onMove = (e) => {
    const to = preview && preview.toPercent(e)
    if (!to) return
    if (!marked) {
      markUndo()
      marked = true
    }
    const d = { dxPct: to.xPct - from.xPct, dyPct: to.yPct - from.yPct }
    const dx = d.dxPct
    const dy = d.dyPct
    row.xPct = clampRange(round2(ox + dx), 0, Math.max(0, 100 - w))
    row.yPct = clampRange(round2(oy + dy), 0, Math.max(0, 100 - h))
  }
  const onUp = () => {
    window.removeEventListener('mousemove', onMove)
    window.removeEventListener('mouseup', onUp)
    preview?.stopEdgeScroll?.()
  }
  window.addEventListener('mousemove', onMove)
  window.addEventListener('mouseup', onUp)
  preview?.startEdgeScroll?.()
}

function startResize(event, a, dir = 'se') {
  selectRow(a.index)
  const row = rows.value[a.index]
  const preview = fieldsPreview.value
  const from = (preview && preview.toPercent(event)) || { xPct: 0, yPct: 0 }
  const ow = Number(row.wPct) || 10
  const oh = Number(row.hPct) || 2
  const ox = Number(row.xPct) || 0
  const oy = Number(row.yPct) || 0
  const MIN_W = 2
  const MIN_H = 1

  let marked = false
  const onMove = (e) => {
    const to = preview && preview.toPercent(e)
    if (!to) return
    if (!marked) {
      markUndo()
      marked = true
    }
    const d = { dxPct: to.xPct - from.xPct, dyPct: to.yPct - from.yPct }
    let x = ox
    let y = oy
    let w = ow
    let h = oh
    // 东边：只改宽；西边：改宽并把左边推出去
    if (dir.includes('e')) {
      w = clampRange(round2(ow + d.dxPct), MIN_W, 100 - ox)
    } else if (dir.includes('w')) {
      w = clampRange(round2(ow - d.dxPct), MIN_W, ox + ow)
      x = round2(ox + ow - w)
    }
    // 南边：只改高；北边：改高并把上边推出去
    if (dir.includes('s')) {
      h = clampRange(round2(oh + d.dyPct), MIN_H, 100 - oy)
    } else if (dir.includes('n')) {
      h = clampRange(round2(oh - d.dyPct), MIN_H, oy + oh)
      y = round2(oy + oh - h)
    }
    row.xPct = x
    row.yPct = y
    row.wPct = w
    row.hPct = h
  }
  const onUp = () => {
    window.removeEventListener('mousemove', onMove)
    window.removeEventListener('mouseup', onUp)
    preview?.stopEdgeScroll?.()
  }
  window.addEventListener('mousemove', onMove)
  window.addEventListener('mouseup', onUp)
  preview?.startEdgeScroll?.()
}

function clampRange(v, min, max) {
  return Math.min(max, Math.max(min, v))
}

function round2(v) {
  return Math.round(v * 100) / 100
}

/** 自由版式才需要坐标框：新增一条空框，拖到位置上再指定字段 */
function addBoxRow() {
  markUndo()
  rows.value.push({
    fieldKey: '',
    label: '',
    bindType: 'BOX',
    t: null,
    r: null,
    c: null,
    charStart: null,
    charLen: null,
    page: fieldsPage.value,
    xPct: 40,
    yPct: 50,
    wPct: 22,
    hPct: 3,
    lineRows: 1,
    fontSize: 12,
    align: 'LEFT',
    color: '#000000',
    bold: false,
    leftText: '',
    rightText: '',
    literalText: '',
    contentTemplate: '',
  })
  selectedIndex.value = rows.value.length - 1
}

function resetView() {
  fieldsPreview.value?.reset()
}

async function save() {
  const unassigned = rows.value.filter((r) => !r.fieldKey || !r.fieldKey.trim())
  if (unassigned.length > 0) {
    ElMessage.warning(`有 ${unassigned.length} 条还没指定字段，保存后这些位置不会生成内容`)
  }
  saving.value = true
  try {
    const payload = rows.value.map((r) => {
      // aiSuggested 是识别/编辑期间的瞬时标记，不入库也不发给后端
      const { aiSuggested, ...rest } = r
      return {
        ...rest,
        contentTemplate: joinContent(r),
        bold: r.bold ? 1 : 0,
        // 坐标对所有锚点都保留：CELL/TEXT 不靠它写回，但预览上要画框
        xPct: r.xPct,
        yPct: r.yPct,
        wPct: r.wPct,
        hPct: r.hPct,
        // CELL / TEXT 都要带位置；BOX 只认百分比
        t: r.bindType === 'BOX' ? null : r.t,
        r: r.bindType === 'BOX' ? null : r.r,
        c: r.bindType === 'BOX' || r.bindType === 'TEXT' && r.t < 0 ? null : r.c,
        charStart: r.bindType === 'TEXT' ? r.charStart : null,
        charLen: r.bindType === 'TEXT' ? r.charLen : null,
        lineRows: r.lineRows || 1,
      }
    })
    await saveLayoutFields(current.value.id, payload)
    // 保存即基准：撤不回到这次保存之前
    undoStack.value = []
    // 保存 = 键已确认进模板，AI 小标全部消失（保存失败不会走到这里）
    rows.value.forEach((r) => { r.aiSuggested = false })
    ElMessage.success('绑定已保存')
    await loadAll()
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '保存失败')
  } finally {
    saving.value = false
  }
}

/** 选完 docx 先填名称与类别，确认后才真正上传 */
function onTemplateFileChange(file) {
  if (!file?.raw) return
  uploadFile.value = file.raw
  uploadForm.value = {
    name: String(file.name || '').replace(/\.docx$/i, ''),
    docType: 'CONTRACT',
  }
  uploadDialog.value = true
  nextTick(() => uploadFormRef.value?.clearValidate?.())
}

function onUploadDialogClosed() {
  uploadFile.value = null
  uploadForm.value = { name: '', docType: 'CONTRACT' }
  uploadFormRef.value?.resetFields?.()
}

async function confirmUploadTemplate() {
  if (!uploadFile.value) return
  try {
    await uploadFormRef.value?.validate()
  } catch {
    return
  }
  const name = String(uploadForm.value.name || '').trim()
  if (!name) {
    ElMessage.warning('请输入模板名称')
    return
  }
  const docType = uploadForm.value.docType || 'CONTRACT'
  uploading.value = true
  try {
    const res = await createTemplate(uploadFile.value, { code: `TPL-${Date.now()}`, name, docType })
    uploadDialog.value = false
    uploadFile.value = null
    ElMessage.success('模板已上传')
    current.value = null
    await loadTemplates()
    // B26：新模板只问一次要不要从其他模板复制字典（问过之后不再追问）
    const created = (res?.data?.id ? res.data : templates.value.find((t) => t.name === name))
    if (created?.id) {
      const yes = await ElMessageBox.confirm(
        `是否为「${name}」从其他模板复制字段字典？`,
        '字段字典',
        { type: 'info', confirmButtonText: '是', cancelButtonText: '否' },
      ).then(() => true).catch(() => false)
      if (yes) openCopyDialog(created)
    }
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '上传失败')
  } finally {
    uploading.value = false
  }
}

/** 组件已经把点击位置换算成百分比；有选中条目就把它移到点击处，没有就不动 */
function placeSeal(point) {
  if (!point) return
  const item = selectedItem.value
  if (!item) return
  item.xPct = point.xPct - (Number(item.diameterPct) || 0) / 2
  item.yPct = point.yPct - dyOf(item) / 2
  clampItem(item)
  snapRidge(item)
}

function startMove(event, idx) {
  selectItem(idx)
  const item = schemeItems.value[idx]
  const preview = sealPreview.value
  if (!item || !preview) return
  const sx = event.clientX
  const sy = event.clientY
  const ox = Number(item.xPct) || 0
  const oy = Number(item.yPct) || 0
  const onMove = (e) => {
    const d = preview.deltaPercent(e.clientX - sx, e.clientY - sy)
    // 跨页章横向由页缝决定：拖动只改纵向，两页的副本共用一个 yPct
    if (ridgeSideOf(item) === 'NONE') item.xPct = ox + d.dxPct
    item.yPct = oy + d.dyPct
    clampItem(item)
  }
  const onUp = () => {
    window.removeEventListener('mousemove', onMove)
    window.removeEventListener('mouseup', onUp)
    // 骑缝松手吸附到页缝
    snapRidge(item)
    preview?.stopEdgeScroll?.()
  }
  window.addEventListener('mousemove', onMove)
  window.addEventListener('mouseup', onUp)
}

function clamp(v, ...rest) {
  return Math.max(0, Math.min(100, Math.round(v)))
}

// ---------- 印章方案（一个模板多套印章组合） ----------
const schemes = ref([])
const schemeId = ref(null)
const schemeName = ref('')

/** 后端 getXPct 序列化出来是 "xpct"，老数据 diameterPct 还可能为空：载入时统一兜底 */
function normalizeItem(raw) {
  const xPct = Number(raw.xPct ?? raw.xpct)
  const yPct = Number(raw.yPct ?? raw.ypct)
  const diameterMm = Number(raw.diameterMm) || 0
  const diameterPct = Number(raw.diameterPct) > 0 ? Number(raw.diameterPct) : mmToPct(diameterMm || 42)
  let ridgeSide = ridgeSideOf(raw)
  // B20：严格五五分，(P, LEFT) 等价于 (P-1, RIGHT)。载入即归一，保存后自然落成新形态（零迁移）
  let page = Number(raw.page) || 1
  if (ridgeSide === 'LEFT') {
    ridgeSide = 'RIGHT'
    page = Math.max(1, page - 1)
  }
  // 骑缝横坐标由页缝决定：老数据只存了 ridge=1，xPct 可能是任意值，载入时归位
  let x = Number.isFinite(xPct) ? xPct : 0
  if (ridgeSide === 'RIGHT') x = round2(100 - diameterPct / 2)
  else if (ridgeSide === 'LEFT') x = round2(-diameterPct / 2)
  return {
    ...raw,
    page,
    xPct: x,
    yPct: Number.isFinite(yPct) ? yPct : 0,
    diameterPct,
    diameterMm: diameterMm || Math.round((diameterPct / 100) * A4_WIDTH_MM),
    ridgeSide,
    // 兼容旧后端：ridge 布尔继续双写
    ridge: ridgeSide !== 'NONE',
  }
}

async function loadSchemes() {
  if (!current.value) return
  const res = await listSealSchemes(current.value.id)
  schemes.value = res.data || []
  if (schemes.value.length === 0) {
    schemeId.value = null
    schemeName.value = ''
    schemeItems.value = []
    selectItem(-1)
    return
  }
  const keep = schemes.value.find((s) => s.id === schemeId.value) || schemes.value[0]
  schemeId.value = keep.id
  schemeName.value = keep.name
  schemeItems.value = (keep.items || []).map(normalizeItem)
  selectItem(-1)
}

function newScheme() {
  schemeId.value = null
  schemeName.value = ''
  schemeItems.value = []
  selectItem(-1)
  ElMessage.info('填方案名、选印章和位置，再点「加入本方案」')
}

function onSchemeChange() {
  loadSchemes()
}

function sealName(id) {
  return seals.value.find((s) => s.id === id)?.name || ('印章 ' + id)
}

function addSealToScheme() {
  if (!sealId.value) {
    ElMessage.warning('先选印章')
    return
  }
  const mm = Number(sealSizeMmCustom.value) || 42
  schemeItems.value.push({
    sealId: sealId.value,
    page: previewPage.value || 1,
    xPct: DEFAULT_ITEM_POS.xPct,
    yPct: DEFAULT_ITEM_POS.yPct,
    diameterPct: mmToPct(mm),
    diameterMm: Math.round(mm),
    opacity: 0.9,
    ridgeSide: 'NONE',
    ridge: false,
  })
  // 加入后直接选中，右侧表单立刻能改它
  selectItem(schemeItems.value.length - 1)
}

function removeItem(idx) {
  const wasSelected = idx === selectedItemIndex.value
  schemeItems.value.splice(idx, 1)
  if (!schemeItems.value.length) {
    selectItem(-1)
  } else if (wasSelected) {
    selectItem(Math.min(idx, schemeItems.value.length - 1))
  } else if (idx < selectedItemIndex.value) {
    selectItem(selectedItemIndex.value - 1)
  } else {
    selectItem(selectedItemIndex.value)
  }
}

async function removeScheme() {
  if (!schemeId.value) return
  try {
    await deleteSealScheme(schemeId.value)
    ElMessage.success('方案已删除')
    schemeId.value = null
    await loadSchemes()
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '删除失败')
  }
}

async function saveSeal() {
  if (!current.value) return
  // 先算重叠：能提前拦就不发请求（后端 03 仍会拒绝，这里只是把提示提前）
  const overlap = overlaps.value[0]
  if (overlap) {
    ElMessage.error(overlapMessage(overlap))
    return
  }
  if (!schemeName.value.trim()) {
    ElMessage.warning('先填方案名')
    return
  }
  if (schemeItems.value.length === 0) {
    ElMessage.warning('这套方案还没有印章')
    return
  }
  savingSeal.value = true
  try {
    const res = await saveSealScheme({
      templateId: current.value.id,
      id: schemeId.value,
      name: schemeName.value.trim(),
      items: schemeItems.value.map((i) => ({
        sealId: i.sealId,
        page: i.page || 1,
        xPct: i.xPct,
        yPct: i.yPct,
        diameterPct: i.diameterPct,
        diameterMm: i.diameterMm,
        opacity: i.opacity ?? 0.9,
        ridgeSide: ridgeSideOf(i),
        // 兼容旧后端（12 批之后以 ridgeSide 为准，ridge 双写）
        ridge: ridgeSideOf(i) !== 'NONE',
      })),
    })
    schemeId.value = res.data.id
    ElMessage.success('方案已保存')
    await loadSchemes()
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '保存失败')
  } finally {
    savingSeal.value = false
  }
}
</script>

<style scoped>
.doc-settings {
  padding: 4px;
  /* 撑满 el-main（el-main 自带 overflow:auto），页面本身不再滚动 */
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  overflow: hidden;
}
/* 三栏都跟着可视高度走：左模板列表、中预览、右表格各自内部滚动 */
.doc-settings > .el-row {
  flex: 1;
  min-height: 0;
}
.doc-settings > .el-row > .el-col {
  height: 100%;
}
.doc-settings > .el-row > .el-col > .el-card {
  height: 100%;
  display: flex;
  flex-direction: column;
}
.doc-settings > .el-row > .el-col > .el-card > :deep(.el-card__body) {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}
.doc-settings :deep(.el-tabs) {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}
.doc-settings :deep(.el-tabs__content) {
  flex: 1;
  min-height: 0;
}
.doc-settings :deep(.el-tab-pane) {
  height: 100%;
  /* el-row 的 gutter 会留 -8px 外边距，用 auto 会多出一条横向滚动条 */
  overflow: hidden;
}
.pane-fields,
.pane-seal {
  overflow: hidden;
}
.pane-fields > .el-row,
.pane-seal > .el-row {
  height: 100%;
}
.pane-fields > .el-row > .el-col,
.pane-seal > .el-row > .el-col {
  height: 100%;
  display: flex;
  flex-direction: column;
  min-height: 0;
}
.preview-side {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}
/* 预览组件自己带 max-height:72vh，这里改成吃满剩余空间 */
.preview-side :deep(.pp-box) {
  flex: 1;
  min-height: 0;
  max-height: none;
}
.preview-side .ridge-hint {
  flex: none;
  margin: 6px 0 0;
}
.fields-side {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}
.seal-side {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}
.seal-side .toolbar {
  flex: none;
}
.seal-side .table-wrap {
  flex: 1;
  min-height: 0;
  overflow: hidden;
}
.fields-side .toolbar {
  flex: none;
}
/* 表格在框里滚，表头固定，不再把整页撑长 */
.table-wrap {
  flex: 1;
  min-height: 0;
  overflow: hidden;
}
.head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.tpl-items {
  flex: 1;
  min-height: 0;
  max-height: none;
  overflow: auto;
}
.tpl-item {
  position: relative;
  padding: 8px 30px 8px 10px;                 /* 右侧留位给 ✕，模板名不被压住 */
  border-radius: 4px;
  cursor: pointer;
  border: 1px solid transparent;
}
.tpl-item:hover {
  background: #f5f7fa;
}
.tpl-item.active {
  background: #ecf5ff;
  border-color: #a0cfff;
}
.tpl-del {
  position: absolute;
  top: 2px;
  right: 2px;
  padding: 2px 4px;
  height: auto;
  color: #c0c4cc;
}
.tpl-del:hover {
  color: #f56c6c;
}
.tpl-item .name {
  font-size: 14px;
  font-weight: 600;
}
.tpl-item .sub {
  font-size: 12px;
  color: #909399;
}
.preview-box {
  border: 1px solid #ebeef5;
  background: #fafafa;
  max-height: 72vh;
  overflow: auto;
}
.preview-box img {
  width: 100%;
  display: block;
}
/* 预览图与红框放在同一个缩放容器里，框才会跟着缩放/平移 */
.preview-transform {
  position: relative;
  display: inline-block;
  width: 100%;
}
.anchor-box {
  position: absolute;
  border: 1.5px solid #f56c6c;
  background: rgba(245, 108, 108, 0.12);
  box-sizing: border-box;
  cursor: move;
}
/* 悬停时抬到最上层：否则相邻框会盖住手柄，看起来"只能移动不能改大小" */
.anchor-box:hover {
  z-index: 7;
}
.anchor-box.readonly {
  cursor: move;
  border-style: dashed;
}
.anchor-box.active {
  border-color: #409eff;
  background: rgba(64, 158, 255, 0.18);
  box-shadow: 0 0 0 1px #409eff;
  z-index: 5;
}
.anchor-box.inactive {
  border-color: #909399;
  background: rgba(144, 147, 153, 0.12);
}
.anchor-box.inactive.active {
  border-color: #409eff;
}
/* 命中区由 JS 按像素算，这里不再需要 DOM 层 */
.z-nw {
  left: 0;
  top: 0;
  cursor: nwse-resize;
}
.z-ne {
  right: 0;
  top: 0;
  cursor: nesw-resize;
}
.z-sw {
  left: 0;
  bottom: 0;
  cursor: nesw-resize;
}
.z-se {
  right: 0;
  bottom: 0;
  cursor: nwse-resize;
}
/* 悬停时给个淡淡的提示，平时不抢眼 */
.anchor-box:hover {
  border-color: #409eff;
}
.anchor-no {
  position: absolute;
  left: -1px;
  top: -14px;
  font-size: 10px;
  line-height: 12px;
  color: #fff;
  background: #f56c6c;
  padding: 0 3px;
  border-radius: 2px;
}
.anchor-box.inactive .anchor-no {
  background: #909399;
}
/* 表格里选中的行与预览上的框联动 */
:deep(.row-active) {
  background: #ecf5ff !important;
}
.ph {
  height: 200px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #c0c4cc;
  font-size: 12px;
}
.ph.big {
  height: 380px;
}
.dict-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 8px;
}
.toolbar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 8px;
}
.axis-label,
.dict-note {
  color: #909399;
  font-size: 12px;
}
.content-cell {
  display: flex;
  align-items: center;
  gap: 4px;
}
.content-cell .el-input {
  flex: 1;
}
.token {
  flex: none;
  padding: 0 10px;
  line-height: 24px;
  background: #ecf5ff;
  border: 1px dashed #409eff;
  border-radius: 4px;
  color: #1f2d3d;
  font-size: 13px;
  font-weight: 700;
  letter-spacing: 1px;
  white-space: nowrap;
  user-select: none;
}
.token.unbound {
  background: #fafafa;
  border-color: #dcdfe6;
  color: #c0c4cc;
}
.pos-mini {
  font-size: 11px;
  color: #909399;
  margin-top: 2px;
}
/* 结构绑定、没有纸面坐标的行：位置列显示灰字，行整体弱化（不是让人填四个框） */
.pos-unlocated {
  font-size: 12px;
  color: #c0c4cc;
  line-height: 24px;
}
:deep(.row-unlocated) td {
  color: #a8abb2;
}
:deep(.row-unlocated) {
  background: #fafafa;
}
/* 未定位计数：预览上方一行灰字，紧挨翻页条那侧 */
.locate-tip {
  flex: none;
  margin: 0 0 6px;
  color: #909399;
  font-size: 12px;
}
.key-cell {
  display: flex;
  align-items: center;
}
.key-cell .el-input {
  flex: 1;
  min-width: 0;
}
.ai-tip {
  color: #f56c6c;
  font-size: 11px;
  margin-left: 4px;
  line-height: 1;
}
.box-inputs {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 4px;
}
.box-inputs :deep(.el-input-number) {
  width: 100%;
}
/* 四列挤在一起，去掉默认内边距，5 位小数才不会被截成 55.6 */
.box-inputs :deep(.el-input__wrapper) {
  padding: 0 4px;
}
.box-inputs :deep(.el-input__inner) {
  text-align: center;
}
/* 样式弹层：标签定宽、控件占满剩余，行距一致 */
.style-panel {
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.style-panel .sp-row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 6px 0;
}
.style-panel .sp-row > span {
  flex: 0 0 40px;
  font-size: 13px;
  color: #606266;
  white-space: nowrap;
}
.style-panel .sp-row > :deep(.el-input-number),
.style-panel .sp-row > :deep(.el-select) {
  flex: 1;
  min-width: 0;
  width: auto;
}
.style-panel :deep(.el-input-number .el-input__inner) {
  text-align: center;
}
.style-panel :deep(.el-checkbox) {
  margin-right: 0;
}
.seal-canvas {
  position: relative;
  border: 1px solid #ebeef5;
  background: #fff;
  cursor: crosshair;
  user-select: none;
}
.page-img {
  width: 100%;
  display: block;
  pointer-events: none;
}
.seal-xy {
  display: flex;
  align-items: center;
  gap: 6px;
}
.seal-xy :deep(.el-input-number) {
  width: 96px;
}
.seal-layer {
  position: absolute;
  inset: 0;
  overflow: hidden;
  /* 只让印章本身接收事件；空白点击仍交给 PagePreview 的"点一下定位" */
  pointer-events: none;
}
.seal-on-page {
  position: absolute;
  cursor: move;
  opacity: 0.9;
  outline: 2px dashed transparent;
  outline-offset: 2px;
  pointer-events: auto;
}
.seal-on-page.active {
  outline-color: #409eff;
  filter: drop-shadow(0 0 3px rgba(64, 158, 255, 0.9));
}
/* 重叠：红色虚线描边；和 .active 同时出现时靠蓝色投影区分"选中" */
.seal-on-page.overlap {
  outline-color: #f56c6c;
}
.ridge-cell {
  display: flex;
  align-items: center;
  gap: 6px;
}
.ridge-pair {
  color: #606266;
  font-size: 12px;
  white-space: nowrap;
}
.ridge-hint {
  color: #e6a23c;
  font-size: 12px;
}
.ridge-why {
  color: #909399;
  font-size: 11px;
  line-height: 1.4;
  margin-top: 2px;
}

/* ============ 手机档（<768）============ */
.tpl-trigger-bar {
  display: none;
}

@media (max-width: 767px) {
  /* 模板栏：从左侧列表变成按钮 + 抽屉 */
  .tpl-trigger-bar {
    display: block;
    margin-bottom: 10px;
    flex: none;
  }
  .tpl-trigger {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
    width: 100%;
    min-height: 44px;
    padding: 0 15px;
    background: #fff;
    border: 1px solid #dcdfe6;
    border-radius: 4px;
    color: #606266;
    font-size: 14px;
    text-align: left;
    cursor: pointer;
  }
  .tpl-trigger-label {
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .tpl-trigger-hint {
    flex: none;
    color: #909399;
    font-size: 12px;
  }

  .tpl-mask {
    position: fixed;
    inset: 0;
    z-index: 2000;
    background: rgba(0, 0, 0, 0.45);
  }

  .doc-settings > .el-row > .tpl-col {
    position: fixed;
    top: 0;
    left: 0;
    bottom: 0;
    z-index: 2001;
    width: 280px !important;
    max-width: 280px !important;
    height: 100% !important;
    padding: 0 !important;
    transform: translateX(-100%);
    transition: transform 0.25s ease;
    box-shadow: 0 0 24px rgba(0, 0, 0, 0.35);
  }
  .doc-settings > .el-row > .tpl-col.is-open {
    transform: translateX(0);
  }
  .doc-settings > .el-row > .tpl-col > .el-card {
    height: 100%;
    border-radius: 0;
  }

  /* 内容吃掉模板栏让出的整行 */
  .doc-settings > .el-row > .content-col {
    width: 100% !important;
    max-width: 100% !important;
    flex: 0 0 100% !important;
  }

  /* 预览与字段/印章上下堆叠，各自内部滚，不产生整页竖滚 */
  .doc-settings .pane-fields > .el-row,
  .doc-settings .pane-seal > .el-row {
    flex-direction: column;
    flex-wrap: nowrap;
  }
  .doc-settings .pane-fields > .el-row > .preview-col,
  .doc-settings .pane-seal > .el-row > .preview-col {
    flex: 0 0 35%;
    height: 35% !important;
  }
  .doc-settings .pane-fields > .el-row > .fields-col,
  .doc-settings .pane-seal > .el-row > .fields-col {
    flex: 1 1 auto;
    height: auto !important;
    min-height: 0;
  }
  .doc-settings .pane-fields > .el-row > .preview-col,
  .doc-settings .pane-fields > .el-row > .fields-col,
  .doc-settings .pane-seal > .el-row > .preview-col,
  .doc-settings .pane-seal > .el-row > .fields-col {
    width: 100% !important;
    max-width: 100% !important;
  }

  /* 大表格在容器里横滚：操作列不再 fixed，跟着数据一起滑 */
  .doc-settings .table-wrap {
    overflow-x: auto;
    overflow-y: hidden;
    -webkit-overflow-scrolling: touch;
  }

  /* 长模板名别把卡片头撑成两行 */
  .doc-settings .head > span:first-child {
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  /* 印章页签：表单比字段页长，手机档让右栏整体竖滚，表格固定 280 高横滚 */
  .doc-settings .seal-side {
    overflow-y: auto;
  }
  .doc-settings .seal-side .table-wrap {
    flex: none;
    height: 280px;
    min-height: 280px;
  }
  .doc-settings .seal-side :deep(.el-form-item__content) {
    flex-wrap: wrap;
    gap: 6px;
  }
  .doc-settings .seal-side :deep(.el-select),
  .doc-settings .seal-side :deep(.el-input),
  .doc-settings .seal-side :deep(.el-input-number) {
    width: 100% !important;
  }
  .doc-settings .seal-side .el-button {
    margin-left: 0 !important;
  }

  /* 工具栏 3 列排布，别把表格高度吃光 */
  .doc-settings .toolbar {
    gap: 6px;
  }
  .doc-settings .toolbar .el-button {
    flex: 1 1 calc(33.333% - 6px);
    min-width: 0;
    margin-left: 0 !important;
    padding: 0 6px;
  }
}
</style>









