import { defineConfig } from '@playwright/test'
import { outDir } from './paths.js'

export default defineConfig({
  testDir: './specs',
  // 演示套件（B75）有自己的 config 和节奏（有头、慢放、字幕），
  // 绝不能进门禁：这里的 94 项 UI 计数必须保持不变。
  testIgnore: ['**/demo/**'],
  outputDir: outDir,
  fullyParallel: false,
  workers: 1,
  retries: 0,
  timeout: 180_000,
  expect: { timeout: 10_000 },
  reporter: [['line']],
  use: {
    baseURL: 'http://localhost:5173',
    channel: 'chrome',
    headless: true,
    viewport: { width: 1600, height: 1000 },
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
    actionTimeout: 15_000,
    navigationTimeout: 30_000,
  },
})
