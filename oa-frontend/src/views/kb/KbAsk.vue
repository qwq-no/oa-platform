<template>
  <div ref="shell" class="kb-ask" :class="{ 'is-chat': hasTurns }">
    <!-- ======================= 空态：居中一个框 ======================= -->
    <section v-if="!hasTurns" class="empty">
      <h1 class="empty-title">知识库问答</h1>
      <p class="empty-sub">问制度、问系统用法，都能查</p>

      <AskComposer
        ref="emptyInput"
        v-model="draft"
        v-model:deepThink="deepThink"
        variant="empty"
        :placeholder="COMPOSER_PLACEHOLDER"
        :busy="routing"
        @send="send()"
        @stop="stop()"
      />

      <div class="chips">
        <span class="chips-label">试试这些：</span>
        <button v-for="ex in EXAMPLES" :key="ex" class="chip" @click="send(ex)">{{ ex }}</button>
      </div>
    </section>

    <!-- ======================= 对话态：上内容 + 下输入框 ======================= -->
    <section v-else class="chat">
      <header class="chat-head">
        <h1 class="chat-title">知识库问答</h1>
        <el-button text class="new-session" @click="newSession">新会话</el-button>
      </header>

      <div ref="scroller" class="chat-body">
        <div v-for="(t, i) in turns" :key="t.id" class="turn">
          <!-- 问：右对齐气泡 -->
          <div class="q-row">
            <div class="bubble-q">{{ t.question }}</div>
          </div>

          <!-- 答：左对齐块 -->
          <div class="a-row">
            <!-- 信息不全：后端 clarify 的纯文本追问，不调 /kb/ask -->
            <div v-if="t.kind === 'clarify'" class="clarify-msg">{{ t.answer }}</div>

            <!-- 要办事：方案卡片只展示，执行仍走抽屉里的授权 -->
            <div v-else-if="t.kind === 'plan'" class="plan-card">
              <div class="plan-card-head">
                <span class="plan-card-title">已生成执行方案</span>
                <el-tag :type="planView(t).statusTag" size="small">{{ planView(t).statusText }}</el-tag>
              </div>
              <div class="plan-card-goal">{{ planView(t).goal }}</div>
              <p class="plan-card-desc">{{ planView(t).description }}</p>
              <p v-if="planView(t).status === 'proposed'" class="plan-card-hint">
                未执行，需你授权后才会执行
              </p>
              <ul class="plan-card-steps">
                <li v-for="step in planView(t).steps" :key="step.no">
                  <span class="plan-step-no">{{ step.no }}.</span>
                  <span class="plan-step-main">
                    <span class="plan-step-summary">{{ step.summary }}</span>
                    <span class="plan-step-meta">
                      <code class="plan-step-action">{{ step.actionType }}</code>
                      <el-tag :type="step.statusTag" size="small">{{ step.statusText }}</el-tag>
                    </span>
                  </span>
                </li>
              </ul>
              <el-button type="primary" plain size="small" @click="openPlan(t)">
                查看 / 改判 / 授权执行
              </el-button>
            </div>

            <!-- 数据查询：只展示后端结果与范围，不展示 KB 证据链 -->
            <div v-else-if="t.kind === 'query'" class="query-card">
              <div class="query-card-head">
                <span class="query-card-title">{{ queryView(t).title }}</span>
                <el-tag
                  v-if="!t.streaming && !t.error"
                  :type="queryView(t).statusTag"
                  size="small"
                >
                  {{ queryView(t).statusText }}
                </el-tag>
              </div>

              <p v-if="t.streaming" class="thinking query-loading">正在查询员工数据…</p>
              <div v-else-if="t.error" class="turn-error">{{ t.error }}</div>
              <template v-else>
                <p v-if="t.answer" class="answer query-answer">{{ t.answer }}</p>
                <div v-if="!queryView(t).refused" class="query-meta">
                  <span>本次查询范围：{{ queryView(t).resultScopeLabel }}</span>
                  <span>你的数据权限：{{ queryView(t).scopeLabel }}</span>
                  <template v-if="queryView(t).hasStatsRange">
                    <span>统计区间：{{ queryView(t).dateFrom }} 至 {{ queryView(t).dateTo }}</span>
                  </template>
                  <template v-else-if="queryView(t).entity && !queryView(t).isMetric">
                    <span>返回 {{ queryView(t).rowCount }} {{ queryView(t).rowUnit }}</span>
                    <el-tag v-if="queryView(t).truncated" type="warning" size="small">已截断</el-tag>
                  </template>
                </div>
                <div v-else-if="queryView(t).scopeLabel" class="query-meta">
                  <span>你的数据权限：{{ queryView(t).scopeLabel }}</span>
                </div>
              </template>
            </div>

            <!-- 拒答：只说没依据，不摆空答案 -->
            <div v-else-if="t.refused" class="refusal">
              <div class="refusal-title">未找到明确依据</div>
              <div class="refusal-why">{{ refuseText(t) }}</div>
            </div>

            <template v-else>
              <!-- 四区只在最新一轮展开；旧轮折叠成正文 -->
              <div v-if="t.expanded && hasZones(t)" class="zones">
                <div v-if="t.trace.length" class="zone-row">
                  <button class="zone-head" @click="t.open.trace = !t.open.trace">
                    <span class="zone-name">检索</span>
                    <span class="zone-meta">{{ t.trace.length }} 条候选，{{ dropped(t) }} 丢弃</span>
                    <span class="caret" :class="{ open: t.open.trace }">▾</span>
                  </button>
                  <ul v-if="t.open.trace" class="zone-list">
                    <li v-for="it in t.trace" :key="it.chunkId" :class="{ kept: it.kept }">
                      <span class="cid">#{{ it.chunkId }}</span>
                      <span class="cscore">{{ fmtScore(it.bm25Score) }}</span>
                      <span class="cmt">{{ it.reason }}</span>
                    </li>
                  </ul>
                </div>

                <div v-if="t.verdict.length" class="zone-row">
                  <button class="zone-head" @click="t.open.verdict = !t.open.verdict">
                    <span class="zone-name">判定</span>
                    <span class="zone-meta">保留 {{ keptCount(t) }} 条</span>
                    <span class="caret" :class="{ open: t.open.verdict }">▾</span>
                  </button>
                  <ul v-if="t.open.verdict" class="zone-list">
                    <li v-for="it in t.verdict" :key="it.chunkId" :class="{ kept: it.relevant }">
                      <span class="cid">#{{ it.chunkId }}</span>
                      <span class="cscore">{{ fmtScore(it.score) }}</span>
                      <span class="cmt">{{ it.reason }}</span>
                    </li>
                  </ul>
                </div>

                <div v-if="t.reasoning" class="zone-row">
                  <button class="zone-head" @click="t.open.reasoning = !t.open.reasoning">
                    <span class="zone-name">思考</span>
                    <span class="zone-meta">{{ t.reasoning.length }} 字</span>
                    <span class="caret" :class="{ open: t.open.reasoning }">▾</span>
                  </button>
                  <p v-if="t.open.reasoning" class="reason-text">{{ t.reasoning }}</p>
                </div>
              </div>

              <p v-if="t.answer" class="answer">
                <template v-for="(seg, si) in segments(t)" :key="si">
                  <span v-if="seg.cite" class="cite" @click="jumpTo(t, seg.cite)">[{{ seg.cite }}]</span>
                  <template v-else>{{ seg.text }}</template>
                </template>
                <span v-if="t.streaming" class="caret-blink">▍</span>
              </p>
              <p v-else-if="t.streaming" class="thinking">{{ stageText(t) }}</p>

              <div v-if="t.error" class="turn-error">{{ t.error }}</div>

              <div v-if="t.expanded && t.sources.length" class="sources">
                <button
                  v-for="(s, si) in t.sources"
                  :id="cardId(t, si)"
                  :key="s.chunkId"
                  class="src-card"
                  :class="{ hl: t.hl === si + 1 }"
                  @click="openChunk(t, s)"
                >
                  <span class="src-no">[{{ si + 1 }}]</span>
                  <span class="src-main">
                    <span class="src-title">{{ s.docTitle }}</span>
                    <span class="src-path">{{ shortPath(s) }}</span>
                  </span>
                </button>
              </div>

              <div v-if="t.rewrite" class="rewrite">实际检索：{{ t.rewrite }}</div>

              <div class="turn-foot">
                <span v-if="t.stopped" class="stopped">已停止</span>
                <span v-if="t.done" class="stats">{{ statsText(t) }}</span>
                <button
                  v-if="i < turns.length - 1"
                  class="expand"
                  @click="t.expanded = !t.expanded"
                >
                  {{ t.expanded ? '收起' : '详情' }}
                </button>
              </div>
            </template>

            <div v-if="t.refused && t.done" class="turn-foot">
              <span class="stats">{{ statsText(t) }}</span>
            </div>
          </div>
        </div>
      </div>

      <!-- 输入框贴底（sticky），对话区自己滚；与空态共用 AskComposer -->
      <footer class="composer-host">
        <AskComposer
          v-model="draft"
          v-model:deepThink="deepThink"
          variant="chat"
          :streaming="streaming"
          :busy="routing"
          :placeholder="COMPOSER_PLACEHOLDER"
          @send="send()"
          @stop="stop()"
        />
      </footer>
    </section>

    <el-drawer v-model="drawer.open" :title="drawer.title" :size="drawerSize" class="chunk-drawer">
      <div v-if="drawer.loading" class="drawer-tip">加载中…</div>
      <div v-else-if="drawer.error" class="drawer-tip">{{ drawer.error }}</div>
      <template v-else>
        <p class="drawer-path">{{ drawer.heading }}</p>
        <!-- eslint-disable-next-line vue/no-v-html -->
        <div class="drawer-text" v-html="drawer.html" />
      </template>
    </el-drawer>

    <!-- 放在来源抽屉之后：既有 e2e 用 `querySelector('.el-drawer')` 取当前打开的来源抽屉 -->
    <ActPlanDrawer
      v-model="planDrawer.open"
      :plan-id="planDrawer.planId"
      @changed="onPlanChanged"
    />
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { askKbStream, fetchKbChunk } from '@/api/kb'
import { getActPlan, queryAssistantData, routeAssistant } from '@/api/business/agent'
import ActPlanDrawer from '@/components/ActPlanDrawer.vue'
import AskComposer from '@/components/AskComposer.vue'
import {
  assistantPlanView, assistantQueryErrorText, assistantQueryView, assistantReplyKind,
} from '@/utils/assistantReply'

