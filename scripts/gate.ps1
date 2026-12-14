# =============================================================
# 统一门禁入口：一条命令跑完"编译 / 后端全量 / 前端单测 / 静态检查"
#   pwsh scripts/gate.ps1            默认档（不需要服务）
#   pwsh scripts/gate.ps1 -E2E       加跑 端到端 + UI（Playwright 印章方案 + shortcuts，需要 start-all.ps1 已起服务）
#   pwsh scripts/gate.ps1 -E2E -OutDir docs/evidence/_tmp   指定 UI 截图目录（默认 docs/evidence/_gate）
#   pwsh scripts/gate.ps1 -SkipBuild 跳过编译轴
#   pwsh scripts/gate.ps1 -Package   编译轴用 package（会重写 jar；服务在跑时可能撞锁）
#
# 每轴一行：  PASS|FAIL  轴名  数字
# 末尾：      gate: 通过 N/M 轴，用时 Xs
# 任一轴 FAIL → 退出码 1
# =============================================================
param(
    [switch]$E2E,
    [switch]$SkipBuild,
    [switch]$Package,
    # UI 轴（Playwright）的截图/产物目录，相对仓库根或绝对路径；默认 docs/evidence/_gate
    [string]$OutDir
)

$ErrorActionPreference = 'Continue'
$Root = Split-Path -Parent $PSScriptRoot
Push-Location $Root
$Total = [Diagnostics.Stopwatch]::StartNew()

$script:Axes = 0
$script:Passed = 0
$script:Failed = 0

$LogDir = Join-Path ([IO.Path]::GetTempPath()) 'oa-gate'
New-Item -ItemType Directory -Force -Path $LogDir | Out-Null

function Axis($Name, $Ok, $Num) {
    $script:Axes++
    $cn = '{0,-14}' -f $Name
    if ($Ok) {
        $script:Passed++
        Write-Host ("PASS  {0}{1}" -f $cn, $Num) -ForegroundColor Green
    } else {
        $script:Failed++
        Write-Host ("FAIL  {0}{1}" -f $cn, $Num) -ForegroundColor Red
    }
}

function Skip($Name, $Why) {
    Write-Host ("SKIP  {0}{1}" -f ('{0,-14}' -f $Name), $Why) -ForegroundColor Yellow
}

function TailLog($Path, $Lines = 25) {
    if (-not (Test-Path $Path)) { return }
    Write-Host '  ---- 输出末尾 ----' -ForegroundColor DarkGray
    Get-Content $Path -Tail $Lines | ForEach-Object { Write-Host "  $_" -ForegroundColor DarkGray }
}

# 跑一条原生命令，输出落盘（避免控制台被几千行 surefire 刷屏），返回文本
function RunTo($Name, [scriptblock]$Body) {
    $file = Join-Path $LogDir ("{0}.txt" -f $Name)
    $out = & $Body *>&1
    $code = $LASTEXITCODE
    $text = ($out | ForEach-Object { "$_" }) -join "`n"
    $text | Set-Content -Path $file -Encoding utf8
    return @{ Text = ($text -replace "\x1b\[[0-9;]*[A-Za-z]", ''); Exit = $code; File = $file }
}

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

# vite 在 Windows 上常只监听 [::1]，只探 127.0.0.1 会误判"没起"
function Test-Port([int]$Port) {
    if (Test-PortHost '127.0.0.1' $Port) { return $true }
    return (Test-PortHost '::1' $Port)
}

Write-Host "== 门禁 ==  $Root" -ForegroundColor Cyan
if ($E2E) { Write-Host '== 档位 ==  L2（含端到端 + UI）' -ForegroundColor Cyan }
else { Write-Host '== 档位 ==  L1（零端到端）' -ForegroundColor Cyan }

