<template>
  <div class="kb-ask">
    <el-card shadow="never" class="kb-card">
      <template #header>
        <div class="card-header">
          <span>知识库问答</span>
          <el-tag type="info" size="small">单问题 · 证据链</el-tag>
        </div>
      </template>

      <!-- 提问区 -->
      <div class="ask-box">
        <el-input
          v-model="question"
          class="question-input"
          type="textarea"
          :rows="3"
          maxlength="200"
          show-word-limit
          placeholder="问点制度或系统用法，例如：出差住宿超标能报吗"
          @keydown.ctrl.enter="ask"
        />
        <div class="ask-actions">
          <label class="think-toggle">
            <el-switch v-model="deepThink" />
            <span class="think-label">深度思考</span>
            <span class="hint">约多花 1.8× token</span>
          </label>
          <div class="ask-btns">
            <el-button
              v-permission="'kb:ask'"
              type="primary"
              class="btn-ask"
              :loading="asking"
              :disabled="!canAsk"
              @click="ask"
            >提问</el-button>
            <el-button v-if="asking" class="btn-stop" @click="stop">停止</el-button>
            <el-tag v-else-if="stopped" type="info" size="small" class="stopped-tag">已停止</el-tag>
          </div>
        </div>
      </div>

      <!-- 空状态：示例问题 -->
      <div v-if="!started" class="examples">
        <div class="hint">不知道问什么？试试这几个：</div>
        <div class="example-list">
          <button
            v-for="q in EXAMPLES"
            :key="q"
            type="button"
            class="example"
            @click="useExample(q)"
          >{{ q }}</button>
        </div>
      </div>

      <!-- 结果区：四块 + 来源 + 回显 -->
      <div v-if="started" class="result">
        <div class="stages">
          <span
            v-for="s in stageRows"
            :key="s.name"
            class="stage"
            :class="s.cls"
          >
            <span class="step-dot" />{{ s.label }}<span v-if="s.ms != null" class="stage-ms">{{ s.ms }}ms</span>
          </span>
        </div>

        <!-- 检索（trace） -->
        <section v-if="trace.length" class="block">
          <div class="block-head" @click="open.trace = !open.trace">
            <span class="arrow">{{ open.trace ? '▾' : '▸' }}</span>
            检索（{{ trace.length }} 条候选，{{ traceDropped }} 条被丢弃）
          </div>
          <ul v-if="open.trace" class="trace-list">
            <li v-for="t in trace" :key="t.chunkId" class="trace-item">
              <span class="mono">#{{ t.chunkId }}</span>
              <span class="mono score">{{ t.bm25Score }}</span>
              <el-tag :type="t.kept ? 'success' : 'info'" size="small">{{ t.kept ? '保留' : '丢弃' }}</el-tag>
              <span class="reason">{{ t.reason }}</span>
            </li>
          </ul>
        </section>

        <!-- 判定（verdict） -->
        <section v-if="verdict.length" class="block">
          <div class="block-head" @click="open.verdict = !open.verdict">
            <span class="arrow">{{ open.verdict ? '▾' : '▸' }}</span>
            判定（保留 {{ verdictKept }} / 丢弃 {{ verdict.length - verdictKept }}）
          </div>
          <ul v-if="open.verdict" class="trace-list">
            <li v-for="v in verdict" :key="v.chunkId" class="trace-item">
              <span class="mono">#{{ v.chunkId }}</span>
              <span class="mono score">{{ v.score }}</span>
              <el-tag :type="v.relevant ? 'success' : 'info'" size="small">{{ v.relevant ? '相关' : '不相关' }}</el-tag>
              <span class="reason">{{ v.reason }}</span>
            </li>
          </ul>
        </section>

        <!-- 思考（reasoning）：关开关时整块不渲染 -->
        <section v-if="showReasoning" class="block reasoning">
          <div class="block-head" @click="open.reasoning = !open.reasoning">
            <span class="arrow">{{ open.reasoning ? '▾' : '▸' }}</span>
            思考
            <span class="hint">{{ reasoning.length }} 字</span>
          </div>
          <pre v-if="open.reasoning" class="reasoning-body">{{ reasoning }}</pre>
        </section>

        <!-- 拒答 / 答案 -->
        <div v-if="refused" class="refuse">
          <el-alert
            type="warning"
            :closable="false"
            show-icon
            title="未找到明确依据"
            :description="refuseText"
          />
        </div>
        <section v-else-if="answer" class="answer">
          <pre class="answer-body"><span
            v-for="(seg, i) in answerSegments"
            :key="i"
            :class="{ cite: seg.cite }"
          >{{ seg.text }}</span></pre>
        </section>

        <!-- 来源（sources） -->
        <section v-if="sources.length" class="sources">
          <div class="sources-title">来源</div>
          <div class="source-list">
            <button
              v-for="(s, i) in sources"
              :key="s.chunkId"
              type="button"
              class="source-card"
              @click="openChunk(s, i)"
            >
              <span class="source-no">[{{ i + 1 }}]</span>
              <span class="source-main">
                <span class="source-title">{{ s.docTitle }}</span>
                <span class="source-path">{{ s.headingPath }}</span>
              </span>
            </button>
          </div>
        </section>

        <!-- 回显：耗时 / token -->
        <div v-if="done" class="footer">
          耗时 {{ (done.elapsedMs / 1000).toFixed(1) }}s · 输入 {{ usage.promptTokens }} / 输出 {{ usage.completionTokens }} tok<span v-if="usage.reasoningTokens">（思考 {{ usage.reasoningTokens }}）</span>
          <span v-if="done.degraded" class="degraded">· 链路降级</span>
        </div>

        <div v-if="error" class="error">{{ error }}</div>
      </div>
    </el-card>

    <!-- 来源原文抽屉 -->
    <el-drawer v-model="drawer.open" :title="drawer.title" :size="drawerSize" direction="rtl">
      <div v-if="drawer.loading" class="hint">读取原文…</div>
      <div v-else-if="drawer.error" class="drawer-error">{{ drawer.error }}</div>
      <pre v-else class="chunk-text"><span
        v-for="(seg, i) in drawerSegments"
        :key="i"
        :class="{ hit: seg.hit }"
      >{{ seg.text }}</span></pre>
    </el-drawer>
  </div>
