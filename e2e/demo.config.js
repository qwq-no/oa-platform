/**
 * 演示套件（B75）专用配置 —— **不受门禁影响**：
 * `testDir` 只指 `./specs/demo`，且默认的 `e2e/playwright.config.js` 里
 * 用 `testIgnore` 把 `specs/demo/**` 排除掉，所以 `gate.ps1 -E2E` 的
 * `pw 94` 计数不变。
 *
 * 所有观感参数由 `e2e/demo.ps1` 通过环境变量注入，这里只做读取。
 * B79 起视口也由 ps1 按**主屏工作区**算好注入（`DEMO_VIEWPORT=1440x752`），
 * 免得 1080p + 缩放时窗口比屏幕高、右下角字幕被切掉。
 */
import { defineConfig } from '@playwright/test'
import { resolve } from 'node:path'
import { repoRoot } from './paths.js'

const flag = (v, d = true) => (v === undefined || v === '' ? d : !['0', 'false', 'no'].includes(String(v).toLowerCase()))
const int = (v, d) => (v === undefined || v === '' || Number.isNaN(Number(v)) ? d : Math.round(Number(v)))
/** `1440x752` → `{ width: 1440, height: 752 }`；格式不对就用默认值 */
const size = (v, dw = 1440, dh = 900) => {
  const m = /^\s*(\d{3,4})\s*[xX×]\s*(\d{3,4})\s*$/.exec(String(v || ''))
  return m ? { width: Number(m[1]), height: Number(m[2]) } : { width: dw, height: dh }
}

const headless = flag(process.env.DEMO_HEADLESS, false)
const slowMo = int(process.env.DEMO_SLOWMO, 350)
const videoOn = flag(process.env.DEMO_VIDEO, false)
const viewport = size(process.env.DEMO_VIEWPORT)

export default defineConfig({
  testDir: './specs/demo',
  outputDir: resolve(repoRoot, '.run/demo-artifacts'),
  fullyParallel: false,
  workers: 1,
  retries: 0,
  timeout: 180_000,
  expect: { timeout: 15_000 },
  reporter: [['line']],
  use: {
    baseURL: 'http://localhost:5173',
    channel: 'chrome',
    headless,
    viewport,
    // 慢放只作用于浏览器操作，不改变断言/等待逻辑
    // `--window-size` 与视口同值：让窗口尺寸 = 视口尺寸，不再被 chrome 自己撑大
    launchOptions: { slowMo, args: [`--window-size=${viewport.width},${viewport.height}`] },
    // 录屏：先落到 outputDir，场景末尾由 `saveVideo()` 另存到 docs/evidence/demo/
    video: videoOn ? { mode: 'on', size: viewport } : 'off',
    trace: 'off',
    screenshot: 'off',
    actionTimeout: 20_000,
    navigationTimeout: 45_000,
  },
})