# ---- 轴 1：编译 -----------------------------------------------------------
# 默认只 compile：不写 jar，就不会在服务运行时把 jar 重命名打挂（B10 修的坑）
if ($SkipBuild) {
    Skip '编译' '-SkipBuild'
} else {
    $goal = 'compile'
    $label = '编译(compile)'
    if ($Package) { $goal = 'package'; $label = '编译(package)' }
    $r = RunTo 'compile' { mvn -B -q -DskipTests $goal }
    if ($r.Exit -eq 0) { Axis $label $true 'exit=0' }
    else { Axis $label $false ("exit={0}" -f $r.Exit); TailLog $r.File 30 }
}

# ---- 轴 2：后端全量 -------------------------------------------------------
# Gotenberg 是可选的本机依赖（B85）：没起时 CellOverlayTest / TemplateDetectGeoTest 会 skip，
# 提前说一句，免得看到 skipped 以为是漏测或环境坏了。
try {
    $probe = [System.Net.Sockets.TcpClient]::new()
    $probe.Connect('127.0.0.1', 3000)
    $probe.Close()
} catch {
    Write-Host '· Gotenberg(:3000) 未运行：两条用例将 skip（不计失败），起容器后即真实执行' -ForegroundColor DarkYellow
}
$backendStart = (Get-Date).AddSeconds(-3)
$r = RunTo 'backend' { mvn -B test }
$reportDir = @(Get-ChildItem $Root -Directory -Filter 'oa-*' | ForEach-Object { Join-Path $_.FullName 'target\surefire-reports' } | Where-Object { Test-Path $_ })
$tests = 0
$bad = 0
foreach ($d in $reportDir) {
    # 只数本次跑出来的报告：上一轮遗留的（含被跳过模块的）不计入，避免数字虚高
    foreach ($f in @(Get-ChildItem $d -Filter '*.txt' -File | Where-Object { $_.LastWriteTime -ge $backendStart })) {
        $first = (Get-Content $f.FullName -TotalCount 5) -join ' '
        if ($first -match 'Tests run: (\d+), Failures: (\d+), Errors: (\d+)') {
            $tests += [int]$Matches[1]
            $bad += [int]$Matches[2] + [int]$Matches[3]
        }
    }
}
if ($r.Exit -eq 0 -and $bad -eq 0 -and $tests -gt 0) { Axis '后端全量' $true ('{0} 项 0 失败' -f $tests) }
else { Axis '后端全量' $false ('{0} 项 {1} 失败/错误（exit={2}）' -f $tests, $bad, $r.Exit); TailLog $r.File 30 }

# ---- 轴 3：前端单测 -------------------------------------------------------
$r = RunTo 'frontend' { npm --prefix oa-frontend test }
$feTests = 0
$feFail = 0
if ($r.Text -match 'Tests\s+(?:(\d+)\s+failed[^\n]*?)?(\d+)\s+passed') {
    if ($Matches[1]) { $feFail = [int]$Matches[1] }
    $feTests = [int]$Matches[2]
}
if ($r.Exit -eq 0 -and $feFail -eq 0 -and $feTests -gt 0) { Axis '前端单测' $true ('{0} 项 0 失败' -f $feTests) }
else { Axis '前端单测' $false ('{0} 项 {1} 失败（exit={2}）' -f $feTests, $feFail, $r.Exit); TailLog $r.File 25 }

# ---- 轴 4：静态检查 -------------------------------------------------------
$r = RunTo 'layering' { pwsh -NoProfile -File scripts/check-layering.ps1 }
if ($r.Exit -eq 0) { Axis '静态检查' $true '4 项全通过' }
else { Axis '静态检查' $false ("exit={0}" -f $r.Exit); TailLog $r.File 20 }

