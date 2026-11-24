# TripSync 서버를 클라우드(리눅스)에 올릴 실행 파일 하나(tripsync-server.jar)로 묶는다.
#
#   사용법 (tripsync 폴더에서, PowerShell):
#     powershell -ExecutionPolicy Bypass -File packaging\build-server-jar.ps1
#
#   결과: packaging\dist\tripsync-server.jar
#   실행: java -jar tripsync-server.jar --port 7070 --db /home/ubuntu/tripsync/tripsync-server.db
#
# 화면(JavaFX) 없이 서버에 필요한 코드(server · net · model · util)와 SQLite 드라이버만 넣는다.
# 필요한 것: JDK 17 (javac · jar), IntelliJ 에서 Maven 을 한 번 불러와 둔 상태 (~/.m2 에 sqlite-jdbc · slf4j).

$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent $PSScriptRoot                # tripsync 폴더
$src = Join-Path $root 'src\main\java'
$resources = Join-Path $root 'src\main\resources'
$m2 = Join-Path $env:USERPROFILE '.m2\repository'
$work = Join-Path $root 'target\server-jar'
$dist = Join-Path $PSScriptRoot 'dist'
$jarFile = Join-Path $dist 'tripsync-server.jar'

$deps = @(
    'org\xerial\sqlite-jdbc\3.45.3.0\sqlite-jdbc-3.45.3.0.jar',
    'org\slf4j\slf4j-api\2.0.13\slf4j-api-2.0.13.jar',
    'org\slf4j\slf4j-nop\2.0.13\slf4j-nop-2.0.13.jar',
    'com\google\code\gson\gson\2.15.0\gson-2.15.0.jar'
) | ForEach-Object { Join-Path $m2 $_ }

foreach ($dep in $deps) {
    if (-not (Test-Path $dep)) {
        throw "의존 라이브러리가 없습니다: $dep`nIntelliJ 의 Maven 창에서 'Reload All Maven Projects' 를 먼저 눌러 주세요."
    }
}
# JDK 도구 찾기: PATH → JAVA_HOME → 'java' 가 알려 주는 java.home (Oracle 설치는 PATH 에 java · javac 만 둔다)
function Find-JdkTool([string]$name) {
    $cmd = Get-Command $name -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    $homes = @()
    if ($env:JAVA_HOME) { $homes += $env:JAVA_HOME }
    # java 가 설정을 stderr 로 출력하는데, PowerShell 5.1 은 이를 오류로 다뤄 멈추므로 cmd 를 거쳐 읽는다.
    $settings = cmd /c "java -XshowSettings:properties -version 2>&1" | Out-String
    if ($settings -match 'java\.home = (.+)') { $homes += $Matches[1].Trim() }
    foreach ($h in $homes) {
        $exe = Join-Path $h "bin\$name.exe"
        if (Test-Path $exe) { return $exe }
    }
    throw "$name 을 찾지 못했습니다. JDK 17 이 설치되어 있어야 합니다 (JAVA_HOME 을 JDK 폴더로 지정해도 됩니다)."
}
$javac = Find-JdkTool 'javac'
$jar = Find-JdkTool 'jar'

if (Test-Path $work) { Remove-Item -Recurse -Force $work }
New-Item -ItemType Directory -Force (Join-Path $work 'classes') | Out-Null
New-Item -ItemType Directory -Force $dist | Out-Null

# 1) 서버에 필요한 소스만 컴파일 (Java 17 대상: 클라우드에 Java 17 이상이면 실행된다)
$sources = @()
foreach ($pkg in 'server', 'net', 'model', 'util') {
    $sources += Get-ChildItem -Recurse -Filter *.java (Join-Path $src "com\tripsync\$pkg") | ForEach-Object { $_.FullName }
}
$sources += Join-Path $src 'com\tripsync\data\DataAccessException.java'
# 소스 목록 파일에는 tripsync 폴더 기준 상대 경로를 쓴다 (폴더 이름에 한글이 있어도 javac 가 읽을 수 있게).
$listFile = Join-Path $work 'sources.txt'
$sources | ForEach-Object { $_.Substring($root.Length + 1) -replace '\\', '/' } | Set-Content -Encoding ascii $listFile
$classpath = ($deps -join ';')
Push-Location $root
try {
    & $javac -encoding UTF-8 --release 17 -cp $classpath -d (Join-Path $work 'classes') "@$listFile"
    if ($LASTEXITCODE -ne 0) { throw '서버 코드를 컴파일하지 못했습니다.' }
} finally {
    Pop-Location
}

# 2) DB 스키마
New-Item -ItemType Directory -Force (Join-Path $work 'classes\com\tripsync\db') | Out-Null
Copy-Item (Join-Path $resources 'com\tripsync\db\schema.sql') (Join-Path $work 'classes\com\tripsync\db\')

# 3) 라이브러리를 풀어 함께 넣는다 (서명 파일 · 모듈 정보는 빼고)
Push-Location (Join-Path $work 'classes')
try {
    foreach ($dep in $deps) {
        & $jar xf $dep
        if ($LASTEXITCODE -ne 0) { throw "라이브러리를 풀지 못했습니다: $dep" }
    }
    Remove-Item -Force -ErrorAction SilentlyContinue 'META-INF\MANIFEST.MF', 'module-info.class'
    Get-ChildItem 'META-INF' -Include *.SF, *.RSA, *.DSA, *.EC -Recurse -ErrorAction SilentlyContinue | Remove-Item -Force
    Get-ChildItem 'META-INF\versions' -Recurse -Filter module-info.class -ErrorAction SilentlyContinue | Remove-Item -Force
} finally {
    Pop-Location
}

# 4) 실행 파일 (Main-Class: ServerMain)
if (Test-Path $jarFile) { Remove-Item -Force $jarFile }
& $jar --create --file $jarFile --main-class com.tripsync.server.ServerMain -C (Join-Path $work 'classes') .
if ($LASTEXITCODE -ne 0) { throw 'jar 를 만들지 못했습니다.' }

$size = [math]::Round((Get-Item $jarFile).Length / 1MB, 1)
Write-Host "만들었습니다: $jarFile ($size MB)"
Write-Host "확인: java -jar `"$jarFile`" --port 7070 --db .\test-server.db"
