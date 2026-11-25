# TripSync 배포판을 만든다: 자바가 설치되지 않은 PC 에서도 TripSync.exe 를 더블클릭하면 실행된다 (설치 과정 없음).
#
#   사용법 (tripsync 폴더에서, PowerShell):
#     powershell -ExecutionPolicy Bypass -File packaging\build-app.ps1
#
#   결과: packaging\dist\TripSync\TripSync.exe           앱
#         packaging\dist\TripSync\TripSync-Server.exe    서버 (콘솔 창. 서버 PC 에서만)
#         packaging\dist\TripSync-<버전>-windows.zip      위 폴더를 묶은 것 (USB · 메일로 옮길 때)
#
# 순서: 소스 컴파일 → tripsync.jar → jlink 로 필요한 자바 모듈만 담은 런타임 → jpackage 로 exe 폴더 → zip
# 필요한 것: JDK 17 이상 (jpackage · jlink 가 들어 있다), IntelliJ 에서 Maven 을 한 번 불러와 둔 상태 (~/.m2)
# 설치 마법사(.msi · setup.exe)는 WiX Toolset 이 있어야 해서 만들지 않는다. 폴더째 복사해 쓰면 되고,
# 관리자 권한이 없는 강의실 PC 에서도 실행된다.

$ErrorActionPreference = 'Stop'

$version = '1.0.0'
$root = Split-Path -Parent $PSScriptRoot                # tripsync 폴더
$src = Join-Path $root 'src\main\java'
$resources = Join-Path $root 'src\main\resources'
$m2 = Join-Path $env:USERPROFILE '.m2\repository'
$work = Join-Path $root 'target\app'
$dist = Join-Path $PSScriptRoot 'dist'
$appDir = Join-Path $dist 'TripSync'
$zipFile = Join-Path $dist "TripSync-$version-windows.zip"

# pom.xml 의 의존 라이브러리 (테스트용 JUnit 은 빼고). JavaFX 는 Windows 용(-win) jar.
$deps = @(
    'org\openjfx\javafx-base\21.0.2\javafx-base-21.0.2-win.jar',
    'org\openjfx\javafx-controls\21.0.2\javafx-controls-21.0.2-win.jar',
    'org\openjfx\javafx-fxml\21.0.2\javafx-fxml-21.0.2-win.jar',
    'org\openjfx\javafx-graphics\21.0.2\javafx-graphics-21.0.2-win.jar',
    'org\xerial\sqlite-jdbc\3.45.3.0\sqlite-jdbc-3.45.3.0.jar',
    'org\slf4j\slf4j-api\2.0.13\slf4j-api-2.0.13.jar',
    'org\slf4j\slf4j-nop\2.0.13\slf4j-nop-2.0.13.jar',
    'net\java\dev\jna\jna\5.14.0\jna-5.14.0.jar',
    'com\google\code\gson\gson\2.15.0\gson-2.15.0.jar',
    'com\google\errorprone\error_prone_annotations\2.50.0\error_prone_annotations-2.50.0.jar',
    'com\github\librepdf\openpdf\2.0.5\openpdf-2.0.5.jar',
    'net\sf\biweekly\biweekly\0.6.8\biweekly-0.6.8.jar',
    'com\github\mangstadt\vinnie\2.0.2\vinnie-2.0.2.jar',
    'commons-codec\commons-codec\1.10\commons-codec-1.10.jar',
    'com\fasterxml\jackson\core\jackson-core\2.16.1\jackson-core-2.16.1.jar',
    'com\fasterxml\jackson\core\jackson-databind\2.16.1\jackson-databind-2.16.1.jar',
    'com\fasterxml\jackson\core\jackson-annotations\2.16.1\jackson-annotations-2.16.1.jar',
    'org\kordamp\ikonli\ikonli-core\12.4.0\ikonli-core-12.4.0.jar',
    'org\kordamp\ikonli\ikonli-javafx\12.4.0\ikonli-javafx-12.4.0.jar',
    'org\kordamp\ikonli\ikonli-weathericons-pack\12.4.0\ikonli-weathericons-pack-12.4.0.jar'
) | ForEach-Object { Join-Path $m2 $_ }

# 앱이 쓰는 자바 모듈. jdeps 가 찾은 것 + 코드에 드러나지 않아 jdeps 가 못 찾는 것:
#   jdk.crypto.ec  — 암호화 연결(TLS · HTTPS)의 EC 알고리즘. 없으면 서버 · 지도 · 날씨 접속이 실패한다
#   jdk.localedata — 한국어 날짜 · 요일 표시
#   jdk.charsets   — 서버 콘솔의 한글 출력 (MS949)
$modules = @(
    'java.base', 'java.desktop', 'java.logging', 'java.net.http', 'java.scripting', 'java.sql', 'java.xml',
    'jdk.jfr', 'jdk.unsupported', 'jdk.crypto.ec', 'jdk.localedata', 'jdk.charsets'
) -join ','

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
    throw "$name 을 찾지 못했습니다. JDK 17 이상이 설치되어 있어야 합니다 (JAVA_HOME 을 JDK 폴더로 지정해도 됩니다)."
}
$javac = Find-JdkTool 'javac'
$jar = Find-JdkTool 'jar'
$jlink = Find-JdkTool 'jlink'
$jpackage = Find-JdkTool 'jpackage'

