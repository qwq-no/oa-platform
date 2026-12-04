# =============================================================
# 两页骑缝端到端（真实服务：网关 + 鉴权 + Gotenberg + PDFBox）
#   .\scripts\e2e-ridge.ps1
#   .\scripts\e2e-ridge.ps1 -Base http://localhost:8080/api
#
# 覆盖：登录 → 幂等取模板（TPL-RIDGE-E2E，2 页）→ 页数断言 → 上传两页单据 →
#       抽取 → 渲染 pdf（2 页）→ 保存「普通章 + LEFT 骑缝」方案 →
#       按方案盖章（体积变大）→ 取第 1/2 页预览 PNG
# 退出码 0 = 全过，1 = 有失败
# =============================================================
param(
    [string]$Base = 'http://localhost:8080/api',
    [string]$Username = 'EMP0001',
    [string]$Password = '123456'
)

$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
$Fixtures = Join-Path $Root 'test\fixtures'
$Sample = Join-Path $Fixtures 'multipage-sample.docx'
$Evidence = Join-Path $Root 'docs\evidence\B15'

$script:Passed = 0
$script:Failed = 0
$script:Failures = @()

function Check([string]$Name, [bool]$Ok, [string]$Detail = '') {
    if ($Ok) {
        $script:Passed++
        Write-Host ("  [PASS] " + $Name) -ForegroundColor Green
    } else {
        $script:Failed++
        $script:Failures += $Name
        Write-Host ("  [FAIL] " + $Name + "  " + $Detail) -ForegroundColor Red
    }
}

function Section([string]$Title) {
    Write-Host ''
    Write-Host ("=== " + $Title + " ===") -ForegroundColor Cyan
}

$Token = $null
function Auth {
    return @{ Authorization = "Bearer $Token" }
}

function Api([string]$Method, [string]$Path, $Body, [hashtable]$Extra) {
    $uri = $Base + $Path
    $params = @{
        Method      = $Method
        Uri         = $uri
        Headers     = (Auth)
        TimeoutSec  = 120
        ErrorAction = 'Stop'
    }
    if ($Body -ne $null) {
        $params.ContentType = 'application/json'
        $params.Body = ($Body | ConvertTo-Json -Depth 8 -Compress)
    }
    if ($Extra) {
        foreach ($k in $Extra.Keys) { $params[$k] = $Extra[$k] }
    }
    try {
        return Invoke-RestMethod @params
    } catch {
        $detail = ''
        if ($_.ErrorDetails -and $_.ErrorDetails.Message) { $detail = $_.ErrorDetails.Message }
        throw ("$Method $Path 失败: " + $_.Exception.Message + ' ' + $detail)
    }
}

function Upload([string]$Path, [string]$File, [hashtable]$Form) {
    # 注意：PowerShell 变量名不区分大小写，这里不能叫 $form（会和外参 $Form 冲突）
    $parts = @{ file = (Get-Item $File) }
    if ($Form) { foreach ($k in $Form.Keys) { $parts[$k] = $Form[$k] } }
    try {
        return Invoke-RestMethod -Method Post -Uri ($Base + $Path) -Headers (Auth) -Form $parts -TimeoutSec 120
    } catch {
        $detail = ''
        if ($_.ErrorDetails -and $_.ErrorDetails.Message) { $detail = $_.ErrorDetails.Message }
        throw ("上传 $Path 失败: " + $_.Exception.Message + ' ' + $detail)
    }
}

# PNG 的宽高在 IHDR：偏移 16 = 宽，20 = 高（大端 4 字节）
# 注意 [byte] 上的 -shl 会把结果截回 byte，必须先转 [int]
function Png-Size([string]$Path) {
    $b = [IO.File]::ReadAllBytes($Path)
    $w = ([int]$b[16] -shl 24) -bor ([int]$b[17] -shl 16) -bor ([int]$b[18] -shl 8) -bor [int]$b[19]
    $h = ([int]$b[20] -shl 24) -bor ([int]$b[21] -shl 16) -bor ([int]$b[22] -shl 8) -bor [int]$b[23]
    return @{ Width = $w; Height = $h }
}

