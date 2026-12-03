# =============================================================
# 分层 / 仓库卫生静态检查（不编译、不连服务，秒级）
#   pwsh scripts/check-layering.ps1
#
# 四项规则：
#   1 反向依赖   oa-ai-service/src 不得出现 com.example.oa.business
#   2 分层越界   *Controller.java 不得 import ...mapper.（白名单 3 个，只锁增量）
#   3 证据入库   git ls-files docs/evidence 里不得有 .log（.gitignore 会吞掉）
#   4 冲突标记   src/**/*.java 里不得有 <<<<<<< 或 >>>>>>>
#
# 退出码 0 = 全绿，1 = 有违规（逐条打印 文件:行）
# =============================================================
$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
Push-Location $Root

$script:Violations = 0

function Report($Rule, $Where, $Detail) {
    $script:Violations++
    Write-Host ("  FAIL  [$Rule] $Where  $Detail") -ForegroundColor Red
}

function Ok($Rule, $Detail) {
    Write-Host ("  OK    [$Rule] $Detail") -ForegroundColor Green
}

function Rel($Path) {
    $p = $Path.Replace($Root, '')
    $p = $p.TrimStart('\', '/')
    return $p.Replace('\', '/')
}

function JavaFiles($Dir) {
    if (-not (Test-Path $Dir)) { return @() }
    return @(Get-ChildItem $Dir -Recurse -Filter *.java -File -ErrorAction SilentlyContinue)
}

$modules = @(Get-ChildItem $Root -Directory -Filter 'oa-*' -ErrorAction SilentlyContinue)

# ---- 规则 1：ai 不得反向依赖 business -------------------------------
$aiFiles = JavaFiles (Join-Path $Root 'oa-ai-service\src')
if ($aiFiles.Count -eq 0) {
    Ok '1 反向依赖' 'oa-ai-service/src 下没有 java 文件'
} else {
    $hits = @($aiFiles | Select-String -Pattern 'com\.example\.oa\.business' -ErrorAction SilentlyContinue)
    if ($hits.Count -eq 0) {
        Ok '1 反向依赖' "扫 $($aiFiles.Count) 个文件，0 处 com.example.oa.business"
    } else {
        foreach ($h in $hits) { Report '1 反向依赖' ("{0}:{1}" -f (Rel $h.Path), $h.LineNumber) $h.Line.Trim() }
    }
}

# ---- 规则 2：Controller 直连 mapper（白名单）------------------------
# 白名单 = 本批之前就存在的债，只锁"不许新增"，不要求本批重构。
# 前 2 个是任务书列出的；ProfileController 是 B08 扫全模块时新发现的同类存量
# （oa-system-service，import EmployeeMapper/UserMapper），一并锁住，另开批次再收编。
$Whitelist = @('DocFieldDictController', 'DocumentSealController', 'ProfileController')
$controllers = @()
foreach ($m in $modules) { $controllers += @(Get-ChildItem (Join-Path $m.FullName 'src') -Recurse -Filter *Controller.java -File -ErrorAction SilentlyContinue) }
$bad = @()
foreach ($c in $controllers) {
    $cls = [IO.Path]::GetFileNameWithoutExtension($c.Name)
    if ($Whitelist -contains $cls) { continue }
    $hits = @(Select-String -Path $c.FullName -Pattern 'import\s+[A-Za-z0-9_.]*\.mapper\.' -ErrorAction SilentlyContinue)
    foreach ($h in $hits) { $bad += , @{ Where = ("{0}:{1}" -f (Rel $h.Path), $h.LineNumber); Line = $h.Line.Trim(); Class = $cls } }
}
if ($bad.Count -eq 0) {
    Ok '2 分层越界' "扫 $($controllers.Count) 个 Controller，新增 0 处直连 mapper（白名单 $($Whitelist -join '/')）"
} else {
    foreach ($b in $bad) { Report '2 分层越界' $b.Where ("$($b.Class) 直连 mapper，未在白名单：" + $b.Line) }
}

# ---- 规则 3：evidence 里不许有 .log ---------------------------------
try {
    $evidence = @(& git ls-files docs/evidence 2>$null)
    $logs = @($evidence | Where-Object { $_ -match '\.log$' })
    if ($logs.Count -eq 0) {
        Ok '3 证据入库' "git ls-files docs/evidence 共 $($evidence.Count) 个文件，0 个 .log"
    } else {
        foreach ($l in $logs) { Report '3 证据入库' $l '文件名以 .log 结尾，会被 .gitignore 吞掉（改成 .txt）' }
    }
} catch {
    Report '3 证据入库' 'docs/evidence' 'git ls-files 执行失败，无法确认'
}

# ---- 规则 4：冲突标记 -------------------------------------------------
$srcFiles = @()
foreach ($m in $modules) { $srcFiles += JavaFiles (Join-Path $m.FullName 'src') }
$conflicts = @()
foreach ($f in $srcFiles) {
    $hits = @(Select-String -Path $f.FullName -Pattern '^(<{7}|>{7})' -ErrorAction SilentlyContinue)
    foreach ($h in $hits) { $conflicts += , @{ Where = ("{0}:{1}" -f (Rel $h.Path), $h.LineNumber); Line = $h.Line.Trim() } }
}
if ($conflicts.Count -eq 0) {
    Ok '4 冲突标记' "扫 $($srcFiles.Count) 个 java 源文件，0 处冲突标记"
} else {
    foreach ($c in $conflicts) { Report '4 冲突标记' $c.Where $c.Line }
}

Pop-Location

if ($script:Violations -eq 0) {
    Write-Host 'check-layering: 4 项检查全部通过' -ForegroundColor Green
    exit 0
}
Write-Host ("check-layering: {0} 处违规" -f $script:Violations) -ForegroundColor Red
exit 1