/**
 * B53：问答页改成聊天式。
 *
 * 两种状态：
 * - 空态：居中大输入框 + 两个示例 chip，没有任何轮次；
 * - 对话态：上方滚动对话区、下方 sticky 输入框，只展开最新一轮的证据链。
 *
 * 多轮协议按 `52` 的契约先做（`history`/`summary` 上行，`done.summary`/`done.rewrittenQuestion`
 * 下行）；后端 `52` 未上线时这些字段被 Jackson 忽略，表现为「单轮」——接口就绪即生效，无需改前端。
 */

/** 示例问题**只放两个**（用户 12-08 明确）。点一下 = 填入并直接发送。 */
const EXAMPLES = ['出差住宿超标能报吗', '忘记打卡怎么补卡']
/** 空态与对话态统一提示：能问制度，也能办事；不新增会执行动作的示例 chip。 */
const COMPOSER_PLACEHOLDER = '问制度，或让我办一件事（如：帮我请 3 天年假 2027-08-02 到 2027-08-04）'
/** 本地只留 6 轮（用户刷新即清空，不做持久化）。 */
const MAX_TURNS = 6
/** 估价常量（写死并注明"估算"）：DeepSeek 输入 2 元/M、输出 8 元/M。 */
const PRICE_IN = 2
const PRICE_OUT = 8

