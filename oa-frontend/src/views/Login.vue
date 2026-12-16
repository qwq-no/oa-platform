<script setup>
import { ref, reactive, watch, onMounted, onUnmounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { login } from '@/api/system/auth'
import { useUserStore } from '@/stores/user'
import LampScene from '@/components/LampScene.vue'

const router = useRouter()
const userStore = useUserStore()

// ---- 表单 ----
const loading = ref(false)
const shaking = ref(false)
const errMsg = ref('')

const form = reactive({
  username: '',
  password: '',
})

// ---- 台灯状态 ----
const lampOn = ref(false)
const lampState = ref('idle') // idle | peek | surprise | happy | sleepy | annoyed | burnt
const nudge = ref(0)
const burnout = ref(false)
const finale = ref(false)
const flies = ref([])

const toast = reactive({ msg: '', type: 'error', show: false })

let toastTimer = null
let idleTimer = null
let angryTimer = null
let happyTimer = null
let finaleTimer = null
let finaleEndTimer = null
let burnoutTimers = []
let lastHue = 38
let failCount = 0
let pullTimes = []

const rootStyle = document.documentElement.style
const rootClass = document.documentElement.classList

// ---- 开关灯 ----
function toggleLamp() {
  if (lampState.value === 'sleepy') wake()
  lampOn.value = !lampOn.value
  if (lampOn.value) {
    let hue = Math.floor(Math.random() * 360)
    if (Math.abs(hue - lastHue) < 60) hue = (hue + 120) % 360
    lastHue = hue
    rootStyle.setProperty('--shade-hue', hue)
  }
  rootStyle.setProperty('--on', lampOn.value ? 1 : 0)
  resetIdle()
}

function requestToggle() {
  if (burnout.value || finale.value) return
  const now = performance.now()
  pullTimes = pullTimes.filter((t) => now - t < 3200)
  pullTimes.push(now)
  if (pullTimes.length >= 5) {
    triggerBurnout()
    return
  }
  toggleLamp()
}

// ---- 灯泡烧掉彩蛋 ----
function triggerBurnout() {
  pullTimes = []
  burnout.value = true
  lampOn.value = false
  lampState.value = 'burnt'
  flies.value = Array.from({ length: 10 }, () => ({
    left: 6 + Math.random() * 88,
    top: 10 + Math.random() * 72,
    dx: (Math.random() * 2 - 1) * 140,
    dy: (Math.random() * 2 - 1) * 90,
    dur: 4 + Math.random() * 4,
    delay: Math.random() * 1.6,
    s: 0.5 + Math.random() * 0.9,
  }))
  rootClass.add('snap')
  rootStyle.setProperty('--on', 0)
  document.documentElement.dataset.burnout = ''
  setTimeout(() => rootClass.remove('snap'), 300)

  showToast('啪！灯泡被你拉烧了……', 'error')
  burnoutTimers = [
    setTimeout(() => showToast('它正在摸黑换灯泡…', 'error'), 2600),
    setTimeout(() => {
      delete document.documentElement.dataset.burnout
      burnout.value = false
      lampState.value = 'idle'
      lampOn.value = false
      toggleLamp()
      showToast('新灯泡换好了，温柔点拉 🙏', 'success')
    }, 6200),
  ]
}

// ---- 睡意系统 ----
function resetIdle() {
  clearTimeout(idleTimer)
  if (lampState.value === 'sleepy') wake()
  idleTimer = setTimeout(() => {
    if (lampOn.value && lampState.value === 'idle' && !burnout.value && !finale.value) doze()
  }, 18000)
}

function doze() {
  lampState.value = 'sleepy'
  rootClass.add('dozing')
  rootStyle.setProperty('--on', 0.42)
}

function wake() {
  rootClass.remove('dozing')
  if (lampOn.value) rootStyle.setProperty('--on', 1)
  if (lampState.value === 'sleepy') lampState.value = 'idle'
}

let lastActivity = 0
function onActivity() {
  const now = Date.now()
  if (now - lastActivity < 700) return
  lastActivity = now
  resetIdle()
}

// ---- Toast ----
function showToast(msg, type = 'error') {
  toast.msg = msg
  toast.type = type
  toast.show = true
  clearTimeout(toastTimer)
  toastTimer = setTimeout(() => { toast.show = false }, 2400)
}

// ---- 台灯情绪回调 ----
function onPeek() {
  if (lampState.value === 'sleepy') wake()
  if (lampState.value !== 'happy') lampState.value = 'peek'
}

function onIdle() {
  if (lampState.value === 'peek') lampState.value = 'idle'
}

function onSurprise(msg) {
  failCount++
  if (failCount >= 3) {
    lampState.value = 'annoyed'
    showToast(failCount >= 4 ? '……要不试试正确的账号密码？' : '又错了，台灯有点无语', 'error')
    flashAngry()
  } else {
    lampState.value = 'surprise'
    showToast(msg, 'error')
  }
  setTimeout(() => {
    if (lampState.value === 'surprise' || lampState.value === 'annoyed') lampState.value = 'idle'
  }, 2000)
}

function flashAngry() {
  clearTimeout(angryTimer)
  rootClass.add('flash')
  rootStyle.setProperty('--shade-hue', 15)
  angryTimer = setTimeout(() => {
    rootStyle.setProperty('--shade-hue', lastHue)
    setTimeout(() => rootClass.remove('flash'), 1600)
  }, 1300)
}

function onDarkPoke() {
  showToast('太黑了，先拉一下灯绳', 'error')
  nudge.value++
}

function onSuccess() {
  failCount = 0
  lampState.value = 'happy'
  showToast('登录成功 · 欢迎回来', 'success')
  clearTimeout(happyTimer)
  clearTimeout(finaleTimer)
  clearTimeout(finaleEndTimer)
  finaleTimer = setTimeout(() => { finale.value = true }, 1400)
  finaleEndTimer = setTimeout(() => {
    finale.value = false
    lampState.value = 'idle'
    resetIdle()
  }, 5400)
}

// ---- 登录 ----
const dark = ref(true) // 初始：灯关着，表单不可见
function updateDark() {
  dark.value = !lampOn.value
}

async function handleSubmit() {
  if (loading.value || dark.value) return
  errMsg.value = ''
  if (!form.username.trim() || !form.password.trim()) {
    errMsg.value = '请输入账号和密码'
    shaking.value = false
    requestAnimationFrame(() => { shaking.value = true })
    setTimeout(() => { shaking.value = false }, 500)
    onSurprise('请输入账号和密码')
    return
  }

  loading.value = true
  try {
    const res = await login(form)
    userStore.setAuth(res.data.accessToken, res.data.user)
    onSuccess()
    setTimeout(() => {
      router.push('/attendance/checkin')
    }, 1600)
  } catch {
    // 错误已由拦截器统一提示
    errMsg.value = '账号或密码错误'
    shaking.value = false
    requestAnimationFrame(() => { shaking.value = true })
    setTimeout(() => { shaking.value = false }, 500)
    onSurprise('账号或密码错误')
  } finally {
    loading.value = false
  }
}

// ---- 演示账号（98）：只回填，不自动提交，避免误登录 ----
const DEMO_ACCOUNT = { username: 'EMP0005', password: '123456' }
function fillDemo() {
  if (loading.value || dark.value) return
  form.username = DEMO_ACCOUNT.username
  form.password = DEMO_ACCOUNT.password
  errMsg.value = ''
}

// 黑暗中的手电筒
function setTorch(e) {
  const wrap = document.querySelector('.card-wrap')
  if (!wrap) return
  const r = wrap.getBoundingClientRect()
  wrap.style.setProperty('--tx', `${e.clientX - r.left}px`)
  wrap.style.setProperty('--ty', `${e.clientY - r.top}px`)
}

function onTorchMove(e) {
  if (!dark.value) return
  setTorch(e)
}

let lastPoke = 0
function onDarkClick(e) {
  if (!dark.value) return
  setTorch(e)
  const now = Date.now()
  if (now - lastPoke < 1500) return
  lastPoke = now
  onDarkPoke()
}

// ---- 键盘 L 开关灯 ----
function onKeydown(e) {
  if (e.repeat) return
  const tag = e.target.tagName
  if (tag === 'INPUT' || tag === 'TEXTAREA') return
  if (e.key === 'l' || e.key === 'L') requestToggle()
}

onMounted(() => {
  rootClass.add('login-page')
  window.addEventListener('keydown', onKeydown)
  window.addEventListener('keydown', onActivity, true)
  window.addEventListener('pointermove', onActivity, { passive: true })
  window.addEventListener('pointerdown', onActivity, { passive: true })
  resetIdle()
  updateDark()
})

onUnmounted(() => {
  rootClass.remove('login-page')
  clearTimeout(toastTimer)
  clearTimeout(happyTimer)
  clearTimeout(finaleTimer)
  clearTimeout(finaleEndTimer)
  clearTimeout(idleTimer)
  clearTimeout(angryTimer)
  burnoutTimers.forEach(clearTimeout)
  window.removeEventListener('keydown', onKeydown)
  window.removeEventListener('keydown', onActivity, true)
  window.removeEventListener('pointermove', onActivity)
  window.removeEventListener('pointerdown', onActivity)
})

watch(lampOn, updateDark)
</script>

<template>
  <!-- 星空 -->
  <div class="stars" aria-hidden="true"></div>

  <!-- 灯泡烧掉的萤火虫 -->
  <transition name="fade">
    <div v-if="burnout" class="fireflies" aria-hidden="true">
      <span
        v-for="(f, i) in flies"
        :key="i"
        :style="{
          left: f.left + '%',
          top: f.top + '%',
          '--dx': f.dx + 'px',
          '--dy': f.dy + 'px',
          '--s': f.s,
          animationDuration: f.dur + 's',
          animationDelay: f.delay + 's',
        }"
      ></span>
    </div>
  </transition>

  <main class="wrap">
    <div class="stage">
      <LampScene
        :lamp-on="lampOn"
        :lamp-state="lampState"
        :nudge="nudge"
        @toggle="requestToggle"
      />

      <!-- 登录卡片 -->
      <div
        class="card-wrap"
        :class="{ off: dark, finale }"
        @pointermove="onTorchMove"
        @pointerdown="onDarkClick"
      >
        <form
          class="card"
          :class="{ shake: shaking }"
          @submit.prevent="handleSubmit"
          autocomplete="off"
        >
          <p class="eyebrow">
            <template v-if="dark">▓▓▓▓ ▓▓▓▓ · ▓▓▓▓</template>
            <template v-else>OA SYSTEM · 办公平台</template>
          </p>
          <h1>
            <template v-if="dark">好黑，什么都看不清</template>
            <template v-else>欢迎使用 OA 办公系统</template>
          </h1>
          <p class="sub">
            <template v-if="dark">░░░░░░░░ · The room is pitch dark</template>
            <template v-else>请登录您的账号 · Sign in to continue</template>
          </p>

          <div class="field">
            <label for="user">{{ dark ? '▓▓' : '账号' }}</label>
            <input
              id="user"
              v-model="form.username"
              name="user"
              type="text"
              :placeholder="dark ? '░░░░░░░░' : '请输入账号'"
              spellcheck="false"
              :disabled="loading || dark"
            />
          </div>

          <div class="field">
            <label for="pass">{{ dark ? '▓▓' : '密码' }}</label>
            <div class="pass-box">
              <input
                id="pass"
                v-model="form.password"
                name="pass"
                type="password"
                :placeholder="dark ? '░░░░░░░░' : '请输入密码'"
                :disabled="loading || dark"
                @focus="onPeek"
                @blur="onIdle"
                @keyup.enter="handleSubmit"
              />
            </div>
          </div>

          <p class="error" :class="{ show: errMsg }">{{ errMsg || ' ' }}</p>

          <button type="submit" class="btn" :disabled="loading || dark">
            <template v-if="dark">太黑了，先开灯</template>
            <template v-else-if="loading">正在点亮…</template>
            <template v-else>登 录</template>
          </button>

          <!-- 演示账号（98）：给外部体验者一键填入，只回填不提交 -->
          <div class="demo-hint" :class="{ disabled: loading || dark }">
            <div class="demo-line">
              <span class="demo-label">演示账号</span>
              <code>EMP0005</code>
              <span class="demo-sep">/</span>
              <code>123456</code>
              <span class="demo-role">人事组长 · 可批请假/补卡</span>
            </div>
            <button type="button" class="demo-fill" :disabled="loading || dark" @click="fillDemo">
              一键填入
            </button>
            <a class="demo-showcase" href="/showcase/" target="_blank" rel="noopener noreferrer"
               aria-label="在演示页观看系统操作视频（新窗口打开）">观看演示视频 →</a>
          </div>
        </form>

        <!-- 关灯后的手电筒微光 -->
        <div class="torch" aria-hidden="true"></div>
      </div>
    </div>
  </main>

  <!-- 谢幕横幅 -->
  <transition name="banner">
    <div v-if="finale" class="finale-banner" aria-hidden="true">
      <p class="banner-cn">欢迎回来</p>
      <p class="banner-en">WELCOME BACK</p>
    </div>
  </transition>

  <!-- 氛围层 -->
  <div class="vignette" aria-hidden="true"></div>
  <div class="grain" aria-hidden="true"></div>

  <!-- Toast 提示 -->
  <div class="toast" :class="[toast.type, { show: toast.show }]" role="status">
    <span class="toast-icon">{{ toast.type === 'success' ? '✓' : '!' }}</span>
    {{ toast.msg }}
  </div>
