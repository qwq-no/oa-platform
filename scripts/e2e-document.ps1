# =============================================================
# 文档模块全链路接口测试（跑在真实服务上，含网关、鉴权、DB、Gotenberg）
#   .\scripts\e2e-document.ps1
#   .\scripts\e2e-document.ps1 -Base http://localhost:8080/api
#
# 覆盖：登录 → 建模板 → 自动识别（含坐标）→ 保存绑定 → 上传单据 →
#       抽取 → 校对 → 生成 docx/pdf → 建印章 → 盖章 → 签名 → 验签
# 退出码 0 = 全过，1 = 有失败
# =============================================================
param(
    [string]$Base = 'http://localhost:8080/api',
    [string]$Username = 'EMP0001',
    [string]$Password = '123456',
    # 默认复用上次创建的模板/单据；-Reset 丢掉状态，下次重新建一套
    [switch]$Reset
)

$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
$Fixtures = Join-Path $Root 'test\fixtures'
$StateFile = Join-Path $Root '.run\e2e-state.json'

$script:Passed = 0
$script:Failed = 0
$script:Failures = @()

if ($Reset -and (Test-Path $StateFile)) {
    Remove-Item $StateFile -Force
    Write-Host '  已清空 E2E 状态：下次会重新创建模板与单据' -ForegroundColor Yellow
}
$State = if (Test-Path $StateFile) {
    Get-Content $StateFile -Raw | ConvertFrom-Json
} else {
    [pscustomobject]@{ templateId = $null; fileId = $null; sealId = $null }
}
# 老状态文件可能缺字段，补齐后再用
foreach ($name in @('templateId', 'fileId', 'sealId')) {
    if (-not ($State.PSObject.Properties.Name -contains $name)) {
        $State | Add-Member -NotePropertyName $name -NotePropertyValue $null
    }
}

function Save-State {
    New-Item -ItemType Directory -Force -Path (Split-Path $StateFile) | Out-Null
    $State | ConvertTo-Json | Set-Content $StateFile -Encoding UTF8
}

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