const REFUSE_TEXT = {
  NO_MATERIAL: '知识库里没有能回答这个问题的材料。',
  ALL_INVALID_CITATION: '模型给出的依据在原文里找不到，本轮作废，不硬编答案。',
  MODEL_REFUSED: '模型判断材料不足以回答，选择不编造。',
  DEGRADED: '问答链路降级（模型或向量服务不可用），本轮不回答。',
}

const shell = ref(null)
const scroller = ref(null)
const emptyInput = ref(null)
const turns = ref([])
const draft = ref('')
const deepThink = ref(true)
const summary = ref('')
const drawerSize = ref('640px')
const routing = ref(false)

const drawer = reactive({ open: false, loading: false, title: '', heading: '', html: '', error: '' })
const planDrawer = reactive({ open: false, planId: '', turnId: 0 })

let abortCtl = null
let seq = 0
let hlTimer = 0
let narrowMq = null
let sessionSeq = 0

const hasTurns = computed(() => turns.value.length > 0)
const streaming = computed(() => turns.value.some((t) => t.streaming))

function createTurn(question) {
  return {
    id: ++seq,
    kind: 'ask',
    question,
    planId: '',
    plan: null,
    query: null,
    answer: '',
    reasoning: '',
    stages: [],
    trace: [],
    verdict: [],
    sources: [],
    done: null,
    refused: false,
    refuseReason: '',
    error: '',
    stopped: false,
    streaming: true,
    expanded: true,
    hl: 0,
    rewrite: '',
    open: { trace: false, verdict: false, reasoning: true },
  }
}

/* ------------------------------- 发送 ------------------------------- */

/** `history` 只放真正的问答轮；方案/澄清轮不污染多轮上下文。 */
function historySnapshot() {
  return turns.value
    .filter((t) => t.kind === 'ask')
    .map((t) => ({ q: t.question, a: t.answer }))
}

