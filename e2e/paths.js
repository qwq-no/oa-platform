import { resolve, isAbsolute } from 'node:path'
import { fileURLToPath } from 'node:url'

export const repoRoot = resolve(fileURLToPath(new URL('.', import.meta.url)), '..')

/** 证据/产物目录：PW_OUT_DIR（绝对路径或相对仓库根）优先，否则 docs/evidence/_pw */
export const outDir = process.env.PW_OUT_DIR
  ? (isAbsolute(process.env.PW_OUT_DIR) ? process.env.PW_OUT_DIR : resolve(repoRoot, process.env.PW_OUT_DIR))
  : resolve(repoRoot, 'docs/evidence/_pw')
