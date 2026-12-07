# =============================================================
# 一键启动 oa-platform：基础设施 + 4 个后端服务 + 前端
#   .\scripts\start-all.ps1              先打包再启动
#   .\scripts\start-all.ps1 -SkipBuild   跳过打包直接启动
#   .\scripts\start-all.ps1 -Stop        全部停掉
# =============================================================
param(
    [switch]$SkipBuild,
    [switch]$Stop
)

$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
$RunDir = Join-Path $Root '.run'
$LogDir = Join-Path $Root 'logs'
New-Item -ItemType Directory -Force -Path $RunDir, $LogDir | Out-Null

$Services = @(
    @{ Name = 'system';   Module = 'oa-system-service';   Port = 8081 },
    @{ Name = 'business'; Module = 'oa-business-service'; Port = 8082 },
    @{ Name = 'ai';       Module = 'oa-ai-service';       Port = 8083 },
    @{ Name = 'gateway';  Module = 'oa-gateway';          Port = 8080 }
)

function Test-Port([int]$Port) {
    # 真实握手：Get-NetTCPConnection 在受限环境对已监听端口返回 0 行，会误判"没起"。
    # localhost 依次覆盖 IPv4 / IPv6（vite 只监听 [::1]），再兜底显式 127.0.0.1。
    foreach ($hostName in @('localhost', '127.0.0.1', '::1')) {
        $client = New-Object Net.Sockets.TcpClient
        try {
            if ($client.ConnectAsync($hostName, $Port).Wait(500) -and $client.Connected) {
                return $true
            }
        } catch {
            # 这个地址族不通就换下一个
        } finally {
            $client.Close()
        }
    }
    return $false
}

function Wait-Port([int]$Port, [string]$Name, [int]$TimeoutSeconds = 120) {
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        if (Test-Port $Port) { return $true }
        Start-Sleep -Milliseconds 800
    }
    Write-Host "  [!] $Name 在 $TimeoutSeconds 秒内没起来，看 logs\$Name.log" -ForegroundColor Yellow
    return $false
}

function Stop-All {
    foreach ($svc in $Services) {
        $pidFile = Join-Path $RunDir "$($svc.Name).pid"
        if (Test-Path $pidFile) {
            $procId = Get-Content $pidFile
            try {
                Stop-Process -Id $procId -Force -ErrorAction Stop
                Write-Host "  已停止 $($svc.Name) (PID $procId)"
            } catch {
                Write-Host "  $($svc.Name) 已不在运行"
            }
            Remove-Item $pidFile -Force -ErrorAction SilentlyContinue
        }
    }
    $uiPidFile = Join-Path $RunDir 'frontend.pid'
    if (Test-Path $uiPidFile) {
        $procId = Get-Content $uiPidFile
        try {
            Stop-Process -Id $procId -Force -ErrorAction Stop
            Write-Host "  已停止 frontend (PID $procId)"
        } catch { }
        Remove-Item $uiPidFile -Force -ErrorAction SilentlyContinue
    }
    Write-Host ''
    Write-Host '后端与前端已停止；容器仍在运行（需要清理请执行 docker compose down）' -ForegroundColor Cyan
}

if ($Stop) {
    Stop-All
    exit 0
}

# 用户级环境变量里的 Key 在当前进程环境里可能不存在（只有新开的终端才有）。
# 显式读一次注入本进程，子进程（ai-service）才能继承；缺了只提示，不阻塞启动。
if (-not $env:DEEPSEEK_API_KEY) {
    $userKey = [Environment]::GetEnvironmentVariable('DEEPSEEK_API_KEY', 'User')
    if ($userKey) {
        $env:DEEPSEEK_API_KEY = $userKey
        Write-Host '  已从用户环境变量读取 DEEPSEEK_API_KEY（不回显内容）' -ForegroundColor DarkGray
    } else {
        Write-Host '  未发现 DEEPSEEK_API_KEY：AI 建议键会降级为空建议，启动继续' -ForegroundColor Yellow
    }
} else {
    Write-Host '  DEEPSEEK_API_KEY 已在当前进程环境中' -ForegroundColor DarkGray
}