/** 旧轮全部折叠：只有最新一轮展开证据链。 */
function collapseTurns() {
  turns.value.forEach((t) => {
    t.expanded = false
  })
}

function pushTurn(t) {
  turns.value.push(t)
  while (turns.value.length > MAX_TURNS) turns.value.shift()
}

function planView(t) {
  return assistantPlanView(t.plan, t.question)
}

function queryView(t) {
  return assistantQueryView(t.query)
}

function openPlan(t) {
  if (!t?.planId) return
  planDrawer.planId = t.planId
  planDrawer.turnId = t.id
  planDrawer.open = true
}

/** 抽屉里改判/授权/执行/撤回后，重新取一次方案来刷新卡片。 */
async function onPlanChanged() {
  const t = turns.value.find((x) => x.id === planDrawer.turnId && x.kind === 'plan')
  if (!t || !planDrawer.planId) return
  try {
    const res = await getActPlan(planDrawer.planId)
    if (res?.data) t.plan = res.data
  } catch {
    /* 拦截器已提示 */
  }
}

async function sendAsk(q) {
  // 历史快照必须在 push 之前取：本轮不把自己算进 history
  const history = historySnapshot()
  collapseTurns()

  const t = reactive(createTurn(q))
  pushTurn(t)
  draft.value = ''

  await nextTick()
  fitHeight()
  scrollToEnd()

  await run(t, history)
}

async function runQuery(t, q, epoch) {
  try {
    const res = await queryAssistantData({ text: q })
    if (epoch !== sessionSeq) return
    const data = res?.data || {}
    t.query = data
    t.answer = assistantQueryView(data).answer
  } catch (err) {
    if (epoch !== sessionSeq) return
    t.error = assistantQueryErrorText(err)
  } finally {
    if (epoch === sessionSeq) {
      t.streaming = false
      await nextTick()
      fitHeight()
      scrollToEnd()
    }
  }
}

async function send(text) {
  const q = String(text ?? draft.value).trim()
  if (!q || streaming.value || routing.value) return

  const epoch = sessionSeq
  routing.value = true
  let routed = null
  try {
    routed = await routeAssistant({ text: q })
  } catch (err) {
    // 路由不可用不能让问答跟着不可用：回退原有 ask 流程
    console.warn('[kb-ask] 路由失败，回退问答', err)
  } finally {
    // 新会话会重置 routing 并递增 sessionSeq；旧路由回来时不要误清新会话的请求状态
    if (epoch === sessionSeq) routing.value = false
  }
  if (epoch !== sessionSeq) return

  const kind = assistantReplyKind(routed?.data)
  if (kind === 'ask') {
    await sendAsk(q)
    return
  }

  const data = routed?.data || {}
  if (kind === 'query') {
    collapseTurns()
    const t = reactive(createTurn(q))
    t.kind = 'query'
    pushTurn(t)
    draft.value = ''
    await nextTick()
    fitHeight()
    scrollToEnd()
    await runQuery(t, q, epoch)
    return
  }

  collapseTurns()
  const t = reactive(createTurn(q))
  t.streaming = false

  if (kind === 'plan') {
    t.kind = 'plan'
    t.planId = data.planId
    t.plan = data.plan
    pushTurn(t)
    draft.value = ''
    await nextTick()
    fitHeight()
    scrollToEnd()
    openPlan(t)
    return
  }

  // clarify：只追加纯文本助手消息，不调 /kb/ask
  t.kind = 'clarify'
  t.answer = String(data.text || '')
  pushTurn(t)
  draft.value = ''
  await nextTick()
  fitHeight()
  scrollToEnd()
}

async function run(t, history) {
  const ac = new AbortController()
  abortCtl = ac
  try {
    await askKbStream({
      question: t.question,
      deepThink: deepThink.value,
      history,
      summary: summary.value,
      signal: ac.signal,
      onEvent: (e) => handle(t, e),
    })
  } catch (err) {
    // 停止 = AbortController 的正常结果，不是错误
    if (err?.name === 'AbortError' || t.stopped) {
      t.stopped = true
    } else {
      t.error = err?.message?.startsWith('HTTP ')
        ? `请求失败（${err.message}），请稍后重试`
        : `连接中断：${err?.message || '未知错误'}`
    }
  } finally {
    if (abortCtl === ac) abortCtl = null
    t.streaming = false
  }
}

function stop() {
  const t = turns.value.find((x) => x.streaming)
  if (t) t.stopped = true
  abortCtl?.abort()
}