function Assert-Exit([string]$what) {
    if ($LASTEXITCODE -ne 0) { throw "$what 실패 (종료 코드 $LASTEXITCODE)" }
}

# 0) 이전 결과 지우기
if (Test-Path $appDir) {
    try {
        Remove-Item -Recurse -Force $appDir
    } catch {
        throw "packaging\dist\TripSync 를 지우지 못했습니다. 실행 중인 TripSync 를 모두 닫고 다시 실행해 주세요."
    }
}
if (Test-Path $zipFile) { Remove-Item -Force $zipFile }
if (Test-Path $work) { Remove-Item -Recurse -Force $work }
$classes = Join-Path $work 'classes'
$inputDir = Join-Path $work 'input'
$runtime = Join-Path $work 'runtime'
New-Item -ItemType Directory -Force $classes, $inputDir, $dist | Out-Null

# 1) 컴파일 (Java 17 대상). 소스 목록 파일에는 tripsync 폴더 기준 상대 경로를 쓴다 (폴더 이름의 한글 때문).
Write-Host '[1/5] 컴파일'
$listFile = Join-Path $work 'sources.txt'
Get-ChildItem -Recurse -Filter *.java $src | ForEach-Object { $_.FullName.Substring($root.Length + 1) -replace '\\', '/' } |
    Set-Content -Encoding ascii $listFile
Push-Location $root
try {
    & $javac -encoding UTF-8 --release 17 -cp ($deps -join ';') -d $classes "@$listFile"
    Assert-Exit '컴파일'
} finally {
    Pop-Location
}
Copy-Item -Path (Join-Path $resources '*') -Destination $classes -Recurse -Force

# 2) tripsync.jar + 라이브러리
Write-Host '[2/5] tripsync.jar'
& $jar --create --file (Join-Path $inputDir 'tripsync.jar') -C $classes .
Assert-Exit 'jar 만들기'
$deps | ForEach-Object { Copy-Item $_ $inputDir }

# 3) 필요한 모듈만 담은 자바 런타임. 서버가 처음 켤 때 인증서를 만드는 keytool 이 bin 에 있어야 해서
#    --strip-native-commands 는 쓰지 않는다.
Write-Host '[3/5] 자바 런타임 (jlink)'
& $jlink --add-modules $modules --include-locales=en,ko --strip-debug --no-header-files --no-man-pages `
    --compress=2 --output $runtime
Assert-Exit 'jlink'

# 4) exe 폴더 (app-image): 앱 TripSync.exe + 서버 TripSync-Server.exe
Write-Host '[4/5] exe 만들기 (jpackage)'
$serverLauncher = Join-Path $work 'TripSync-Server.properties'
@(
    'main-jar=tripsync.jar',
    'main-class=com.tripsync.server.ServerMain',
    'win-console=true',
    'java-options=-Dfile.encoding=UTF-8'
) | Set-Content -Encoding ascii $serverLauncher
& $jpackage --type app-image --dest $dist --name TripSync --app-version $version `
    --vendor 'UI5Team' --description 'TripSync travel planner' --copyright 'UI5Team' `
    --icon (Join-Path $PSScriptRoot 'tripsync.ico') `
    --input $inputDir --main-jar tripsync.jar --main-class com.tripsync.Launcher `
    --runtime-image $runtime --java-options '-Dfile.encoding=UTF-8' `
    --add-launcher "TripSync-Server=$serverLauncher"
Assert-Exit 'jpackage'

# 5) zip
Write-Host '[5/5] zip'
Compress-Archive -Path $appDir -DestinationPath $zipFile -CompressionLevel Optimal

$size = (Get-ChildItem -Recurse $appDir | Measure-Object -Property Length -Sum).Sum
Write-Host ''
Write-Host ("만들었습니다: {0}  ({1:N0} MB)" -f (Join-Path $appDir 'TripSync.exe'), ($size / 1MB))
Write-Host ("            {0}  ({1:N0} MB)" -f $zipFile, ((Get-Item $zipFile).Length / 1MB))
Write-Host '다른 PC: zip 을 풀고 TripSync 폴더의 TripSync.exe 실행 (자바 설치 필요 없음)'
Write-Host '서버 PC: TripSync-Server.exe 실행 (IntelliJ 없이 서버 켜기)'