</template>

<style>
/* ======== CSS 自定义属性（全局，不可 scoped）======== */
@property --on {
  syntax: '<number>';
  inherits: true;
  initial-value: 0;
}
@property --shade-hue {
  syntax: '<number>';
  inherits: true;
  initial-value: 38;
}

:root {
  --on: 0;
  --shade-hue: 38;

  --bg: #0b0f16;
  --ink: #eaedf3;
  --ink-dim: #7d879c;
  --line: #1c2433;
  --danger: #ff7a6b;

  --font-body: 'Noto Sans SC', ui-rounded, system-ui, sans-serif;
  --font-display: 'Noto Serif SC', 'Songti SC', serif;
  --font-mono: 'JetBrains Mono', ui-monospace, monospace;

  --lamp-light: oklch(83% 0.17 var(--shade-hue));
  --lamp-glow:  oklch(72% 0.19 var(--shade-hue));
  --lamp-deep:  oklch(48% 0.13 var(--shade-hue));

  --accent:      color-mix(in oklab, var(--lamp-light) calc(var(--on) * 100%), #38414f);
  --accent-glow: color-mix(in oklab, var(--lamp-glow)  calc(var(--on) * 100%), #232b38);
  --accent-deep: color-mix(in oklab, var(--lamp-deep)  calc(var(--on) * 100%), #1b212c);
  --card-bg:     color-mix(in oklab, var(--accent-deep) 20%, #0d1320);
}

html {
  transition: --on 0.9s ease, --shade-hue 1.4s ease;
}
html.dozing {
  transition: --on 3.2s ease, --shade-hue 1.4s ease;
}
html.snap {
  transition: --on 0.08s ease-out, --shade-hue 1.4s ease;
}
html.flash {
  transition: --on 0.9s ease, --shade-hue 0.35s ease;
}

html, body {
  margin: 0;
  padding: 0;
  min-height: 100%;
  color: var(--ink);
  font-family: var(--font-body);
  overflow-x: hidden;
}

body {
  background:
    radial-gradient(ellipse 62% 55% at 50% 34%,
      color-mix(in oklab, var(--accent-glow) calc(var(--on) * 20%), transparent) 0%,
      transparent 72%),
    radial-gradient(circle at 50% 125%, #070b11 0%, var(--bg) 62%);
}

#app { min-height: 100vh; }

/* 登录页把滚动交还给文档：App.vue 的 height:100% 会让 body 变成内部滚动容器，
   手机上表现为“内容超出但页面滚不动 / 顶部被裁”。类名在 mounted 时挂、卸载时摘。 */
html.login-page,
html.login-page body { height: auto; min-height: 100%; }
html.login-page #app { height: auto; min-height: 100vh; min-height: 100dvh; }
/* 手机上拉时不要触发下拉刷新 / 整页回弹；灯绳那 56px 由命中层的 touch-action:none 接管。
   overflow-x 必须用 clip 而不是 hidden：hidden 会把另一轴算成 auto，body 变成
   只有 1px 余量的滚动容器，触摸滚动全被它吃掉（window.scrollY 永远 0）。 */
html.login-page,
html.login-page body { overscroll-behavior-y: contain; }
html.login-page body { overflow-x: clip; overflow-y: visible; }

::selection {
  background: color-mix(in oklab, var(--accent) 40%, transparent);
  color: var(--ink);
}

:focus-visible {
  outline: 2px solid var(--accent);
  outline-offset: 2px;
}

@media (prefers-reduced-motion: reduce) {
  *, *::before, *::after {
    animation-duration: 0.01ms !important;
    animation-iteration-count: 1 !important;
    transition-duration: 0.01ms !important;
  }
}
</style>

<style scoped>
.wrap {
  position: relative;
  z-index: 1;
  min-height: 100vh;
  min-height: 100dvh;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: flex-start;
  padding: 40px 24px 90px;
  padding-bottom: calc(90px + env(safe-area-inset-bottom));
}

.stage {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 64px;
  flex-wrap: wrap;
  width: 100%;
  max-width: 1100px;
  /* 溢出安全的居中：有余高时自动居中，内容比视口高时贴顶，不会把顶部裁掉 */
  margin-block: auto;
}

/* ---- 星空 ---- */
.stars {
  position: fixed;
  inset: 0;
  z-index: 0;
  pointer-events: none;
  background-image:
    radial-gradient(1px 1px at 22% 28%, #dfe6f6 50%, transparent 51%),
    radial-gradient(1px 1px at 68% 14%, #b9c4dd 50%, transparent 51%),
    radial-gradient(1.5px 1.5px at 84% 42%, #eef2fb 50%, transparent 51%),
    radial-gradient(1px 1px at 38% 66%, #aab6d0 50%, transparent 51%),
    radial-gradient(1px 1px at 8% 52%, #d4dcef 50%, transparent 51%),
    radial-gradient(1.5px 1.5px at 55% 82%, #c8d2e8 50%, transparent 51%);
  background-size: 560px 560px, 440px 440px, 700px 700px, 520px 520px, 620px 620px, 480px 480px;
  opacity: calc(0.55 - var(--on) * 0.32);
  animation: twinkle 8s ease-in-out infinite;
  transition: opacity 1.2s ease;
}
html[data-burnout] .stars {
  opacity: 0.95;
  animation-duration: 4s;
}
@keyframes twinkle {
  0%, 100% { filter: brightness(1); }
  50%      { filter: brightness(0.55); }
}

/* ---- 萤火虫 ---- */
.fireflies {
  position: fixed;
  inset: 0;
  z-index: 4;
  pointer-events: none;
}
.fireflies span {
  position: absolute;
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: #e4f8b0;
  box-shadow: 0 0 12px 3px rgba(196, 240, 130, 0.75);
  animation: firefly ease-in-out infinite alternate;
}
@keyframes firefly {
  0%   { transform: translate(0, 0) scale(var(--s)); opacity: 0; }
  15%  { opacity: 1; }
  45%  { opacity: 0.25; }
  70%  { opacity: 0.95; }
  100% { transform: translate(var(--dx), var(--dy)) scale(var(--s)); opacity: 0.1; }
}
.fade-enter-active, .fade-leave-active { transition: opacity 0.8s ease; }
.fade-enter-from, .fade-leave-to { opacity: 0; }

/* ---- 谢幕横幅 ---- */
.finale-banner {
  position: fixed;
  inset: 0;
  z-index: 40;
  display: grid;
  place-content: center;
  text-align: center;
  pointer-events: none;
}
.banner-cn {
  margin: 0 0 14px;
  font-family: var(--font-display);
  font-weight: 900;
  font-size: clamp(34px, 6vw, 52px);
  letter-spacing: 6px;
  color: var(--ink);
  text-shadow:
    0 0 34px var(--accent-glow),
    0 0 90px color-mix(in oklab, var(--accent-glow) 60%, transparent);
}
.banner-en {
  margin: 0;
  font-family: var(--font-mono);
  font-size: 12px;
  letter-spacing: 6px;
  color: color-mix(in oklab, var(--accent) 65%, var(--ink-dim));
}
.banner-enter-active { transition: opacity 0.9s ease, transform 0.9s cubic-bezier(0.22, 1, 0.36, 1); }
.banner-leave-active { transition: opacity 0.6s ease, transform 0.6s ease; }
.banner-enter-from { opacity: 0; transform: translateY(22px) scale(0.96); }
.banner-leave-to   { opacity: 0; transform: translateY(-14px); }

/* ---- 氛围层 ---- */
.vignette {
  position: fixed;
  inset: 0;
  z-index: 2;
  pointer-events: none;
  background: radial-gradient(ellipse 80% 75% at 50% 45%, transparent 55%, rgba(0, 0, 0, 0.5) 100%);
}
.grain {
  position: fixed;
  inset: 0;
  z-index: 3;
  pointer-events: none;
  opacity: 0.05;
  mix-blend-mode: overlay;
  background-image: url('data:image/svg+xml;utf8,<svg xmlns="http://www.w3.org/2000/svg" width="180" height="180"><filter id="n"><feTurbulence type="fractalNoise" baseFrequency="0.85" numOctaves="2" stitchTiles="stitch"/><feColorMatrix type="saturate" values="0"/></filter><rect width="100%" height="100%" filter="url(%23n)"/></svg>');
}

/* ---- Toast ---- */
.toast {
  position: fixed;
  top: 32px;
  left: 50%;
  transform: translate(-50%, -20px);
  z-index: 100;
  padding: 12px 22px;
  border-radius: 12px;
  font-size: 14px;
  letter-spacing: 0.3px;
  color: var(--ink);
  background: color-mix(in oklab, var(--card-bg) 88%, var(--danger) 12%);
  border: 1.5px solid var(--danger);
  box-shadow: 0 10px 30px -6px rgba(0, 0, 0, 0.6);
  opacity: 0;
  pointer-events: none;
  backdrop-filter: blur(6px);
  transition: opacity 0.35s ease, transform 0.4s cubic-bezier(0.34, 1.56, 0.64, 1);
}
.toast.show {
  opacity: 1;
  transform: translate(-50%, 0);
}
.toast.success {
  background: color-mix(in oklab, var(--card-bg) 85%, var(--accent) 15%);
  border-color: var(--accent);
  box-shadow:
    0 10px 30px -6px color-mix(in oklab, var(--accent-glow) 50%, #000),
    0 0 30px -4px var(--accent-glow);
}
.toast-icon {
  display: inline-block;
  width: 18px;
  height: 18px;
  margin-right: 10px;
  border-radius: 50%;
  background: var(--danger);
  color: #0a0f17;
  font-weight: 800;
  text-align: center;
  line-height: 18px;
  font-size: 12px;
  vertical-align: middle;
}
.toast.success .toast-icon { background: var(--accent); }

/* ======== 登录卡片 ======== */
.card-wrap {
  position: relative;
  width: 384px;
  transform-origin: left center;
  transition:
    opacity 0.7s cubic-bezier(0.34, 1.56, 0.64, 1) 0.15s,
    transform 0.7s cubic-bezier(0.34, 1.56, 0.64, 1) 0.15s;
}
.card-wrap.off {
  opacity: 0.6;
  transform: scale(0.985);
  cursor: pointer;
  touch-action: none;
  transition-delay: 0s;
}
.card-wrap.off .card {
  pointer-events: none;
  border-color: #1c2433;
  background: #0b101a;
  box-shadow: none;
  filter: saturate(0.15) brightness(0.55) blur(0.7px);
}
.card-wrap.finale {
  opacity: 0;
  transform: translateY(-26px) scale(0.95);
  pointer-events: none;
}

/* 黑暗中手电筒 */
.torch {
  position: absolute;
  inset: -14px;
  z-index: 2;
  border-radius: 28px;
  pointer-events: none;
  opacity: 0;
  transition: opacity 0.7s ease;
  background: radial-gradient(
    circle 110px at var(--tx, 50%) var(--ty, 42%),
    transparent 0%,
    rgba(4, 7, 12, 0.55) 45%,
    rgba(4, 7, 12, 0.92) 72%
  );
}
.card-wrap.off .torch { opacity: 1; }

.card {
  background: var(--card-bg);
  border: 1.5px solid var(--accent);
  border-radius: 18px;
  padding: 30px 30px 22px;
  box-shadow:
    0 0 0 1px color-mix(in oklab, var(--accent) 25%, transparent),
    0 18px 50px -8px color-mix(in oklab, var(--accent-glow) 40%, #000),
    0 0 60px -10px var(--accent-glow),
    inset 0 1px 0 color-mix(in oklab, var(--accent) 20%, transparent);
  backdrop-filter: blur(6px);
  transition: border-color 0.7s ease, background 0.7s ease, box-shadow 0.7s ease, filter 0.7s ease;
}
.card.shake { animation: shake 0.45s cubic-bezier(0.36, 0.07, 0.19, 0.97); }
@keyframes shake {
  10%, 90%      { transform: translateX(-1px); }
  20%, 80%      { transform: translateX(2px); }
  30%, 50%, 70% { transform: translateX(-4px); }
  40%, 60%      { transform: translateX(4px); }
}

.eyebrow {
  margin: 0 0 10px;
  font-family: var(--font-mono);
  font-size: 10px;
  letter-spacing: 3px;
  color: color-mix(in oklab, var(--accent) 80%, var(--ink-dim));
  transition: color 0.6s;
}
.card h1 {
  margin: 0 0 6px;
  font-family: var(--font-display);
  font-weight: 900;
  font-size: 27px;
  letter-spacing: 1px;
  color: var(--ink);
}
.card .sub {
  margin: 0 0 22px;
  font-size: 12.5px;
  color: var(--ink-dim);
  letter-spacing: 0.3px;
}

.field { margin-bottom: 14px; }
.field label {
  display: block;
  font-size: 12px;
  color: var(--ink-dim);
  margin-bottom: 6px;
  letter-spacing: 0.4px;
}
.field input {
  width: 100%;
  background: #0e1420;
  border: 1.5px solid #232b38;
  border-radius: 10px;
  padding: 12px 14px;
  color: var(--ink);
  font: inherit;
  font-size: 14px;
  outline: none;
  transition: border-color 0.25s, box-shadow 0.25s, background 0.25s;
}
.field input::placeholder { color: #4a5364; }
.field input:disabled { opacity: 0.6; }
.field input:focus {
  border-color: var(--accent);
  background: #121a28;
  box-shadow:
    0 0 0 3px color-mix(in oklab, var(--accent) 20%, transparent),
    0 0 18px color-mix(in oklab, var(--accent-glow) 35%, transparent),
    inset 0 0 14px color-mix(in oklab, var(--accent-glow) 10%, transparent);
}

.pass-box { position: relative; }
.pass-box input { padding-right: 12px; }

.error {
  margin: 0 0 4px;
  min-height: 16px;
  font-size: 12px;
  color: var(--danger);
  opacity: 0;
  transform: translateY(-3px);
  transition: opacity 0.25s, transform 0.25s;
}
.error.show { opacity: 1; transform: none; }

.btn {
  width: 100%;
  padding: 12px 14px;
  border: 0;
  border-radius: 10px;
  background: linear-gradient(180deg,
    color-mix(in oklab, var(--accent) 90%, #fff 10%),
    var(--accent) 60%,
    color-mix(in oklab, var(--accent) 85%, #000 15%));
  color: #0a0f17;
  font: inherit;
  font-size: 14px;
  font-weight: 500;
  letter-spacing: 2px;
  cursor: pointer;
  box-shadow:
    0 8px 20px -6px var(--accent-glow),
    inset 0 1px 0 rgba(255, 255, 255, 0.4);
  transition: filter 0.2s, transform 0.1s, box-shadow 0.3s;
}
.btn:hover:not(:disabled)  { filter: brightness(1.08); }
.btn:active:not(:disabled) { transform: translateY(1px); }
.btn:disabled { cursor: default; filter: saturate(0.85); }

/* 演示账号（98）：比登录按钮弱一档，不抢视觉重心 */
.demo-hint {
  margin-top: 10px;
  padding: 8px 10px;
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  width: 100%;
  border: 1px dashed #2a3342;
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.015);
  font-size: 12px;
  line-height: 1.5;
  transition: opacity 0.25s;
}
.demo-hint.disabled { opacity: 0.35; }
.demo-line {
  display: flex;
  align-items: center;
  gap: 5px;
  flex-wrap: wrap;
  min-width: 0;
  flex: 1 1 0;
}
.demo-label { color: var(--ink-dim); }
.demo-line code {
  padding: 1px 6px;
  border-radius: 5px;
  background: #0e1420;
  border: 1px solid #232b38;
  color: var(--ink);
  font-family: var(--font-mono);
  font-size: 12px;
  letter-spacing: 0.3px;
}
.demo-sep { color: #4a5364; }
.demo-role { color: var(--ink-dim); font-size: 11.5px; }
.demo-fill {
  flex: 0 0 auto;
  margin-left: auto;
  padding: 4px 10px;
  border: 1px solid color-mix(in oklab, var(--accent) 45%, #33405a);
  border-radius: 8px;
  background: transparent;
  color: var(--accent);
  font: inherit;
  font-size: 12px;
  line-height: 1.3;
  cursor: pointer;
  transition: background 0.2s, border-color 0.2s;
}
.demo-fill:hover:not(:disabled) {
  background: color-mix(in oklab, var(--accent) 12%, transparent);
}
.demo-fill:active:not(:disabled) { transform: translateY(1px); }
.demo-fill:disabled { cursor: default; }
.demo-showcase {
  flex: 0 0 auto;
  margin-left: auto;
  padding: 2px 0;
  border-bottom: 1px dashed color-mix(in oklab, var(--accent) 45%, #33405a);
  color: var(--accent);
  font-size: 12px;
  line-height: 1.3;
  text-decoration: none;
  transition: color 0.2s, border-color 0.2s;
}
.demo-showcase:hover {
  color: color-mix(in oklab, var(--accent) 80%, #fff);
  border-bottom-color: currentColor;
}
/* 关灯时卡片整体不可点，但演示入口仍可直接点开（plan 107） */
.card-wrap.off .demo-showcase { pointer-events: auto; }

/* 平板 / 窄屏：灯在上、卡片在下，避免横向挤压 */
@media (max-width: 900px) {
  .wrap { padding: 24px 20px calc(28px + env(safe-area-inset-bottom)); }
  .stage { flex-direction: column; gap: 20px; }
  .card-wrap { width: min(420px, 100%); }
}

/* 手机：压缩纵向占用，保证灯绳和卡片按钮同屏；输入框 ≥16px 防 iOS 聚焦放大 */
@media (max-width: 640px) {
  .wrap { padding: 10px 16px calc(10px + env(safe-area-inset-bottom)); }
  .stage { gap: 14px; }
  .card-wrap { width: 100%; }
  .card {
    padding: 20px 18px 16px;
    border-radius: 16px;
  }
  .eyebrow { margin-bottom: 8px; }
  .card h1 { font-size: 22px; letter-spacing: 0; }
  .card .sub { margin-bottom: 14px; font-size: 12px; }
  .field { margin-bottom: 12px; }
  .field input { font-size: 16px; padding: 10px 12px; }
  .btn { padding: 11px 14px; }
  .demo-hint { margin-top: 8px; padding: 7px 9px; gap: 6px; }
  .demo-role { font-size: 11px; }
  .demo-fill { padding: 4px 9px; }
  .toast {
    top: calc(16px + env(safe-area-inset-top));
    max-width: calc(100vw - 32px);
  }
}

/* 矮屏（375×667 / 320×568）：压缩纵向留白，保证整张卡片仍能放进首屏
   —— `98` 在按钮下新增了演示账号块，不压间距会把卡片顶出 667 高（既有 login-lamp 的 12 断言要求卡片完整可见） */
@media (max-width: 640px) and (max-height: 700px) {
  .wrap { padding-top: 4px; }
  .stage { gap: 8px; }
  .card { padding: 10px 14px 8px; }
  .eyebrow { margin-bottom: 2px; }
  .card h1 { margin-bottom: 2px; }
  .card .sub { margin-bottom: 4px; }
  .field { margin-bottom: 7px; }
  .field label { margin-bottom: 4px; }
  .field input { padding: 8px 10px; }
  .error { min-height: 12px; margin-bottom: 0; }
  .btn { padding: 10px 14px; }
  .demo-hint { margin-top: 2px; padding: 3px 8px; gap: 4px; }
}
</style>
