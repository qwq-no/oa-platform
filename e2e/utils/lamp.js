/**
 * 登录页台灯的公共测量工具（B68）。
 *
 * `--on` 在 `Login.vue` 里带 `transition: --on .9s ease`，所以「等固定 900ms 再读」
 * 会和过渡一样长 —— 读到的值停在 0.8x~0.97（门禁偶发红，`B68`）。这里统一改成
 * 轮询到目标值：容差不变（0.02），只是不再赌过渡的结束时刻。
 */

/** 读当前 `--on`（字符串，可能是 '' 表示未定义） */
export const lampOn = (page) =>
  page.evaluate(() => getComputedStyle(document.documentElement).getPropertyValue('--on').trim())

/**
 * 轮询 `--on` 直到 |值-期望| < tol（容差 0.02 不变），进入容差后再最多等 `settle` ms
 * 让过渡走到精确目标值，这样日志里能看到真正的 1 / 0 而不是 0.98。
 * @returns {{ok: boolean, detail: string, spent: number}} 失败时 detail 带最后一次读到的值
 */
export async function waitLampOn(page, want, { tol = 0.02, timeout = 3000, interval = 80, settle = 800 } = {}) {
  const t0 = Date.now()
  let last = ''
  let hitAt = 0
  for (;;) {
    last = await lampOn(page)
    const v = Number(last)
    const inTol = Math.abs(v - want) < tol
    if (inTol && !hitAt) hitAt = Date.now()
    if (inTol && v === want) {
      return { ok: true, detail: `--on=${last}（${Date.now() - t0}ms 到目标 ${want}，过渡已走完）`, spent: Date.now() - t0 }
    }
    if (inTol && Date.now() - hitAt >= settle) {
      return { ok: true, detail: `--on=${last}（${Date.now() - t0}ms 进入容差，过渡未完全结束，期望 ${want}）`, spent: Date.now() - t0 }
    }
    if (!inTol && Date.now() - t0 >= timeout) {
      return { ok: false, detail: `--on 一直=${last}，期望 ${want}（超时 ${timeout}ms）`, spent: Date.now() - t0 }
    }
    await page.waitForTimeout(interval)
  }
}

/** 等网页字体换完（Noto Sans/Serif SC 分片很多，换完前文字换行数不同 → 高度差几像素） */
export async function waitFonts(page, settle = 200) {
  await page.evaluate(() => document.fonts.ready)
  await page.waitForTimeout(settle)
}
