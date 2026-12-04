// 根目录入口：让 `npx --prefix e2e playwright test` 在仓库根也能发现 spec（B14）。
// 配置本体在 e2e/playwright.config.js，这里只改 testDir 的解析基准。
import base from './e2e/playwright.config.js'

export default { ...base, testDir: './e2e/specs' }