# ---- 轴 5/6：端到端 + UI（仅 -E2E）----------------------------------------
if ($E2E) {
    # 端到端要网关（8080）+ 业务（8082）+ ai（8083），UI 脚本要 vite（5173）
    $down = @()
    foreach ($p in @(8080, 8082, 8083, 5173)) {
        if (-not (Test-Port $p)) { $down += $p }
    }
    $servicesUp = ($down.Count -eq 0)
    if (-not $servicesUp) {
        Axis '端到端' $false ('服务未起（端口 {0} 不通，先跑 start-all.ps1）' -f ($down -join '/'))
        Skip 'UI 脚本' ('服务未起（端口 {0} 不通）' -f ($down -join '/'))
    } else {
        # ---- B64/B65：e2e 产物清理（四目录文件 + doc_archive + domain_event + doc_file）----
        # e2e 两个脚本会写 generated/ uploads/ signed/ stamped/ 四个目录，B63 起「生成即归档」：
        # 每跑一次门禁就留下 PDF、doc_archive 行、domain_event 行。跑前记基线，跑完（含失败）在 finally 里只删本次新增。
        # 不碰 seals/ certs/ templates/（素材与模板，删了要重建）。
        $storeRoot = Join-Path $Root 'data\document'
        $e2eDirs = 'generated', 'uploads', 'signed', 'stamped' | ForEach-Object { Join-Path $storeRoot $_ }
        $filesBefore = @{}
        foreach ($d in $e2eDirs) {
            if (Test-Path $d) {
                Get-ChildItem -LiteralPath $d -Recurse -File | ForEach-Object { $filesBefore[$_.FullName] = $true }
            }
        }
        $runStartedAt = (Get-Date).ToString('yyyy-MM-dd HH:mm:ss')
        $archiveBaseline = -1
        $eventBaseline = ''
        $docFileBaseline = -1
        $dbPassword = $env:DB_PASSWORD
        if (-not $dbPassword) { $dbPassword = [Environment]::GetEnvironmentVariable('DB_PASSWORD', 'User') }

        function Invoke-OaSql([string]$Sql) {
            $out = & docker exec -e "MYSQL_PWD=$dbPassword" oa-mysql mysql -uroot -N `
                --default-character-set=utf8mb4 oa_platform -e $Sql 2>&1
            if ($LASTEXITCODE -ne 0) { throw ($out -join ' ') }
            # mysql 的 "World-writable config file ... is ignored" 走 stderr，会和结果行拼进同一段文本；
            # 注意用正则（-like 的 [Warning] 会被当成字符集，滤不掉）
            $text = ($out | ForEach-Object { "$_" }) -join "`n"
            $lines = @($text -split "`r?`n" | ForEach-Object { $_.Trim() } |
                Where-Object { $_ -ne '' -and $_ -notmatch '^mysql: \[' })
            return ($lines -join "`n")
        }

        if ($dbPassword) {
            try {
                $archiveBaseline = [int](Invoke-OaSql 'SELECT COALESCE(MAX(id),0) FROM doc_archive')
                $docFileBaseline = [int](Invoke-OaSql 'SELECT COUNT(*) FROM doc_file')
                $eventBaseline = Invoke-OaSql ("SELECT COALESCE(MAX(created_at),'') FROM domain_event " + "WHERE event_type='document.generated'")
            } catch {
                Write-Host ("  [警告] 读不到 DB 基线（{0}）：本次只清理文件" -f $_.Exception.Message) -ForegroundColor Yellow
                $archiveBaseline = -1
            }
        } else {
            Write-Host '  [警告] 未找到 DB_PASSWORD：本次只清理文件，不动 doc_archive / domain_event 行' -ForegroundColor Yellow
        }

        try {
        # 端到端 = 主链路（17 项）+ 两页骑缝（B15），任一失败该轴 FAIL
        $r1 = RunTo 'e2e' { pwsh -NoProfile -File scripts/e2e-document.ps1 }
        $r2 = RunTo 'e2e-ridge' { pwsh -NoProfile -File scripts/e2e-ridge.ps1 }
        $p1 = $null; $f1 = 0; $p2 = $null; $f2 = 0
        if ($r1.Text -match '结果：(\d+) 通过\s*/\s*(\d+) 失败') { $p1 = [int]$Matches[1]; $f1 = [int]$Matches[2] }
        if ($r2.Text -match '结果：(\d+) 通过\s*/\s*(\d+) 失败') { $p2 = [int]$Matches[1]; $f2 = [int]$Matches[2] }
        if ($null -eq $p1) {
            Axis '端到端' $false ("e2e-document 未能解析结果（exit={0}）" -f $r1.Exit); TailLog $r1.File 25
        } elseif ($null -eq $p2) {
            Axis '端到端' $false ("e2e-ridge 未能解析结果（exit={0}）" -f $r2.Exit); TailLog $r2.File 25
        } else {
            $ok = ($r1.Exit -eq 0 -and $r2.Exit -eq 0 -and $f1 -eq 0 -and $f2 -eq 0 -and ($p1 + $p2) -gt 0)
            Axis '端到端' $ok ('{0}+{1} 项，合计 {2} 通过 / {3} 失败' -f $p1, $p2, ($p1 + $p2), ($f1 + $f2))
            if (-not $ok) { TailLog $r1.File 25; TailLog $r2.File 25 }
        }

        # UI 轴两段：Playwright（印章方案，B14 接管）+ 旧 node 脚本（shortcuts，未迁移）
        # 截图/产物目录由 -OutDir 决定（默认 docs/evidence/_gate），避免每跑一次就制造 B11 的二进制 diff
        $uiFail = 0
        $parts = @()
        $env:PW_OUT_DIR = if ($OutDir) { $OutDir } else { 'docs/evidence/_gate' }

        $r = RunTo 'playwright' { npx --prefix e2e playwright test --reporter=line }
        # 数字优先数 spec 的 [PASS] 行（一个 test 里有 N 条断言，和迁移前的口径一致）；
        # 万一 reporter 不输出 [PASS]，退回数 "N passed"（那是 test 数，不是断言数）
        $pwPass = ([regex]::Matches($r.Text, '\[PASS\]')).Count
        $pwFail = ([regex]::Matches($r.Text, '\[FAIL\]')).Count
        if ($pwPass -eq 0) {
            foreach ($m in [regex]::Matches($r.Text, '(\d+) passed')) { $pwPass += [int]$m.Groups[1].Value }
        }
        if ($pwFail -eq 0) {
            foreach ($m in [regex]::Matches($r.Text, '(\d+) failed')) { $pwFail += [int]$m.Groups[1].Value }
        }
        $uiFail += $pwFail
        $parts += ('pw {0}' -f $pwPass)
        if ($r.Exit -ne 0 -or $pwFail -gt 0 -or $pwPass -eq 0) { TailLog $r.File 25 }

        $r = RunTo 'shortcuts' { node scripts/ui-shortcuts.mjs }
        $scPass = ([regex]::Matches($r.Text, '\[PASS\]')).Count
        $scFail = ([regex]::Matches($r.Text, '\[FAIL\]')).Count
        $uiFail += $scFail
        $parts += ('shortcuts {0}' -f $scPass)
        if ($r.Exit -ne 0 -or $scFail -gt 0) { TailLog $r.File 20 }

        Axis 'UI 脚本' ($uiFail -eq 0 -and $pwPass -gt 0 -and $scPass -gt 0) ($parts -join ' + ')
        } finally {
            # 清理必须走 finally：e2e 红一次也不能把垃圾永久留在四个目录和台账里
            $removedFiles = 0
            $newFiles = @()
            foreach ($d in $e2eDirs) {
                if (-not (Test-Path $d)) { continue }
                Get-ChildItem -LiteralPath $d -Recurse -File | ForEach-Object {
                    if ($filesBefore.ContainsKey($_.FullName)) { return }
                    # 断言：只删 data\document\ 下的文件（防跨目录/误删历史）
                    if (-not $_.FullName.StartsWith($storeRoot + '\', [StringComparison]::OrdinalIgnoreCase)) {
                        Write-Host ("  [警告] 跳过越界路径（不在 data\document 下）：{0}" -f $_.FullName) -ForegroundColor Yellow
                        return
                    }
                    Remove-Item -LiteralPath $_.FullName -Force -ErrorAction SilentlyContinue
                    $newFiles += $_.FullName
                    $removedFiles++
                }
            }
            $filesAfter = 0
            $dirCounts = @()
            foreach ($d in $e2eDirs) {
                $n = if (Test-Path $d) { @(Get-ChildItem -LiteralPath $d -Recurse -File).Count } else { 0 }
                $filesAfter += $n
                $dirCounts += ('{0} {1}' -f (Split-Path $d -Leaf), $n)
            }

            $removedRows = 0
            $removedEvents = 0
            $removedFileRows = 0
            $dbNote = ''
            if ($archiveBaseline -ge 0) {
                try {
                    if ($archiveBaseline -gt 0) {
                        $removedRows = [int](Invoke-OaSql ("DELETE FROM doc_archive WHERE id > {0}; SELECT ROW_COUNT();" -f $archiveBaseline))
                    }
                    # 事件按时间截断（event id 是 UUID，没法按 id 比）；本次新增的一定在开跑之后
                    $removedEvents = [int](Invoke-OaSql ("DELETE FROM domain_event WHERE event_type='document.generated' AND created_at >= '{0}'; SELECT ROW_COUNT();" -f $runStartedAt))
                    # doc_file 行：只删「刚被删掉的那批文件」对应的行（按 file_path 精确匹配，不按时间）
                    if ($newFiles.Count -gt 0) {
                        $paths = @($newFiles | ForEach-Object {
                                $rel = $_.Substring($storeRoot.Length).TrimStart('\', '/') -replace '\\', '/'
                                "'" + ($rel -replace "'", "''") + "'"
                            })
                        $removedFileRows = [int](Invoke-OaSql ("DELETE FROM doc_file WHERE file_path IN (" + ($paths -join ',') + "); SELECT ROW_COUNT();"))
                    }
                } catch {
                    $dbNote = '；DB 清理失败：' + $_.Exception.Message
                }
            } else {
                $dbNote = '；未做 DB 清理'
            }

            $archiveAfter = ''
            if ($archiveBaseline -ge 0 -and -not $dbNote) {
                try { $archiveAfter = '，doc_archive 现有 ' + (Invoke-OaSql 'SELECT COUNT(*) FROM doc_archive') + ' 行' }
                catch { $archiveAfter = '' }
            }
            Write-Host ("  e2e 清理：文件 {0} → {1}（删新增 {2}：{3}）；删 doc_archive {4} 行、domain_event {5} 行、doc_file {6} 行{7}{8}" -f `
                    $filesBefore.Count, $filesAfter, $removedFiles, ($dirCounts -join ' / '), $removedRows, $removedEvents, `
                    $removedFileRows, $archiveAfter, $dbNote) -ForegroundColor DarkGray
            if ($docFileBaseline -ge 0) {
                $docFileAfter = ''
                try { $docFileAfter = Invoke-OaSql 'SELECT COUNT(*) FROM doc_file' } catch { $docFileAfter = '?' }
                Write-Host ("  e2e 清理：doc_file {0} → {1}（净 {2}）" -f $docFileBaseline, $docFileAfter,
                    ([int]$docFileAfter - $docFileBaseline)) -ForegroundColor DarkGray
            }
        }
    }
}

$Total.Stop()
$secs = [math]::Round($Total.Elapsed.TotalSeconds, 1)
$summaryColor = 'Red'
if ($script:Failed -eq 0) { $summaryColor = 'Green' }
Write-Host ''
Write-Host ("gate: 通过 {0}/{1} 轴，用时 {2}s" -f $script:Passed, $script:Axes, $secs) -ForegroundColor $summaryColor
Pop-Location
if ($script:Failed -gt 0) { exit 1 }
exit 0