try {
    if (-not (Test-Path $Sample)) { throw ('样本不存在: ' + $Sample) }
    if (-not (Test-Path $Evidence)) { New-Item -ItemType Directory -Force -Path $Evidence | Out-Null }

    # ---------- 0. 登录 ----------
    Section '0. 登录'
    $login = Invoke-RestMethod -Method Post -Uri ($Base + '/auth/login') -ContentType 'application/json' `
        -Body (@{ username = $Username; password = $Password } | ConvertTo-Json) -TimeoutSec 20
    Check '登录成功' ($login.code -eq 1 -and $login.data.accessToken) ($login.msg)
    if (-not $login.data.accessToken) { throw '没有 token，后面都跑不了' }
    $Token = $login.data.accessToken

    # ---------- 1. 模板：按固定 code 查，存在即复用（模板没有删除接口） ----------
    Section '1. 两页模板（幂等）'
    $code = 'TPL-RIDGE-E2E'
    $tplName = '骑缝 E2E 模板'
    $templateId = $null
    $docxFileId = $null
    $list = Api 'Get' '/document/templates' $null $null
    $hit = @($list.data | Where-Object { $_.code -eq $code })
    if ($hit.Count -gt 0) {
        $templateId = $hit[0].id
        $docxFileId = $hit[0].docxFileId
        Check ('复用已有模板 ' + $code) ($templateId -and $docxFileId) ('id=' + $templateId)
        Write-Host ("  模板 id=" + $templateId + " 底稿 id=" + $docxFileId + '（不重复上传）')
    } else {
        $tplResp = Upload '/document/templates' $Sample @{
            code    = $code
            name    = $tplName
            docType = 'CONTRACT'
        }
        $templateId = $tplResp.data.id
        Check ('首次创建模板 ' + $code) ($tplResp.code -eq 1 -and $templateId) $tplResp.msg
        if (-not $templateId) { throw '模板没建成' }
        # 底稿文件 id 从列表回查：create 的响应里没有 docxFileId
        $list = Api 'Get' '/document/templates' $null $null
        $hit = @($list.data | Where-Object { [long]$_.id -eq [long]$templateId })
        $docxFileId = $hit[0].docxFileId
        Write-Host ("  模板 id=" + $templateId + " 底稿 id=" + $docxFileId)
    }
    if (-not $docxFileId) { throw '模板没有底稿文件 id' }

    # ---------- 2. 模板页数必须是 2 ----------
    Section '2. 底稿页数'
    $pc = Api 'Get' ('/document/files/' + $docxFileId + '/page-count') $null $null
    $pcRaw = ($pc | ConvertTo-Json -Compress -Depth 4)
    Check '底稿 page-count=2' ($pc.code -eq 1 -and [int]$pc.data -eq 2) ('原文=' + $pcRaw)
    Write-Host ("  page-count=" + $pc.data)

    # ---------- 3. 两页单据：上传 + 抽取 ----------
    Section '3. 两页单据与抽取'
    $doc = Upload '/document/files' $Sample $null
    $fileId = $doc.data.id
    Check '上传两页单据' ($doc.code -eq 1 -and $fileId) $doc.msg
    Write-Host ("  单据 id=" + $fileId)

    $extract = Api 'Post' ('/document/extract?fileId=' + $fileId + '&templateId=' + $templateId) $null $null
    $task = $extract.data
    Check '抽取任务成功' ($extract.code -eq 1 -and $task.taskId) $extract.msg
    Write-Host ("  任务 " + $task.taskId + '：字段 ' + @($task.items).Count)

    # ---------- 4. 渲染 pdf（2 页） ----------
    Section '4. 渲染 pdf'
    # 用 poi-tl 渲染（/document/render）：两页样本没有占位符也没有坐标框，
    # /document/layout/render 会以「模板还没有字段绑定」拒绝；这条链只需要一份 2 页 PDF。
    $pdf = Api 'Post' ('/document/render?taskId=' + $task.taskId + '&format=pdf') $null $null
    $pdfId = $pdf.data.id
    $pdfBytes = [long]$pdf.data.sizeBytes
    Check '生成 pdf' ($pdf.code -eq 1 -and $pdfId -and $pdfBytes -gt 0) $pdf.msg
    $pdfPc = Api 'Get' ('/document/files/' + $pdfId + '/page-count') $null $null
    Check '生成的 pdf 是 2 页' ($pdfPc.code -eq 1 -and [int]$pdfPc.data -eq 2) ('原始=' + $pdfPc.data)
    Write-Host ("  pdf id=" + $pdfId + " 页面=" + $pdfPc.data + " 体积=" + $pdfBytes)

    # ---------- 5. 印章：按名字复用（印章名全局唯一） ----------
    Section '5. 印章'
    $sealName = 'E2E 印章'
    $seals = Api 'Get' '/document/seals' $null $null
    $sealHit = @($seals.data | Where-Object { $_.name -eq $sealName })
    if ($sealHit.Count -gt 0) {
        $sealId = $sealHit[0].id
        Check ('复用印章 ' + $sealName) ($sealId -ne $null) ('id=' + $sealId)
    } else {
        $seal = Upload '/document/seals' (Join-Path $Fixtures 'seal.png') @{ name = $sealName }
        $sealId = $seal.data.id
        Check ('创建印章 ' + $sealName) ($seal.code -eq 1 -and $sealId) $seal.msg
    }
    if (-not $sealId) { throw '没有可用印章' }

    # ---------- 6. 印章方案：普通章 page1 + LEFT 骑缝 page2 ----------
    Section '6. 印章方案（普通章 + LEFT 骑缝）'
    $schemeName = '骑缝 E2E 方案'
    $schemeId = $null
    $schemes = Api 'Get' ('/document/seal-schemes?templateId=' + $templateId) $null $null
    $schemeHit = @($schemes.data | Where-Object { $_.name -eq $schemeName })
    if ($schemeHit.Count -gt 0) {
        # 传 id = 整方案覆盖，重复跑不会堆出 N 套方案
        $schemeId = $schemeHit[0].id
        Write-Host ("  发现同名方案 id=" + $schemeId + '，覆盖保存')
    }
    $body = @{
        templateId = [long]$templateId
        name       = $schemeName
        items      = @(
            @{ sealId = [long]$sealId; page = 1; xPct = 70; yPct = 80; diameterMm = 42; opacity = 1; ridgeSide = 'NONE' },
            @{ sealId = [long]$sealId; page = 2; xPct = 0; yPct = 50; diameterMm = 42; opacity = 1; ridgeSide = 'LEFT' }
        )
    }
    if ($schemeId) { $body.id = [long]$schemeId }
    $saved = Api 'Post' '/document/seal-schemes' $body $null
    $schemeId = $saved.data.id
    Check '保存印章方案' ($saved.code -eq 1 -and $schemeId) $saved.msg
    if (-not $schemeId) { throw '方案没保存成功' }
    $items = @($saved.data.items)
    $normal = @($items | Where-Object { [int]$_.page -eq 1 })
    $left = @($items | Where-Object { [int]$_.page -eq 2 })
    $normalSides = (@($normal | ForEach-Object { $_.ridgeSide }) -join ',')
    $leftSides = (@($left | ForEach-Object { $_.ridgeSide }) -join ',')
    Check '普通章 ridgeSide=NONE' ($normal.Count -eq 1 -and $normal[0].ridgeSide -eq 'NONE') ('实际=' + $normalSides)
    Check '骑缝章 ridgeSide=LEFT' ($left.Count -eq 1 -and $left[0].ridgeSide -eq 'LEFT') ('实际=' + $leftSides)
    Write-Host ("  方案 id=" + $schemeId + " items[1].ridgeSide=" + $items[1].ridgeSide)

    # ---------- 7. 按方案盖章 ----------
    Section '7. 盖骑缝章'
    $stamp = Api 'Post' ('/document/stamp-scheme?fileId=' + $pdfId + '&schemeId=' + $schemeId) $null $null
    $stampedId = $stamp.data.id
    $stampedBytes = [long]$stamp.data.sizeBytes
    Check '盖章成功' ($stamp.code -eq 1 -and $stampedId) $stamp.msg
    Check '盖章后体积变大' ($stampedBytes -gt $pdfBytes) ("{0} → {1}" -f $pdfBytes, $stampedBytes)
    $stampedPc = Api 'Get' ('/document/files/' + $stampedId + '/page-count') $null $null
    Check '盖章后仍是 2 页' ($stampedPc.code -eq 1 -and [int]$stampedPc.data -eq 2) ('原始=' + $stampedPc.data)
    Write-Host ("  盖章后 id=" + $stampedId + " 体积=" + $stampedBytes + " 页面=" + $stampedPc.data)

    # ---------- 8. 两页预览（人眼核对两半章） ----------
    Section '8. 预览两页'
    $p1 = Join-Path $Evidence 'ridge-page1.png'
    $p2 = Join-Path $Evidence 'ridge-page2.png'
    Invoke-WebRequest -UseBasicParsing -Uri ($Base + '/document/files/' + $stampedId + '/preview?page=1') `
        -Headers (Auth) -OutFile $p1 -TimeoutSec 60
    Invoke-WebRequest -UseBasicParsing -Uri ($Base + '/document/files/' + $stampedId + '/preview?page=2') `
        -Headers (Auth) -OutFile $p2 -TimeoutSec 60
    $s1 = Png-Size $p1
    $s2 = Png-Size $p2
    Check '第 1 页预览 PNG' ((Test-Path $p1) -and (Get-Item $p1).Length -gt 0 -and $s1.Width -gt 0) $p1
    Check '第 2 页预览 PNG' ((Test-Path $p2) -and (Get-Item $p2).Length -gt 0 -and $s2.Width -gt 0) $p2
    Check '两页预览同宽同高' ($s1.Width -eq $s2.Width -and $s1.Height -eq $s2.Height) `
        ("{0}x{1} vs {2}x{3}" -f $s1.Width, $s1.Height, $s2.Width, $s2.Height)
    Write-Host ("  第 1 页 " + $p1 + ' ' + $s1.Width + 'x' + $s1.Height)
    Write-Host ("  第 2 页 " + $p2 + ' ' + $s2.Width + 'x' + $s2.Height)
}
catch {
    $script:Failed++
    $script:Failures += ('异常中断: ' + $_.Exception.Message)
    Write-Host ''
    Write-Host ('!! ' + $_.Exception.Message) -ForegroundColor Red
}
finally {
    Write-Host ''
    Write-Host ('==== 结果：' + $script:Passed + ' 通过 / ' + $script:Failed + ' 失败 ====') `
        -ForegroundColor $(if ($script:Failed -eq 0) { 'Green' } else { 'Red' })
    if ($script:Failed -gt 0) {
        $script:Failures | ForEach-Object { Write-Host ('  - ' + $_) -ForegroundColor Red }
    }
}

if ($script:Failed -gt 0) { exit 1 } else { exit 0 }