try {
    # ---------- 0. 登录 ----------
    Section '0. 登录'
    $login = Invoke-RestMethod -Method Post -Uri ($Base + '/auth/login') -ContentType 'application/json' `
        -Body (@{ username = $Username; password = $Password } | ConvertTo-Json) -TimeoutSec 20
    Check '登录成功' ($login.code -eq 1 -and $login.data.accessToken) ($login.msg)
    if (-not $login.data.accessToken) { throw '没有 token，后面都跑不了' }
    $Token = $login.data.accessToken
    Write-Host ("  用户：" + $login.data.user.realName)

    # ---------- 1. 模板：首次创建，之后复用 ----------
    Section '1. 准备模板'
    $templateId = $State.templateId
    if ($templateId) {
        $list = Api 'Get' '/document/templates?docType=CONTRACT' $null $null
        $hit = @($list.data | Where-Object { [long]$_.id -eq [long]$templateId })
        if ($hit.Count -eq 0) {
            Write-Host '  上次的模板已不存在，重新创建'
            $templateId = $null
        }
    }
    if ($templateId) {
        Check '沿用已有测试模板' $true
        Write-Host ("  模板 id=" + $templateId + "（不重复上传）")
    } else {
        $code = 'TPL-E2E'
        $tplResp = Upload '/document/templates' (Join-Path $Fixtures 'sample-template-clean.docx') @{
            code    = $code
            name    = 'E2E 模板'
            docType = 'CONTRACT'
        }
        $templateId = $tplResp.data.id
        Check '首次创建测试模板' ($tplResp.code -eq 1 -and $templateId) ($tplResp.msg)
        if (-not $templateId) { throw '模板没建成' }
        $State.templateId = [long]$templateId
        Save-State
        Write-Host ("  模板 id=" + $templateId + " 占位符=" + (($tplResp.data.fieldMap.PSObject.Properties).Count))
    }

    # ---------- 2. 自动识别 + 坐标 ----------
    Section '2. 自动识别（规则 + 坐标反查）'
    $detect = Api 'Post' ("/document/templates/" + $templateId + '/layout-fields/detect') $null $null
    $anchors = @($detect.data)
    Check '识别出锚点' ($anchors.Count -gt 0) ("数量=" + $anchors.Count)
    $withGeo = @($anchors | Where-Object { $_.xPct -ne $null })
    Check '锚点带纸面坐标' ($withGeo.Count -gt 0) ("带坐标=" + $withGeo.Count + "/" + $anchors.Count)
    Write-Host ("  锚点 " + $anchors.Count + " 个，其中 " + $withGeo.Count + ' 个有坐标')

    # ---------- 3. 保存绑定 ----------
    Section '3. 保存绑定'
    if ($anchors.Count -gt 0) {
        $saved = Api 'Put' ("/document/templates/" + $templateId + '/layout-fields') $anchors $null
        Check '绑定保存成功' ($saved.code -eq 1 -and @($saved.data).Count -gt 0) $saved.msg
    } else {
        Check '绑定保存成功' $false '没有锚点可保存'
    }

    # ---------- 4. 单据：首次上传，之后复用 ----------
    Section '4. 抽取单据'
    $fileId = $State.fileId
    if ($fileId) {
        # 探一下还在不在：预览接口 200 就算在
        try {
            Invoke-WebRequest -UseBasicParsing -Uri ($Base + '/document/files/' + $fileId + '/preview?page=1') `
                -Headers (Auth) -TimeoutSec 30 | Out-Null
        } catch {
            Write-Host '  上次的单据已不存在，重新上传'
            $fileId = $null
        }
    }
    if ($fileId) {
        Check '沿用已有测试单据' $true
        Write-Host ("  单据 id=" + $fileId + "（不重复上传）")
    } else {
        $doc = Upload '/document/files' (Join-Path $Fixtures 'sample-contract.docx') $null
        $fileId = $doc.data.id
        Check '首次上传测试单据' ($doc.code -eq 1 -and $fileId) $doc.msg
        $State.fileId = [long]$fileId
        Save-State
    }

    $extract = Api 'Post' ("/document/extract?fileId=" + $fileId + '&templateId=' + $templateId) $null $null
    $task = $extract.data
    Check '抽取任务成功' ($extract.code -eq 1 -and $task.taskId) $extract.msg
    $items = @($task.items)
    $unrecognized = @($task.unrecognized)
    Check '抽到字段' ($items.Count -gt 0) ("字段=" + $items.Count)
    Write-Host ("  任务 " + $task.taskId + "：字段 " + $items.Count + "，未识别 " + $unrecognized.Count)

    # ---------- 5. 校对 ----------
    Section '5. 校对一个字段'
    if ($items.Count -gt 0) {
        $firstKey = $items[0].fieldKey
        $fixed = Api 'Put' ("/document/extract/" + $task.taskId + '/items') @{ fieldKey = $firstKey; quote = 'E2E-校对值' } $null
        $back = @($fixed.data.items | Where-Object { $_.fieldKey -eq $firstKey })
        Check ('校对字段 ' + $firstKey) ($back.Count -eq 1 -and $back[0].quote -eq 'E2E-校对值') ('实际=' + $back[0].quote)
    } else {
        Check '校对字段' $false '没有字段'
    }

    # ---------- 6. 生成 ----------
    Section '6. 生成文件'
    $docx = Api 'Post' ("/document/layout/render?taskId=" + $task.taskId + '&format=docx') $null $null
    Check '生成 docx' ($docx.code -eq 1 -and $docx.data.sizeBytes -gt 0) $docx.msg
    Write-Host ("  docx " + $docx.data.fileName + ' ' + $docx.data.sizeBytes + ' 字节')

    $pdf = Api 'Post' ("/document/layout/render?taskId=" + $task.taskId + '&format=pdf') $null $null
    Check '生成 pdf' ($pdf.code -eq 1 -and $pdf.data.sizeBytes -gt 0) $pdf.msg
    $pdfId = $pdf.data.id
    Write-Host ("  pdf " + $pdf.data.fileName + ' ' + $pdf.data.sizeBytes + ' 字节')

    # ---------- 7. 印章：首次创建，之后复用 ----------
    Section '7. 建印章并盖章'
    $sealId = $State.sealId
    if ($sealId) {
        $seals = Api 'Get' '/document/seals' $null $null
        if (@($seals.data | Where-Object { [long]$_.id -eq [long]$sealId }).Count -eq 0) {
            $sealId = $null
        }
    }
    if ($sealId) {
        Check '沿用已有测试印章' $true
        Write-Host ("  印章 id=" + $sealId + "（不重复上传）")
    } else {
        # 印章名唯一后，"库里已有同名但 state 丢了"不能再建一张：改为按名字复用
        $sealName = 'E2E 印章'
        $seal = Upload '/document/seals' (Join-Path $Fixtures 'seal.png') @{ name = $sealName }
        $sealId = $seal.data.id
        if ($seal.code -eq 1 -and $sealId) {
            Check '首次创建测试印章' $true
        } elseif ($seal.msg -like '*名称已存在*') {
            $seals = Api 'Get' '/document/seals' $null $null
            $hit = @($seals.data | Where-Object { $_.name -eq $sealName })
            if ($hit.Count -gt 0) { $sealId = $hit[0].id }
            Check '复用库中同名测试印章' ($hit.Count -gt 0 -and $sealId) ('msg=' + $seal.msg + ' id=' + $sealId)
            Write-Host ("  印章已存在，复用 id=" + $sealId)
        } else {
            Check '首次创建测试印章' $false $seal.msg
        }
        $State.sealId = [long]$sealId
        Save-State
    }

    $stamp = Api 'Post' ("/document/stamp?fileId=" + $pdfId + '&sealId=' + $sealId +
        '&page=1&xPct=45&yPct=62&diameterPct=14') $null $null
    $stampedId = $stamp.data.file.id
    Check '盖章成功' ($stamp.code -eq 1 -and $stampedId) $stamp.msg
    if ($stamp.data.applyBizNo) { Write-Host ("  用印单号 " + $stamp.data.applyBizNo) }

    # ---------- 8. 签名 + 验签 ----------
    Section '8. 签名与验签'
    $sign = Api 'Post' ("/document/sign?fileId=" + $stampedId + '&reason=E2E 自动测试') $null $null
    $signedId = $sign.data.signedId
    Check '签名成功' ($sign.code -eq 1 -and $signedId) $sign.msg
    Check '签名者是姓名而非账号' ($sign.data.signer -and $sign.data.signer -notmatch '^u\d+$') ('signer=' + $sign.data.signer)
    Write-Host ("  签名者 " + $sign.data.signer + ' ' + $sign.data.signedAt)

    $verify = Api 'Get' ("/document/verify/" + $signedId) $null $null
    Check '验签通过' ($verify.code -eq 1 -and $verify.data.valid -eq $true) ('valid=' + $verify.data.valid)
    Check '证书里也是姓名' ($verify.data.signer -and $verify.data.signer -notmatch '^u\d+$') ('signer=' + $verify.data.signer)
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