function newSession() {
  sessionSeq += 1
  routing.value = false
  abortCtl?.abort()
  turns.value = []
  summary.value = ''
  draft.value = ''
  drawer.open = false
  planDrawer.open = false
  planDrawer.planId = ''
  planDrawer.turnId = 0
  nextTick(() => {
    fitHeight()
    emptyInput.value?.focus()
  })
}

/* ------------------------------- 事件 ------------------------------- */

function handle(t, e) {
  if (t.stopped) return // 停止后到达的帧一律丢弃
  switch (e?.type) {
    case 'stage':
      t.stages.push(e)
      break
    case 'trace':
      t.trace = e.items || []
      break
    case 'verdict':
      t.verdict = e.items || []
      break
    case 'reasoning':
      t.reasoning += e.delta || ''
      break
    case 'answer':
      t.answer += e.delta || ''
      t.stages = []
      maybeScroll()
      break
    case 'sources':
      t.sources = e.items || []
      break
    case 'done':
      t.done = e
      t.streaming = false
      if (e.refused) {
        t.refused = true
        t.refuseReason = e.refuseReason || ''
      }
      if (e.summary) summary.value = e.summary
      if (e.rewrittenQuestion && e.rewrittenQuestion !== t.question) t.rewrite = e.rewrittenQuestion
      maybeScroll()
      break
    case 'error':
      t.error = e.message || '服务端错误'
      break
    default:
      break
  }
}

/* ------------------------------- 展示 ------------------------------- */

function segments(t) {
  const out = []
  const text = t.answer || ''
  const re = /\[(\d{1,2})\]/g
  let last = 0
  let m = re.exec(text)
  while (m) {
    if (m.index > last) out.push({ text: text.slice(last, m.index) })
    out.push({ cite: Number(m[1]) })
    last = m.index + m[0].length
    m = re.exec(text)
  }
  if (last < text.length) out.push({ text: text.slice(last) })
  return out
}

function hasZones(t) {
  return !!(t.trace.length || t.verdict.length || t.reasoning)
}

function dropped(t) {
  return t.trace.filter((x) => !x.kept).length
}

function keptCount(t) {
  return t.verdict.filter((x) => x.relevant).length
}

function fmtScore(v) {
  return typeof v === 'number' ? v.toFixed(2) : ''
}

function refuseText(t) {
  return REFUSE_TEXT[t.refuseReason] || '知识库里没有能直接回答这个问题的材料。'
}

function stageText(t) {
  const last = t.stages[t.stages.length - 1]
  const label = { retrieve: '检索', judge: '判定', generate: '生成', select: '选源' }[last?.stage] || '准备'
  return t.rewrite ? `正在${label}…（按改写后的问题检索）` : `正在${label}…`
}

function statsText(t) {
  const d = t.done || {}
  const p = d.usage?.promptTokens ?? 0
  const c = d.usage?.completionTokens ?? 0
  const sec = typeof d.elapsedMs === 'number' ? (d.elapsedMs / 1000).toFixed(1) : '0.0'
  const cost = ((p * PRICE_IN + c * PRICE_OUT) / 1e6).toFixed(4)
  return `耗时 ${sec}s · ${p}/${c} tok · ¥${cost}（估算）${d.degraded ? ' · 链路降级' : ''}`
}

function shortPath(s) {
  const full = s.headingPath || ''
  const title = s.docTitle || ''
  return full.startsWith(title) ? full.slice(title.length).trim() : full
}

function cardId(t, i) {
  return `src-${t.id}-${i}`
}

function jumpTo(t, n) {
  const el = document.getElementById(cardId(t, n - 1))
  if (!el) return
  el.scrollIntoView({ block: 'center', behavior: 'smooth' })
  t.hl = n
  clearTimeout(hlTimer)
  hlTimer = setTimeout(() => {
    t.hl = 0
  }, 1000)
}

/* ------------------------------- 来源抽屉 ------------------------------- */

async function openChunk(t, s) {
  drawer.open = true
  drawer.loading = true
  drawer.error = ''
  drawer.html = ''
  drawer.title = s.docTitle || `切块 #${s.chunkId}`
  drawer.heading = s.headingPath || ''
  try {
    const d = await fetchKbChunk(s.chunkId)
    drawer.heading = d?.headingPath || drawer.heading
    drawer.html = highlight(d?.content || '', t.question)
  } catch (e) {
    drawer.error = String(e?.message || '').includes('404')
      ? '原文接口未上线，先看来源标题与章节。'
      : `加载失败：${e?.message || '未知错误'}`
  } finally {
    drawer.loading = false
  }
}

function escapeHtml(s) {
  return String(s).replace(/[&<>"']/g, (c) => (
    { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]
  ))
}

function isCjk(s) {
  return /[\u4e00-\u9fa5]/.test(s)
}

