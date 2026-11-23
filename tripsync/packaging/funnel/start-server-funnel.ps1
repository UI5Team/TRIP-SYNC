# 서버 PC 에서: TripSync 서버를 켜고 Tailscale Funnel 로 인터넷에 연다.
# 그러면 앱은 어디서든(해외 포함) '이 PC 이름.xxxx.ts.net : 443' 으로 접속한다. 앱 쪽에는 설치할 것이 없다.
#
#   준비: https://tailscale.com/download 에서 Tailscale 설치 → Google · GitHub 계정으로 로그인
#   실행 (tripsync 폴더에서, PowerShell):
#     powershell -ExecutionPolicy Bypass -File packaging\funnel\start-server-funnel.ps1
#   끄기: 서버 창을 닫고, tailscale funnel reset
#
# Funnel 은 암호화된 연결을 풀지 않고 그대로 이 PC 의 서버로 넘겨 주므로, 서버의 TLS 와 앱의 인증서 확인이
# 그대로 동작한다. 이 PC 가 켜져 있고 서버 창이 열려 있는 동안만 접속된다.
param([int]$Port = 7070)
$ErrorActionPreference = 'Stop'

$tripsync = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$jar = Join-Path $tripsync 'packaging\dist\tripsync-server.jar'

# 1) Tailscale
$ts = (Get-Command tailscale -ErrorAction SilentlyContinue).Source
if (-not $ts) { $ts = Join-Path $env:ProgramFiles 'Tailscale\tailscale.exe' }
if (-not (Test-Path $ts)) {
    throw "Tailscale 이 설치되어 있지 않습니다. https://tailscale.com/download 에서 설치하고 로그인한 뒤 다시 실행해 주세요."
}
$status = & $ts status --json 2>$null | Out-String | ConvertFrom-Json
if (-not $status -or $status.BackendState -ne 'Running') {
    throw "Tailscale 에 로그인되어 있지 않습니다. 작업 표시줄의 Tailscale 아이콘에서 로그인한 뒤 다시 실행해 주세요."
}
$dns = $status.Self.DNSName.TrimEnd('.')

# 2) 서버 (이미 켜져 있으면 그대로 쓴다)
$listening = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue
if (-not $listening) {
    if (-not (Test-Path $jar)) {
        Write-Host "서버 실행 파일이 없어 먼저 만듭니다..."
        & (Join-Path $tripsync 'packaging\build-server-jar.ps1')
    }
    Write-Host "서버를 새 창에서 켭니다 (포트 $Port). 그 창을 닫으면 서버가 꺼집니다."
    Start-Process java -ArgumentList '-jar', "`"$jar`"", '--port', "$Port"
    for ($i = 0; $i -lt 40 -and -not (Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue); $i++) {
        Start-Sleep -Milliseconds 500
    }
    if (-not (Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue)) {
        throw "서버가 포트 $Port 에서 켜지지 않았습니다. 서버 창의 오류 메시지를 확인해 주세요."
    }
} else {
    Write-Host "포트 $Port 에 이미 서버가 켜져 있어 그대로 씁니다."
}

# 3) Funnel: 인터넷의 443 → 이 PC 의 서버 (암호화된 연결을 그대로 전달)
Write-Host "Tailscale Funnel 을 엽니다..."
& $ts funnel --bg --tcp=443 "tcp://localhost:$Port"
if ($LASTEXITCODE -ne 0) {
    Write-Host ""
    Write-Host "Funnel 을 열지 못했습니다. 위에 'enable Funnel' 같은 링크가 나왔다면 브라우저에서 허용한 뒤 다시 실행해 주세요."
    Write-Host "'access denied' 가 나오면 PowerShell 을 관리자 권한으로 열어 다시 실행해 주세요."
    exit 1
}
& $ts funnel status

Write-Host ""
Write-Host "=============================================="
Write-Host " 준비 끝. 앱의 로그인 화면 → 서버 '변경' 에 아래를 넣고 '연결 확인':"
Write-Host "   주소: $dns"
Write-Host "   포트: 443"
Write-Host " 이 PC 와 서버 창이 켜져 있는 동안 어디서든 접속됩니다."
Write-Host " Funnel 끄기: tailscale funnel reset"
Write-Host "=============================================="
