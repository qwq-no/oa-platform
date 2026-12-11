# =============================================================
# 演示套件（B75 起，B76 加节奏预设与设备拆分）入口 —— 一条命令打开浏览器，
# 屏幕上同步显示"这一步在做什么"。
#
#   pwsh e2e/demo.ps1                          有头带字幕，桌面 → 手机 → Agent 三场
#   pwsh e2e/demo.ps1 -Scenario login-desktop  只演桌面登录（1440×900）
#   pwsh e2e/demo.ps1 -Scenario login-mobile   只演手机登录（375×667 触摸）
#   pwsh e2e/demo.ps1 -Scenario agent          只演 Agent 方案卡片
#   pwsh e2e/demo.ps1 -Headless                无头（开发自测，不弹窗）
#   pwsh e2e/demo.ps1 -Video                   顺带录 webm 到 docs/evidence/demo/
#
# 观感参数（看完想改哪个就改哪个，不用改代码）：
#   -Pace normal      节奏预设：calm(500/900) / normal(200/600) / fast(80/300)
#   -SlowMo 200       显式覆盖：每步操作后的慢放（毫秒）
#   -Dwell 600        显式覆盖：字幕停留 / 进入下一步前的停顿（毫秒）
#   -NoCaption        关掉字幕层
#   -NoHighlight      关掉点击描边
#   -CaptionPos auto  字幕位置：auto 窄屏顶部 / br 右下 / bl 左下 / tc 顶部居中
#   -CaptionScale 1   字幕字号倍率（0.9–1.4）
#   -FailHold 10000   失败后窗口保持时长（毫秒）
#   -Shot             顺带拍关键帧到 -ShotDir（默认关：登录页首次截图 7.2s，画面会定住）
#   -ExecuteApproval  入口 A 也真执行（默认只走到强确认与改判，不动演示待办）
#
# 不影响门禁：demo spec 在 e2e/specs/demo/ 下，默认 config 用 testIgnore 排除。
# =============================================================
param(
    [string]$Scenario,
    [switch]$Headless,
    [ValidateSet('calm', 'normal', 'fast')]
    [string]$Pace = 'normal',
    [int]$SlowMo,
    [int]$Dwell,
    [switch]$NoCaption,
    [switch]$NoHighlight,
    [int]$FailHold = 10000,
    [string]$CaptionPos = 'auto',
    [double]$CaptionScale = 1,
    [switch]$Video,
    [switch]$Shot,
    [switch]$ExecuteApproval,
    # 自测：在第 N 步故意失败，用来验证「失败停在现场 + -FailHold」（正常演示不用）
    [int]$SelfTestFail = 0,
    # 关键帧截图目录（相对仓库根或绝对路径），默认 docs/evidence/B76
    [string]$ShotDir = 'docs/evidence/B76'
)

$ErrorActionPreference = 'Continue'
$Root = Split-Path -Parent $PSScriptRoot
Push-Location $Root
$Total = [Diagnostics.Stopwatch]::StartNew()

function Test-PortHost([string]$HostName, [int]$Port) {
    $client = New-Object Net.Sockets.TcpClient
    try {
        $ok = $client.ConnectAsync($HostName, $Port).Wait(800) -and $client.Connected
        return $ok
    } catch {
        return $false
    } finally {
        $client.Close()
    }
}
# vite 常只监听 [::1]，只探 127.0.0.1 会误判"没起"
function Test-Port([int]$Port) {
    if (Test-PortHost '127.0.0.1' $Port) { return $true }
    return (Test-PortHost '::1' $Port)
}

# ---- 把参数翻译成环境变量（demo.config.js / utils/demo.js 只读环境变量）----
$Presets = @{
    calm   = @{ SlowMo = 500; Dwell = 900 }
    normal = @{ SlowMo = 200; Dwell = 600 }
    fast   = @{ SlowMo = 80;  Dwell = 300 }
}
$EffSlowMo = if ($PSBoundParameters.ContainsKey('SlowMo')) { $SlowMo } else { $Presets[$Pace].SlowMo }
$EffDwell  = if ($PSBoundParameters.ContainsKey('Dwell'))  { $Dwell }  else { $Presets[$Pace].Dwell }
$PaceNote  = if ($PSBoundParameters.ContainsKey('SlowMo') -or $PSBoundParameters.ContainsKey('Dwell')) { '（命令行显式值覆盖预设）' } else { '' }