/** 从问题里取关键词：中文取 2–4 字连续片段，英文/数字取整词（去重后按长度降序） */
function keywords(q) {
  const out = new Set()
  const runs = String(q || '').match(/[\u4e00-\u9fa5]+|[A-Za-z0-9]{2,}/g) || []
  for (const run of runs) {
    if (!isCjk(run)) {
      out.add(run)
      continue
    }
    for (let len = Math.min(4, run.length); len >= 2; len -= 1) {
      for (let i = 0; i + len <= run.length; i += 1) out.add(run.slice(i, i + len))
    }
  }
  return [...out].sort((a, b) => b.length - a.length).slice(0, 40)
}

/**
 * 抽屉里把问题词标黄。
 * 先按**原文偏移**找区间再合并（直接在 HTML 上做 replace 会漏掉与已插入 `<mark>` 重叠的词），
 * 最后逐段转义拼回去——正文来自自家语料，但仍然做转义。
 */
function highlight(text, q) {
  const src = String(text || '')
  const ranges = []
  for (const k of keywords(q)) {
    let i = src.indexOf(k)
    while (i >= 0) {
      ranges.push([i, i + k.length])
      i = src.indexOf(k, i + 1)
    }
  }
  if (!ranges.length) return escapeHtml(src)
  ranges.sort((a, b) => a[0] - b[0] || b[1] - a[1])
  const merged = []
  for (const r of ranges) {
    const last = merged[merged.length - 1]
    if (last && r[0] <= last[1]) last[1] = Math.max(last[1], r[1])
    else merged.push([...r])
  }
  let html = ''
  let at = 0
  for (const [s, e] of merged) {
    html += `${escapeHtml(src.slice(at, s))}<mark>${escapeHtml(src.slice(s, e))}</mark>`
    at = e
  }
  return html + escapeHtml(src.slice(at))
}

/* ------------------------------- 布局 ------------------------------- */

/** 对话态撑满可视区：JS 量一次比 CSS 猜 `100dvh - Npx` 稳（Layout 头部/内边距会变） */
function fitHeight() {
  const el = shell.value
  if (!el) return
  if (!hasTurns.value) {
    el.style.height = ''
    return
  }
  const top = el.getBoundingClientRect().top
  const h = window.innerHeight - top - 12
  el.style.height = `${h > 320 ? h : 320}px`
}

function scrollToEnd() {
  const s = scroller.value
  if (s) s.scrollTop = s.scrollHeight
}

/** 只有本来就在底部时才跟随，避免用户往回翻时被拽走 */
function maybeScroll() {
  const s = scroller.value
  if (!s) return
  if (s.scrollHeight - s.scrollTop - s.clientHeight < 120) s.scrollTop = s.scrollHeight
}

function syncDrawerSize() {
  drawerSize.value = narrowMq?.matches ? '92%' : '640px'
}

onMounted(() => {
  narrowMq = window.matchMedia('(max-width: 767px)')
  narrowMq.addEventListener?.('change', syncDrawerSize)
  syncDrawerSize()
  window.addEventListener('resize', fitHeight)
  fitHeight()
  nextTick(() => emptyInput.value?.focus())
})

onBeforeUnmount(() => {
  abortCtl?.abort()
  clearTimeout(hlTimer)
  narrowMq?.removeEventListener?.('change', syncDrawerSize)
  window.removeEventListener('resize', fitHeight)
})
</script>

<style scoped>
.kb-ask {
  display: flex;
  flex-direction: column;
  min-height: 0;
}

/* ------------------------------- 空态 ------------------------------- */

.empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  min-height: calc(100dvh - 200px);
  padding: 0 16px 14vh;
  box-sizing: border-box;
}

