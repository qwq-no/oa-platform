/**
 * 演示套件（B75）专用配置 —— **不受门禁影响**：
 * `testDir` 只指 `./specs/demo`，且默认的 `e2e/playwright.config.js` 里
 * 用 `testIgnore` 把 `specs/demo/**` 排除掉，所以 `gate.ps1 -E2E` 的
 * `pw 94` 计数不变。
 *
 * 所有观感参数由 `e2e/demo.ps1` 通过环境变量注入，这里只做读取。
 */
import { defineConfig } from '@playwright/test'
import { resolve } from 'node:path'
import { repoRoot } from './paths.js'

const flag = (v, d = true) => (v === undefined || v === '' ? d : !['0', 'false', 'no'].includes(String(v).toLowerCase()))
const int = (v, d) => (v === undefined || v === '' || Number.isNaN(Number(v)) ? d : Math.round(Number(v)))

const headless = flag(process.env.DEMO_HEADLESS, false)
const slowMo = int(process.env.DEMO_SLOWMO, 350)
const videoOn = flag(process.env.DEMO_VIDEO, false)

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
    viewport: { width: 1440, height: 900 },
    // 慢放只作用于浏览器操作，不改变断言/等待逻辑
    launchOptions: { slowMo },
    // 录屏：先落到 outputDir，场景末尾由 `saveVideo()` 另存到 docs/evidence/demo/
    video: videoOn ? { mode: 'on', size: { width: 1440, height: 900 } } : 'off',
    trace: 'off',
    screenshot: 'off',
    actionTimeout: 20_000,
    navigationTimeout: 45_000,
  },
})