# 数据库口令（B29 / D-17：仓库里不写真实口令，只认环境变量）。
# 与 Key 不同，这个缺了服务直接连不上库，所以必须报错退出，不能降级。
if (-not $env:DB_PASSWORD) {
    $userDbPassword = [Environment]::GetEnvironmentVariable('DB_PASSWORD', 'User')
    if ($userDbPassword) {
        $env:DB_PASSWORD = $userDbPassword
        Write-Host '  已从用户环境变量读取 DB_PASSWORD（不回显内容）' -ForegroundColor DarkGray
    } else {
        Write-Host '  [失败] 未发现 DB_PASSWORD：数据库连不上，启动终止。' -ForegroundColor Red
        Write-Host '         请在用户级环境变量里设置：setx DB_PASSWORD <口令>（新终端生效）' -ForegroundColor Yellow
        Write-Host '         或临时用：$env:DB_PASSWORD = "<口令>" 后再跑本脚本' -ForegroundColor Yellow
        exit 1
    }
} else {
    Write-Host '  DB_PASSWORD 已在当前进程环境中' -ForegroundColor DarkGray
}

Write-Host '=== 1/5 基础设施 ===' -ForegroundColor Cyan
Push-Location $Root
try {
    docker compose up -d mysql redis nacos gotenberg | Out-Host
    Write-Host '  等待 MySQL 健康...'
    $deadline = (Get-Date).AddSeconds(120)
    while ((Get-Date) -lt $deadline) {
        $state = (docker inspect --format '{{.State.Health.Status}}' oa-mysql 2>$null)
        if ($state -eq 'healthy') { break }
        Start-Sleep -Seconds 2
    }
    Write-Host "  MySQL: $state"
    Write-Host '  等待 Gotenberg 健康...'
    $ok = $false
    for ($i = 0; $i -lt 30; $i++) {
        try {
            $resp = Invoke-WebRequest -UseBasicParsing http://localhost:3000/health -TimeoutSec 3
            if ($resp.StatusCode -eq 200) { $ok = $true; break }
        } catch { }
        Start-Sleep -Seconds 1
    }
    Write-Host ("  Gotenberg: " + $(if ($ok) { 'ok' } else { '未就绪（转 PDF 会失败）' }))

    if (-not $SkipBuild) {
        Write-Host '=== 2/5 打包后端 ===' -ForegroundColor Cyan
        & mvn -B -q -DskipTests package -pl oa-system-service,oa-business-service,oa-ai-service,oa-gateway -am
        if ($LASTEXITCODE -ne 0) { throw '打包失败' }
    } else {
        Write-Host '=== 2/5 打包（已跳过） ===' -ForegroundColor Cyan
    }

    Write-Host '=== 3/5 启动后端 ===' -ForegroundColor Cyan
    foreach ($svc in $Services) {
        if (Test-Port $svc.Port) {
            Write-Host "  $($svc.Name) 已在 $($svc.Port) 运行，跳过"
            continue
        }
        $jar = Get-ChildItem (Join-Path $Root "$($svc.Module)\target") -Filter "$($svc.Module)-*.jar" |
            Where-Object { $_.Name -notlike '*.original' } | Select-Object -First 1
        if (-not $jar) { throw "找不到 $($svc.Module) 的 jar，先打包" }
        $proc = Start-Process -FilePath 'java' -ArgumentList @('-jar', $jar.FullName) `
            -WorkingDirectory $Root -RedirectStandardOutput (Join-Path $LogDir "$($svc.Name).out.log") `
            -RedirectStandardError (Join-Path $LogDir "$($svc.Name).err.log") -PassThru -WindowStyle Hidden
        $proc.Id | Set-Content (Join-Path $RunDir "$($svc.Name).pid")
        Write-Host "  $($svc.Name) 启动中 (PID $($proc.Id)) -> 端口 $($svc.Port)"
        if (-not (Wait-Port $svc.Port $svc.Name)) { throw "$($svc.Name) 启动失败" }
    }

    Write-Host '=== 4/5 启动前端 ===' -ForegroundColor Cyan
    if (Test-Port 5173) {
        Write-Host '  前端已在 5173 运行，跳过'
    } else {
        $ui = Start-Process -FilePath 'npm.cmd' -ArgumentList @('run', 'dev') `
            -WorkingDirectory (Join-Path $Root 'oa-frontend') `
            -RedirectStandardOutput (Join-Path $LogDir 'frontend.out.log') `
            -RedirectStandardError (Join-Path $LogDir 'frontend.err.log') -PassThru -WindowStyle Hidden
        $ui.Id | Set-Content (Join-Path $RunDir 'frontend.pid')
        if (-not (Wait-Port 5173 'frontend' 90)) { throw '前端启动失败' }
    }

    Write-Host '=== 5/5 就绪 ===' -ForegroundColor Green
    Write-Host ''
    Write-Host '  前端      http://localhost:5173'
    Write-Host '  网关      http://localhost:8080'
    Write-Host '  账号      EMP0001 / 123456'
    Write-Host ''
    Write-Host '  停止：.\scripts\start-all.ps1 -Stop'
    Write-Host '  全量接口测试：.\scripts\e2e-document.ps1'
} finally {
    Pop-Location
}