</template>

<script setup>
import { computed, onUnmounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { askKbStream, fetchKbChunk } from '@/api/kb'

/** 空状态示例问题（负例故意放一个，方便用户看到拒答态） */
const EXAMPLES = [
  '出差住宿超标能报吗',
  '忘记打卡怎么补卡',
  '电子发票能不能报销',
]

const question = ref('')
/** D-20：深度思考默认开；关掉后端不推 reasoning，思考区整块不渲染 */
const deepThink = ref(true)

const started = ref(false)
const asking = ref(false)
const stopped = ref(false)
const answer = ref('')
const reasoning = ref('')
const trace = ref([])
const verdict = ref([])
const sources = ref([])
const done = ref(null)
const error = ref('')

/** stage 事件：name → { status, ms } */
const stages = reactive({})
const STAGE_META = [
  { name: 'retrieve', label: '检索' },
  { name: 'judge', label: '判定' },
  { name: 'generate', label: '生成' },
  { name: 'verify', label: '校验' },
]

const open = reactive({ trace: false, verdict: false, reasoning: true })
const drawer = reactive({ open: false, title: '', loading: false, error: '', content: '' })

const canAsk = computed(() => question.value.trim().length > 0 && !asking.value)
const refuseText = computed(() => {
  const map = {
    NO_MATERIAL: '知识库里没有找到和这个问题相关的材料，换个说法或补上关键词再试。',
    MODEL_REFUSED: '检索到的材料不足以回答这个问题，模型选择不答。',
    ALL_INVALID_CITATION: '生成的回答引用了不存在的原文，为避免误导已按拒答处理。',
    DEGRADED: '检索或模型服务暂时不可用，已降级为拒答，请稍后重试。',
  }
  return map[done.value?.refuseReason] || '这次没有找到可引用的依据。'
})
const refused = computed(() => (done.value ? !!done.value.refused : false))
const usage = computed(() => done.value?.usage || { promptTokens: 0, completionTokens: 0, reasoningTokens: 0 })
const showReasoning = computed(() => deepThink.value && reasoning.value.trim().length > 0)
const traceDropped = computed(() => trace.value.filter((t) => !t.kept).length)
const verdictKept = computed(() => verdict.value.filter((v) => v.relevant).length)

const stageRows = computed(() =>
  STAGE_META.map((m) => {
    const s = stages[m.name]
    if (!s) return { ...m, cls: 'is-pending', ms: null }
    if (s.status === 'done') return { ...m, cls: 'is-ok', ms: s.ms ?? null }
    return { ...m, cls: 'is-running', ms: s.ms ?? null }
  }),
)

/** 答案里的 [1][2] 角标单独上色（不引 markdown 渲染库） */
const answerSegments = computed(() =>
  String(answer.value)
    .split(/(\[\d+\])/)
    .filter((t) => t !== '')
    .map((text) => ({ text, cite: /^\[\d+\]$/.test(text) })),
)

/** 抽屉宽度：窄屏 92%（`43` 的弹窗规则），桌面 640 */
const drawerSize = ref('640px')
const narrowMq = window.matchMedia('(max-width: 767px)')
function onNarrowChange(e) {
  drawerSize.value = e.matches ? '92%' : '640px'
}
drawerSize.value = narrowMq.matches ? '92%' : '640px'
narrowMq.addEventListener('change', onNarrowChange)
onUnmounted(() => narrowMq.removeEventListener('change', onNarrowChange))

/** 高亮词：从问题里取 2 字以上的中文/英文片段，去掉几个高频疑问词 */
const HIGHLIGHT_STOP = ['什么', '怎么', '可以', '能不', '能否', '如何', '哪些', '是否', '我们']
const keywords = computed(() => {
  const raw = question.value.match(/[\u4e00-\u9fa5]{2,}|[A-Za-z0-9]{2,}/g) || []
  return [...new Set(raw.filter((w) => !HIGHLIGHT_STOP.includes(w)))].slice(0, 6)
})

const drawerSegments = computed(() => {
  const text = drawer.content || ''
  const words = keywords.value.filter(Boolean)
  if (!text || !words.length) return [{ text, hit: false }]
  const pattern = new RegExp(`(${words.map((w) => w.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')).join('|')})`, 'g')
  return text
    .split(pattern)
    .filter((t) => t !== '')
    .map((t) => ({ text: t, hit: words.includes(t) }))
})

let controller = null

function resetRun() {
  answer.value = ''
  reasoning.value = ''
  trace.value = []
  verdict.value = []
  sources.value = []
  done.value = null
  error.value = ''
  stopped.value = false
  Object.keys(stages).forEach((k) => delete stages[k])
  open.trace = false
  open.verdict = false
  open.reasoning = true
}

function handleEvent(ev) {
  // 点了「停止」之后要丢弃仍在路上的帧，否则按钮说已停、正文还在长
  if (stopped.value) return
  switch (ev?.type) {
    case 'stage':
      if (ev.stage) stages[ev.stage] = { status: ev.status, ms: ev.ms ?? stages[ev.stage]?.ms }
      break
    case 'trace':
      trace.value = ev.items || []
      // 少量候选（≤6）直接展开当证据链看；满额 15 条会占掉整屏，默认折叠
      open.trace = (ev.items || []).length <= 6
      break
    case 'verdict':
      verdict.value = ev.items || []
      break
    case 'reasoning':
      reasoning.value += ev.delta || ''
      break
    case 'answer':
      answer.value += ev.delta || ''
      break
    case 'sources':
      sources.value = ev.items || []
      break
    case 'done':
      done.value = ev
      break
    case 'error':
      error.value = ev.message || ev.msg || '服务返回错误'
      break
    default:
      break
  }
}

async function ask() {
  if (!canAsk.value) return
  resetRun()
  started.value = true
  asking.value = true
  controller = new AbortController()
  try {
    await askKbStream({
      question: question.value.trim(),
      deepThink: deepThink.value,
      signal: controller.signal,
      onEvent: handleEvent,
    })
  } catch (e) {
    if (e?.name === 'AbortError' || stopped.value) {
      // 主动停止：保留已显示内容，不算错误
    } else if (e?.message?.startsWith('HTTP 401')) {
      error.value = '登录已过期，请刷新页面重新登录'
    } else if (e?.message?.startsWith('HTTP ')) {
      error.value = `服务返回 ${e.message.replace('HTTP ', '')}，请重试`
    } else {
      error.value = '连接中断，请重试（已显示的内容可能不完整）'
    }
  } finally {
    asking.value = false
    controller = null
  }
}

function stop() {
  if (!asking.value) return
  stopped.value = true
  asking.value = false
  controller?.abort()
}

function useExample(q) {
  question.value = q
  ask()
}async function openChunk(source, index) {
  drawer.open = true
  drawer.title = `[${index + 1}] ${source.docTitle || ''}`
  drawer.content = ''
  drawer.error = ''
  drawer.loading = true
  try {
    const data = await fetchKbChunk(source.chunkId)
    drawer.content = data?.content ?? data?.text ?? data?.chunk ?? ''
    if (!drawer.content) {
      drawer.error = `《${source.docTitle || ''}》${source.headingPath || ''}\n原文接口没有返回正文。`
    }
  } catch (e) {
    const detail = source.headingPath ? `\n位置：${source.headingPath}` : ''
    drawer.error = e?.message === 'HTTP 404'
      ? `原文接口还没落地（B49 的 GET /kb/chunk/{id} 未上线），暂时只能看到出处。${detail}`
      : `读取原文失败（${e?.message || '网络异常'}）。${detail}`
  } finally {
    drawer.loading = false
  }
}

defineExpose({ ask, stop })
</script>

<style scoped>
.kb-ask {
  padding: 4px;
}
.card-header {
  display: flex;
  align-items: center;
  gap: 8px;
}
/* —— 提问区 —— */
.ask-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 10px;
}
.think-toggle {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
}
.think-label {
  font-size: 13px;
  color: #606266;
}
.ask-btns {
  display: flex;
  align-items: center;
  gap: 8px;
}
.btn-ask {
  min-width: 96px;
}
/* —— 空状态 —— */
.examples {
  margin-top: 18px;
}
.example-list {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 8px;
}
.example {
  padding: 8px 12px;
  font-size: 13px;
  color: #409eff;
  background: #f2f8ff;
  border: 1px solid #d9ecff;
  border-radius: 6px;
  cursor: pointer;
}
/* —— 阶段条 —— */
.stages {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 16px;
  margin: 14px 0 6px;
}
.stage {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  color: #606266;
}
.stage.is-pending {
  color: #c0c4cc;
}
.stage.is-ok {
  color: #67c23a;
}
.stage.is-running {
  color: #e6a23c;
}
.stage-ms {
  color: #909399;
  font-size: 12px;
}
.step-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: currentColor;
}
/* —— 折叠块 —— */
.block {
  margin: 10px 0;
  border: 1px solid #ebeef5;
  border-radius: 6px;
  overflow: hidden;
}
.block-head {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 8px 10px;
  font-size: 13px;
  color: #303133;
  background: #fafafa;
  cursor: pointer;
}
.arrow {
  color: #909399;
}
.trace-list {
  margin: 0;
  padding: 4px 10px 8px;
  list-style: none;
}
.trace-item {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 6px;
  padding: 4px 0;
  font-size: 13px;
  border-bottom: 1px dashed #f0f0f0;
}
.trace-item:last-child {
  border-bottom: none;
}
.mono {
  font-family: Consolas, monospace;
  color: #409eff;
}
.score {
  color: #909399;
}
.reason {
  flex: 1;
  min-width: 120px;
  color: #606266;
}
.reasoning-body {
  max-height: 240px;
  overflow: auto;
  margin: 0;
  padding: 10px;
  font-size: 13px;
  line-height: 1.7;
  color: #909399;
  white-space: pre-wrap;
  word-break: break-word;
}
/* —— 答案 / 拒答 —— */
.answer {
  margin: 12px 0;
}
.answer-body {
  margin: 0;
  padding: 12px;
  font-size: 14px;
  line-height: 1.8;
  color: #303133;
  white-space: pre-wrap;
  word-break: break-word;
  background: #fafcff;
  border: 1px solid #ebeef5;
  border-radius: 6px;
}
.answer-body .cite {
  color: #409eff;
  font-weight: 600;
}
.refuse {
  margin: 12px 0;
}
/* —— 来源卡片 —— */
.sources {
  margin: 12px 0;
}
.sources-title {
  font-size: 13px;
  color: #909399;
  margin-bottom: 6px;
}
.source-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.source-card {
  display: flex;
  align-items: baseline;
  gap: 8px;
  width: 100%;
  padding: 10px;
  text-align: left;
  font-size: 13px;
  color: #303133;
  background: #fff;
  border: 1px solid #ebeef5;
  border-radius: 6px;
  cursor: pointer;
}
.source-card:hover {
  border-color: #409eff;
}
.source-no {
  color: #409eff;
  font-weight: 600;
}
.source-main {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}
.source-title {
  font-weight: 600;
}
.source-path {
  color: #909399;
  font-size: 12px;
  word-break: break-all;
}
/* —— 回显 / 错误 —— */
.footer {
  margin: 10px 0 2px;
  font-size: 12px;
  color: #909399;
}
.degraded {
  color: #e6a23c;
}
.error {
  margin: 10px 0 2px;
  font-size: 13px;
  color: #f56c6c;
}
.hint {
  font-size: 12px;
  color: #909399;
}
/* —— 抽屉原文 —— */
.chunk-text {
  margin: 0;
  font-size: 13px;
  line-height: 1.8;
  color: #303133;
  white-space: pre-wrap;
  word-break: break-word;
}
.chunk-text .hit {
  background: #fdf6ec;
  color: #b88230;
}
.drawer-error {
  font-size: 13px;
  line-height: 1.8;
  color: #909399;
  white-space: pre-wrap;
}
/* —— 窄屏：单列、按钮 44、无横滚 —— */
@media (max-width: 767px) {
  .ask-actions {
    flex-direction: column;
    align-items: stretch;
  }
  .ask-btns {
    flex-direction: column;
    align-items: stretch;
  }
  .btn-ask,
  .btn-stop {
    width: 100%;
    min-height: 44px;
    margin-left: 0;
  }
  .example {
    width: 100%;
    min-height: 44px;
    text-align: left;
  }
  .stages {
    gap: 6px 10px;
  }
  .trace-item {
    align-items: flex-start;
  }
  .source-card {
    padding: 12px 10px;
  }
}
</style>
