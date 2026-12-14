# =============================================================
# 演示套件（B75 起；B76 加节奏预设与设备拆分；B79 按设备分组 + 窗口放得下；
#           B77 补齐 6 个场景 + -List + 按演示顺序逐个跑）
#
#   pwsh e2e/demo.ps1                          有头带字幕，**先整组桌面、再整组手机**
#   pwsh e2e/demo.ps1 -List                    只列出场景与分组，不启动浏览器
#   pwsh e2e/demo.ps1 -Group desktop           只跑桌面组：登录 → 请假 → Agent → 问答 → 补卡 → 归档
#   pwsh e2e/demo.ps1 -Group mobile            只跑手机组：login-mobile
#   pwsh e2e/demo.ps1 -Scenario login-desktop  只演桌面登录
#   pwsh e2e/demo.ps1 -Scenario login-mobile   只演手机登录（375×667 触摸）
#   pwsh e2e/demo.ps1 -Scenario leave          只演请假多级审批
#   pwsh e2e/demo.ps1 -Scenario agent          只演 Agent 方案卡片
#   pwsh e2e/demo.ps1 -Scenario kb             只演知识库问答
#   pwsh e2e/demo.ps1 -Scenario makeup         只演补卡闭环
#   pwsh e2e/demo.ps1 -Scenario archive        只演归档闭环
#   pwsh e2e/demo.ps1 -Headless                无头（开发自测，不弹窗）
#   pwsh e2e/demo.ps1 -Video                   顺带录 webm 到 docs/evidence/demo/
#   pwsh e2e/demo.ps1 -NoLoginUi               录屏时跳过登录页/退出登录（接口注入会话；默认仍走真实登录）
#
# 顺序：文件编号 = 场景编号（01/02 登录、03 请假、04 补卡、05 归档、06 问答、07 Agent），
#       但**演示顺序**按下面的 `$Order` 走（登录 → 请假 → Agent → 问答 → 补卡 → 归档），
#       所以桌面组是**一个场景一次 playwright**，不是一次 grep 全部。
#
# 窗口：默认读主屏工作区，自动把视口收进屏内（1080p/125% 下 1440×900 会超出，
#       右下角字幕就看不见了）；要强制全屏演示用 -Size 1440x900。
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
#   -Offline          拦掉所有外网请求（验证字体等不到也不会卡住演示）
#   -SlowFont 5000    外网请求先拖 5s 再断（专门复现「外链字体卡住首屏」）
#   -FontWait 800     等字体上限（毫秒，0 = 无限等，用于和旧行为对比）
#
# 不影响门禁：demo spec 在 e2e/specs/demo/ 下，默认 config 用 testIgnore 排除。
# =============================================================
param(
    [string]$Scenario,
    [ValidateSet('all', 'desktop', 'mobile')]
    [string]$Group = 'all',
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
    # 计划 `99`：跳过登录页/退出登录（接口取 token 写 localStorage，再直接进系统）；现场演示不传
    [switch]$NoLoginUi,
    [switch]$Shot,
    [switch]$ExecuteApproval,
    [switch]$Offline,
    # 只列出场景清单与分组（B77 加的：演示前挑场景用，不启动浏览器）
    [switch]$List,
    # 外网请求先拖 N 毫秒再断（模拟慢网/外链字体卡住），0 = 不拖
    [int]$SlowFont = 0,
    # 等字体的上限（毫秒），0 = 无限等（复现 `79` 之前的旧行为做对比）
    [int]$FontWait = 800,
    # 手动指定视口（默认按屏幕工作区自动算）；想全屏演示时用 1440x900
    [string]$Size,
    # 自测：在第 N 步故意失败，用来验证「失败停在现场 + -FailHold」（正常演示不用）
    [int]$SelfTestFail = 0,
    # 关键帧截图目录（相对仓库根或绝对路径），默认 docs/evidence/B79
    [string]$ShotDir = 'docs/evidence/B79'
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

# ---- 窗口：读主屏工作区，算一个「连标签栏/地址栏一起算上也不会被切掉」的视口 ----
# 现象（B79 用户反馈）：1440×900 是**页面区**，浏览器窗口还要加 ~90px chrome；
# 1080p + 125% 缩放下工作区只有 912px，1440×900 的窗口底边就被切掉了。
$Work = $null
try {
    Add-Type -AssemblyName System.Windows.Forms -ErrorAction Stop
    $wa = [System.Windows.Forms.Screen]::PrimaryScreen.WorkingArea
    if ($wa.Width -gt 0 -and $wa.Height -gt 0) { $Work = @{ W = $wa.Width; H = $wa.Height } }
} catch {
    # 无桌面会话（CI / 远程）时读不到，退回默认值，不影响演示
}

$SizeNote = ''
if ($Size) {
    if ($Size -notmatch '^\s*(\d{3,4})\s*[xX×]\s*(\d{3,4})\s*$') {
        Write-Host ("  -Size 格式不对：'{0}'，应为 1440x900 这种" -f $Size) -ForegroundColor Red
        Pop-Location
        exit 2
    }
    $vpW = [int]$Matches[1]
    $vpH = [int]$Matches[2]
    if ($vpW -lt 800 -or $vpH -lt 600) {
        Write-Host ("  -Size {0}x{1} 太小了（最小 800x600）" -f $vpW, $vpH) -ForegroundColor Red
        Pop-Location
        exit 2
    }
    $SizeNote = '（-Size 指定）'
} elseif ($Work) {
    # 留 40px 横向 / 160px 纵向给窗口边框与标签栏、地址栏、书签栏
    $vpW = [Math]::Max(800, [Math]::Min(1440, $Work.W - 40))
    $vpH = [Math]::Max(600, [Math]::Min(900, $Work.H - 160))
} else {
    $vpW = 1440
    $vpH = 900
    $SizeNote = '（读不到屏幕工作区，按默认 1440x900）'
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
$env:DEMO_SKIP_LOGIN      = if ($NoLoginUi) { '1' } else { '0' }
$env:DEMO_SHOT            = if ($Shot) { '1' } else { '0' }
$env:DEMO_STEP_FAIL       = "$SelfTestFail"
$env:DEMO_EXEC_APPROVAL   = if ($ExecuteApproval) { '1' } else { '0' }
$env:DEMO_SHOT_DIR        = $ShotDir
$env:DEMO_OFFLINE         = if ($Offline) { '1' } else { '0' }
$env:DEMO_SLOW_FONT       = "$SlowFont"
$env:DEMO_FONT_WAIT       = "$FontWait"
$env:DEMO_VIEWPORT        = "$($vpW)x$($vpH)"
# 屏幕工作区也给 spec，让它能断言「窗口真的没超出屏幕」（B79 §一.4）
$env:DEMO_WORK            = if ($Work) { "$($Work.W)x$($Work.H)" } else { '' }

# 场景清单（`-List` 与 `-Scenario` 共用）：key = 命令行名字，Grep 匹配 spec 的 test 标题前缀。
# 编号顺序 = 文件顺序；演示顺序见 `$Order`。
$Scenarios = [ordered]@{
    'login-desktop' = @{ Title = '01 登录桌面（台灯开与关）'; Group = 'desktop'; Grep = '01 登录桌面' }
    'login-mobile'  = @{ Title = '02 登录手机（375 触摸 + 抽屉导航）'; Group = 'mobile'; Grep = '02 登录手机' }
    'leave'         = @{ Title = '03 请假多级审批（提交 → 两级 → 撤销）'; Group = 'desktop'; Grep = '03 请假多级' }
    'makeup'        = @{ Title = '04 补卡闭环（提交 → 批准 → 记录出现）'; Group = 'desktop'; Grep = '04 补卡' }
    'archive'       = @{ Title = '05 归档闭环（生成即归档 → 检索 → 扫描）'; Group = 'desktop'; Grep = '05 归档' }
    'kb'            = @{ Title = '06 知识库问答（真模型 + 引用 + 拒答）'; Group = 'desktop'; Grep = '06 知识库问答' }
    'agent'         = @{ Title = '07 Agent 方案卡片（改判 / 强确认 / 撤回）'; Group = 'desktop'; Grep = '07 Agent' }
}
# 旧名兼容：`-Scenario login` = 桌面 + 手机两场都跑
$Scenarios.Add('login', @{ Title = '01 + 02 登录（桌面与手机）'; Group = 'all'; Grep = '(01 登录桌面|02 登录手机)' })
# 演示顺序（计划 `77` §一.五：登录桌面 → 请假 → Agent → 问答 → 补卡 → 归档）
$Order = @{
    desktop = @('login-desktop', 'leave', 'agent', 'kb', 'makeup', 'archive')
    mobile  = @('login-mobile')
    all     = @('login-desktop', 'leave', 'agent', 'kb', 'makeup', 'archive', 'login-mobile')
}

if ($List) {
    Write-Host '=== 演示场景清单（-Scenario 后面的名字就是第一列）===' -ForegroundColor Cyan
    foreach ($g in @('desktop', 'mobile')) {
        Write-Host ("  [{0}]" -f $g) -ForegroundColor Yellow
        $i = 1
        foreach ($k in $Order[$g]) {
            Write-Host ("    {0,2}. {1,-14} {2}" -f $i, $k, $Scenarios[$k].Title)
            $i++
        }
    }
    Write-Host ''
    Write-Host ('  单跑一个：pwsh e2e/demo.ps1 -Scenario <名字>') -ForegroundColor DarkGray
    Write-Host ('  跑一整组：pwsh e2e/demo.ps1 -Group desktop   （顺序同上，一个场景一次 playwright）') -ForegroundColor DarkGray
    Pop-Location
    exit 0
}

# ---- 决定跑几轮（每个场景一轮，顺序按 `$Order`，不在设备之间来回跳）----
$Runs = @()
if ($Scenario) {
    $s = if ($Scenarios.Contains($Scenario)) { $Scenarios[$Scenario] } else { $null }
    $g = if ($s) { $s.Grep } else { $Scenario }
    $Runs += @{ Name = "$Scenario → grep '$g'"; Grep = $g }
    if ($PSBoundParameters.ContainsKey('Group') -and $Group -ne 'all') {
        Write-Host ("  注意：给了 -Scenario，-Group {0} 就不起作用了" -f $Group) -ForegroundColor Yellow
    }
} else {
    $pick = if ($Group -eq 'all') { $Order.all } else { $Order[$Group] }
    foreach ($k in $pick) {
        $Runs += @{ Name = "$($Scenarios[$k].Title) → grep '$($Scenarios[$k].Grep)'"; Grep = $Scenarios[$k].Grep }
    }
}

Write-Host '=== 演示套件（B77）：6 个场景、窗口按屏幕收、按演示顺序逐个跑 ===' -ForegroundColor Cyan
Write-Host ("  屏幕     {0}" -f $(if ($Work) { "主屏工作区 $($Work.W)×$($Work.H)（视口留 40/160 余量）" } else { '读不到桌面会话，按 1440×900 走' }))
Write-Host ("  视口     {0}×{1}{2}，窗口 ≈ 视口 + 边框/标签栏" -f $vpW, $vpH, $SizeNote)
Write-Host ("  顺序     {0}" -f (($Runs | ForEach-Object { $_.Name }) -join '  ⇒  '))
Write-Host ("  浏览器   {0}，slowMo {1}ms，字幕停留 {2}ms" -f $(if ($Headless) { '无头' } else { '有头（会弹窗）' }), $EffSlowMo, $EffDwell)
Write-Host ("  节奏     -Pace {0} {1}" -f $Pace, $PaceNote)
Write-Host ("  字幕     {0}，位置 {1}，字号 ×{2}" -f $(if ($NoCaption) { '关' } else { '开' }), $CaptionPos, $CaptionScale)
Write-Host ("  描边     {0}，失败保持 {1}ms，录屏 {2}，关键帧 {3}" -f $(if ($NoHighlight) { '关' } else { '开' }), $FailHold, $(if ($Video) { '开' } else { '关' }), $(if ($Shot) { "开 → $ShotDir" } else { '关（加 -Shot 才拍，截图很贵）' }))
Write-Host ("  登录页   {0}" -f $(if ($NoLoginUi) { '跳过（接口注入会话，不出现登录页/退出登录）' } else { '保留（走真实登录页）' }))
if ($Offline) { Write-Host '  离线     外网请求会被拦掉（验证字体等不到也不卡演示）' -ForegroundColor Yellow }
if ($SlowFont -gt 0) { Write-Host ("  慢网     外网请求拖 {0}ms 再断（模拟外链字体卡住首屏）" -f $SlowFont) -ForegroundColor Yellow }
Write-Host ("  字体     最多等 {0}ms{1}" -f $FontWait, $(if ($FontWait -le 0) { '（0 = 无限等，旧行为）' } else { '' }))
if ($ExecuteApproval) { Write-Host '  注意：-ExecuteApproval 会真的执行审批方案（会消耗演示待办）' -ForegroundColor Yellow }
# 视口比工作区还大就直接说清楚，别等截出来才发现字幕在屏幕外
if ($Work -and ($vpW -gt $Work.W -or ($vpH + 100) -gt $Work.H)) {
    Write-Host ("  警告：视口 {0}×{1} 加上浏览器边框可能超出工作区 {2}×{3}，右下角字幕会被切掉" -f $vpW, $vpH, $Work.W, $Work.H) -ForegroundColor Yellow
}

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

# ---- 跑（每组一次 playwright，组内顺序按文件名；组与组之间不加停顿）----
$code = 0
foreach ($run in $Runs) {
    Write-Host ''
    Write-Host ("=== 跑：{0} ===" -f $run.Name) -ForegroundColor Cyan
    $pwArgs = @('--prefix', 'e2e', 'playwright', 'test', '--config=e2e/demo.config.js', "--grep=$($run.Grep)")
    $out = & npx @pwArgs *>&1
    $rc = $LASTEXITCODE
    $out | ForEach-Object { "$_" }
    if ($rc -ne 0 -and $code -eq 0) { $code = $rc }
}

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