$env:DEMO_HEADLESS        = if ($Headless) { '1' } else { '0' }
$env:DEMO_PACE            = $Pace
$env:DEMO_SLOWMO          = "$EffSlowMo"
$env:DEMO_DWELL           = "$EffDwell"
$env:DEMO_CAPTION         = if ($NoCaption) { '0' } else { '1' }
$env:DEMO_HIGHLIGHT       = if ($NoHighlight) { '0' } else { '1' }
$env:DEMO_FAIL_HOLD       = "$FailHold"
$env:DEMO_CAPTION_POS     = $CaptionPos
$env:DEMO_CAPTION_SCALE   = "$CaptionScale"
$env:DEMO_VIDEO           = if ($Video) { '1' } else { '0' }
$env:DEMO_SHOT            = if ($Shot) { '1' } else { '0' }
$env:DEMO_STEP_FAIL       = "$SelfTestFail"
$env:DEMO_EXEC_APPROVAL   = if ($ExecuteApproval) { '1' } else { '0' }
$env:DEMO_SHOT_DIR        = $ShotDir

$Scenarios = @{
    'login-desktop' = '01 登录桌面'
    'login-mobile'  = '02 登录手机'
    login           = '登录'          # 旧名兼容：桌面 + 手机两场都跑
    agent           = '06 Agent'
}
$Grep = $null
if ($Scenario) {
    $Grep = if ($Scenarios.ContainsKey($Scenario)) { $Scenarios[$Scenario] } else { $Scenario }
}

Write-Host '=== 演示套件（B76）：桌面 / 手机拆开 + 节奏预设 + 耗时测量 ===' -ForegroundColor Cyan
Write-Host ("  场景     {0}" -f $(if ($Grep) { "$Scenario → grep '$Grep'" } else { '全部（桌面 → 手机 → Agent）' }))
Write-Host ("  浏览器   {0}，slowMo {1}ms，字幕停留 {2}ms" -f $(if ($Headless) { '无头' } else { '有头（会弹窗）' }), $EffSlowMo, $EffDwell)
Write-Host ("  节奏     -Pace {0} {1}" -f $Pace, $PaceNote)
Write-Host ("  字幕     {0}，位置 {1}，字号 ×{2}" -f $(if ($NoCaption) { '关' } else { '开' }), $CaptionPos, $CaptionScale)
Write-Host ("  描边     {0}，失败保持 {1}ms，录屏 {2}，关键帧 {3}" -f $(if ($NoHighlight) { '关' } else { '开' }), $FailHold, $(if ($Video) { '开' } else { '关' }), $(if ($Shot) { "开 → $ShotDir" } else { '关（加 -Shot 才拍，截图很贵）' }))
if ($ExecuteApproval) { Write-Host '  注意：-ExecuteApproval 会真的执行审批方案（会消耗演示待办）' -ForegroundColor Yellow }

# ---- 服务检查：demo 是给人看的，服务不在就直接说清楚，不要跑出一堆红 ----
$missing = @()
if (-not (Test-Port 5173)) { $missing += '前端 5173' }
if (-not (Test-Port 8080)) { $missing += '网关 8080' }
if ($missing.Count) {
    Write-Host ''
    Write-Host ("  缺少服务：{0}" -f ($missing -join ' / ')) -ForegroundColor Red
    Write-Host '  先起服务：pwsh scripts/start-all.ps1 -SkipBuild' -ForegroundColor Yellow
    Pop-Location
    exit 2
}

# ---- 跑 ----
$pwArgs = @('--prefix', 'e2e', 'playwright', 'test', '--config=e2e/demo.config.js')
if ($Grep) { $pwArgs += "--grep=$Grep" }
$out = & npx @pwArgs *>&1
$code = $LASTEXITCODE
$out | ForEach-Object { "$_" }

# ---- 录屏产物清单 ----
if ($Video) {
    $dir = Join-Path $Root 'docs/evidence/demo'
    if (Test-Path $dir) {
        $webm = Get-ChildItem $dir -Filter *.webm -ErrorAction SilentlyContinue | Sort-Object LastWriteTime -Descending
        if ($webm) {
            Write-Host ''
            Write-Host '=== 录屏产物 ===' -ForegroundColor Cyan
            $webm | ForEach-Object { Write-Host ("  {0}  ({1:N0} KB)" -f $_.FullName, ($_.Length / 1KB)) }
        }
    }
}

Write-Host ''
if ($code -eq 0) {
    Write-Host ("demo: 跑完，用时 {0:N1}s" -f $Total.Elapsed.TotalSeconds) -ForegroundColor Green
} else {
    Write-Host ("demo: 失败，退出码 {0}，用时 {1:N1}s（窗口上已停在出错那一步）" -f $code, $Total.Elapsed.TotalSeconds) -ForegroundColor Red
}
Pop-Location
exit $code
