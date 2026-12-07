<#
.SYNOPSIS
    分路径提交（D-13）：只提交本层白名单内的改动，别把另一个会话暂存的文件带进提交。

.DESCRIPTION
    为什么不是 `git add` + `git commit`：
      `git add` 不会串，裸 `git commit` 才会——它提交 index 里的全部内容。
      所以这里统一用 path-scoped 形态：`git commit -m <Message> -- <白名单路径…>`，
      只按工作区内容提交列出的路径，index 里别人的暂存一律不碰（也仍是暂存状态）。

    已知边界：path-scoped 提交按工作区内容取文件，因此
      - 工作区里已删除的文件会正常提交删除；
      - 只有 index 里的删除（`git rm --cached`）表达不了，会拒绝并提示。

.EXAMPLE
    pwsh scripts/commit-layer.ps1 -Layer 后端 -Batch 22 -Message "B22 chore(scripts): 新增分路径提交脚本"

.NOTES
    白名单硬编码在本文件里（可读性优先）。仓库级文件（.gitignore、README.md、
    docker-compose.yml、本脚本）两层共用：它们不属于某一层，但两层都可能改到。
#>
#Requires -Version 7.0
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [ValidateSet('后端', '前端')]
    [string]$Layer,

    [Parameter(Mandatory = $true)]
    [ValidateRange(1, 999)]
    [int]$Batch,

    [Parameter(Mandatory = $true)]
    [string]$Message
)

$ErrorActionPreference = 'Stop'

# 以 git 认定的仓库根为准，避免在子目录里跑时路径对不上
$repoRoot = (& git rev-parse --show-toplevel 2>$null)
if (-not $repoRoot) {
    Write-Host '[拒绝] 当前目录不在 git 仓库内。'
    exit 1
}
Push-Location $repoRoot
try {
    # 注意：根 AGENTS.md 被 .gitignore 忽略（本地约定文件），故不在白名单里；
    # 白名单只收已跟踪或本批新建的路径，否则 pathspec 会报 "did not match"。
    # B29 / D-17 起 docs/ 整体不入库，白名单不再含 docs/evidence/
    $shared = @(
        '.gitignore'
        'README.md'
        'docker-compose.yml'       # 容器编排不属于某一层，两层都可能改
        'scripts/commit-layer.ps1' # 自举：本脚本自己也要能被提交
    )

    $whitelist = switch ($Layer) {
        '后端' {
            @(
                'oa-business-service/'
                'oa-ai-service/'
                'oa-gateway/'
                'oa-system-service/'
                'oa-common/'
                'sql/'
                'scripts/gate.ps1'
                'scripts/check-layering.ps1'
                'scripts/e2e-*.ps1'
                'scripts/start-all.ps1'
                'test/fixtures/'
            ) + $shared
        }
        '前端' {
            @(
                'oa-frontend/'
                'e2e/'
                'playwright.config.mjs'
                'scripts/ui-*.mjs'
            ) + $shared
        }
    }

    # 1) 信息必须带本批批次号，防手滑提交到错批次
    $batchTag = "B$Batch"
    if (-not $Message.Contains($batchTag)) {
        Write-Host "[拒绝] -Message 必须包含批次号 $batchTag；实际：$Message"
        exit 2
    }

    # 2) 白名单没有改动就退出，防空白提交
    $status = & git status --short -- $whitelist
    if (-not $status) {
        Write-Host "[拒绝] $Layer 白名单内没有改动，不提交空批次。"
        Write-Host "       白名单：$($whitelist -join '  ')"
        exit 3
    }

    # 3) index 里的删除 path-scoped 表达不了（会把文件按工作区内容再提交一次），先拦住
    $stagedDeletes = @($status | Where-Object { $_ -match '^D ' -or $_ -match '^D\s' })
    if ($stagedDeletes.Count -gt 0) {
        Write-Host '[拒绝] 检测到 index 中的删除（git rm --cached），path-scoped 提交无法表达：'
        $stagedDeletes | ForEach-Object { Write-Host "       $_" }
        Write-Host '       这类改动请单独做一次 index 提交（D-13 卫生类改动），不要混进本批。'
        exit 4
    }

    Write-Host "[$Layer] 白名单内改动（$($status.Count) 项）："
    $status | ForEach-Object { Write-Host "  $_" }
    Write-Host ''

    # 4) 先按路径暂存：path-scoped 提交不认识 index 里没有的新文件，
    #    而 git add 本身不会串层（它只加白名单，别人的暂存原样保留）。
    & git add -A -- $whitelist
    if ($LASTEXITCODE -ne 0) {
        Write-Host "[失败] git add 退出码 $LASTEXITCODE"
        exit $LASTEXITCODE
    }

    # 5) 只提交列出的路径：index 里其他人的暂存既不会被带上，也不会被清掉
    & git commit -q -m $Message -- $whitelist
    if ($LASTEXITCODE -ne 0) {
        Write-Host "[失败] git commit 退出码 $LASTEXITCODE"
        exit $LASTEXITCODE
    }

    # 6) 让人一眼看到这次提交到底进了什么
    & git show --stat --oneline -1
    Write-Host ''
    Write-Host ('提交后仍未提交（本层之外，属别的会话）：')
    $rest = & git status --short
    if ($rest) { $rest | ForEach-Object { Write-Host "  $_" } } else { Write-Host '  （无）' }
}
finally {
    Pop-Location
}