.empty-title {
  margin: 0;
  font-size: 30px;
  font-weight: 600;
  letter-spacing: 0.02em;
  color: var(--el-text-color-primary, #303133);
}

.empty-sub {
  margin: 10px 0 26px;
  font-size: 14px;
  color: var(--el-text-color-secondary, #909399);
}

/* 输入区（`.empty-box` / `.box-input` / 工具条）已抽到 `components/AskComposer.vue`，
   空态与对话态同一份模板；这里只保留空态外壳与示例 chip 的样式。 */

.chips {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: center;
  gap: 8px;
  margin-top: 18px;
  width: min(720px, 92%);
}

.chips-label {
  font-size: 13px;
  color: var(--el-text-color-secondary, #909399);
}

.chip {
  border: 1px solid var(--el-border-color, #dcdfe6);
  background: transparent;
  border-radius: 999px;
  padding: 6px 14px;
  font-size: 13px;
  color: var(--el-text-color-regular, #606266);
  cursor: pointer;
  transition: all 0.15s;
}

.chip:hover {
  border-color: var(--el-color-primary, #409eff);
  color: var(--el-color-primary, #409eff);
}

/* ------------------------------- 对话态 ------------------------------- */

.chat {
  display: flex;
  flex-direction: column;
  min-height: 0;
  height: 100%;
}

.chat-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 4px 2px 10px;
  border-bottom: 1px solid var(--el-border-color-lighter, #ebeef5);
}

.chat-title {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
  color: var(--el-text-color-primary, #303133);
}

.chat-body {
  flex: 1 1 auto;
  min-height: 0;
  overflow-y: auto;
  padding: 18px 2px 14px;
  scroll-behavior: smooth;
}

.turn + .turn {
  margin-top: 26px;
}

.q-row {
  display: flex;
  justify-content: flex-end;
}

.bubble-q {
  max-width: 76%;
  background: var(--el-color-primary, #409eff);
  color: #fff;
  border-radius: 14px 14px 4px 14px;
  padding: 9px 14px;
  font-size: 14px;
  line-height: 1.6;
  word-break: break-word;
}

.a-row {
  margin-top: 10px;
  max-width: 100%;
}

.zones {
  display: flex;
  flex-direction: column;
  gap: 2px;
  margin-bottom: 6px;
}

.zone-row {
  border-left: 2px solid var(--el-border-color-lighter, #ebeef5);
  padding-left: 10px;
}

.zone-head {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  border: 0;
  background: transparent;
  padding: 4px 0;
  cursor: pointer;
  text-align: left;
}

.zone-name {
  font-size: 12px;
  color: var(--el-text-color-secondary, #909399);
}

.zone-meta {
  font-size: 12px;
  color: var(--el-text-color-placeholder, #a8abb2);
}

.caret {
  font-size: 10px;
  color: var(--el-text-color-placeholder, #a8abb2);
  transition: transform 0.15s;
}

.caret.open {
  transform: rotate(180deg);
}

.zone-list {
  margin: 2px 0 8px;
  padding: 0;
  list-style: none;
  max-height: 180px;
  overflow-y: auto;
}

.zone-list li {
  display: flex;
  gap: 8px;
  font-size: 12px;
  line-height: 1.8;
  color: var(--el-text-color-placeholder, #a8abb2);
}

.zone-list li.kept {
  color: var(--el-text-color-regular, #606266);
}

.cid,
.cscore {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  flex: 0 0 auto;
}

.cmt {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.reason-text {
  margin: 2px 0 8px;
  max-height: 240px;
  overflow-y: auto;
  font-size: 13px;
  line-height: 1.8;
  color: var(--el-text-color-secondary, #909399);
  white-space: pre-wrap;
}

.answer {
  margin: 0;
  font-size: 15px;
  line-height: 1.85;
  color: var(--el-text-color-primary, #303133);
  white-space: pre-wrap;
  word-break: break-word;
}

.cite {
  color: var(--el-color-primary, #409eff);
  cursor: pointer;
  font-size: 12px;
  vertical-align: super;
  margin: 0 1px;
}

.caret-blink {
  animation: blink 1s steps(2, start) infinite;
  color: var(--el-color-primary, #409eff);
}

@keyframes blink {
  to {
    visibility: hidden;
  }
}

.thinking {
  margin: 0;
  font-size: 13px;
  color: var(--el-text-color-placeholder, #a8abb2);
}

.turn-error {
  margin-top: 8px;
  font-size: 13px;
  color: var(--el-color-danger, #f56c6c);
}

.clarify-msg {
  font-size: 15px;
  line-height: 1.85;
  color: var(--el-text-color-primary, #303133);
  white-space: pre-wrap;
  word-break: break-word;
}

.plan-card,
.query-card {
  box-sizing: border-box;
  max-width: 100%;
  border: 1px solid var(--el-border-color-lighter, #ebeef5);
  background: var(--el-fill-color-lighter, #fafafa);
  border-radius: 12px;
  padding: 12px 14px;
}

.plan-card-head,
.query-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
}

.plan-card-title,
.query-card-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--el-text-color-primary, #303133);
}

.query-loading {
  margin-top: 8px;
}

.query-answer {
  margin-top: 8px;
}

.query-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px 12px;
  margin-top: 10px;
  font-size: 12px;
  line-height: 1.7;
  color: var(--el-text-color-secondary, #909399);
}

.query-meta > span {
  max-width: 100%;
  overflow-wrap: anywhere;
}

.plan-card-goal {
  margin-top: 8px;
  font-size: 14px;
  line-height: 1.6;
  color: var(--el-text-color-primary, #303133);
  word-break: break-word;
}

.plan-card-desc {
  margin: 4px 0 0;
  font-size: 12px;
  color: var(--el-text-color-secondary, #909399);
}

.plan-card-hint {
  margin: 4px 0 0;
  font-size: 12px;
  color: var(--el-color-warning, #e6a23c);
}

.plan-card-steps {
  list-style: none;
  margin: 10px 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.plan-card-steps li {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  min-width: 0;
}

.plan-step-no {
  flex: 0 0 auto;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-secondary, #909399);
}

.plan-step-main {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.plan-step-summary {
  font-size: 13px;
  line-height: 1.6;
  color: var(--el-text-color-primary, #303133);
  word-break: break-word;
}

.plan-step-meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.plan-step-action {
  padding: 1px 5px;
  border-radius: 4px;
  background: var(--el-fill-color, #f0f2f5);
  font-size: 11px;
  color: var(--el-text-color-secondary, #909399);
  word-break: break-all;
}

.refusal {
  border-left: 3px solid var(--el-color-warning, #e6a23c);
  background: var(--el-color-warning-light-9, #fdf6ec);
  border-radius: 6px;
  padding: 10px 12px;
}

.refusal-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--el-color-warning, #e6a23c);
}

.refusal-why {
  margin-top: 4px;
  font-size: 13px;
  line-height: 1.7;
  color: var(--el-text-color-regular, #606266);
}

.sources {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 12px;
}

.src-card {
  display: flex;
  align-items: center;
  gap: 8px;
  max-width: 100%;
  border: 1px solid var(--el-border-color-lighter, #ebeef5);
  background: var(--el-fill-color-lighter, #fafafa);
  border-radius: 8px;
  padding: 7px 11px;
  cursor: pointer;
  text-align: left;
  transition: all 0.15s;
}

.src-card:hover {
  border-color: var(--el-color-primary, #409eff);
}

.src-card.hl {
  border-color: var(--el-color-primary, #409eff);
  box-shadow: 0 0 0 3px var(--el-color-primary-light-8, #d9ecff);
}

.src-no {
  font-size: 12px;
  color: var(--el-color-primary, #409eff);
}

.src-main {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.src-title {
  font-size: 13px;
  color: var(--el-text-color-primary, #303133);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.src-path {
  font-size: 12px;
  color: var(--el-text-color-secondary, #909399);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.rewrite {
  margin-top: 10px;
  font-size: 12px;
  color: var(--el-text-color-secondary, #909399);
}

.turn-foot {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 10px;
  font-size: 12px;
  color: var(--el-text-color-placeholder, #a8abb2);
}

.stopped {
  color: var(--el-color-warning, #e6a23c);
}

.expand {
  border: 0;
  background: transparent;
  padding: 0;
  font-size: 12px;
  color: var(--el-color-primary, #409eff);
  cursor: pointer;
}

/* ------------------------------- 贴底输入框 ------------------------------- */

/* 输入区本体在 `AskComposer`（`variant="chat"` 自带 sticky + 上缘渐隐）；
   这里只保证消息区滚到底时最后一条不被卡片压住。 */
.composer-host {
  flex: 0 0 auto;
}

/* ------------------------------- 抽屉 ------------------------------- */

.drawer-tip {
  font-size: 13px;
  color: var(--el-text-color-secondary, #909399);
}

.drawer-path {
  margin: 0 0 12px;
  font-size: 12px;
  color: var(--el-text-color-secondary, #909399);
}

.drawer-text {
  font-size: 14px;
  line-height: 1.9;
  color: var(--el-text-color-primary, #303133);
  white-space: pre-wrap;
  word-break: break-word;
}

.drawer-text :deep(mark) {
  background: var(--el-color-warning-light-7, #faecd8);
  color: inherit;
  padding: 0 1px;
  border-radius: 2px;
}

/* ------------------------------- 移动端 ------------------------------- */

@media (max-width: 767px) {
  .empty {
    min-height: calc(100dvh - 150px);
    padding: 0 12px 8vh;
  }

  .empty-title {
    font-size: 24px;
  }

  .empty-sub {
    margin: 8px 0 20px;
    font-size: 13px;
  }

  .chips {
    width: 92%;
  }

  .bubble-q {
    max-width: 86%;
  }

  .answer,
  .clarify-msg {
    font-size: 16px;
  }

  .plan-card,
  .query-card {
    padding: 10px 12px;
  }

  .chips {
    margin-top: 14px;
  }

  .chip {
    min-height: 40px;
    padding: 8px 16px;
  }
}
</style>
