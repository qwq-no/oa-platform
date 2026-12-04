#!/usr/bin/env node
// 过渡：门禁仍调用本文件，实际跑 Playwright。B16 把门禁改成 npx playwright test 后可删。
import { spawnSync } from 'node:child_process'
import { resolve, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const e2e = resolve(dirname(fileURLToPath(import.meta.url)), '..', 'e2e')
const r = spawnSync('npx', ['playwright', 'test', '--reporter=line'], { cwd: e2e, stdio: 'inherit', shell: true })
process.exit(r.status ?? 1)
