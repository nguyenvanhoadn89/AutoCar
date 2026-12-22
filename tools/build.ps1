# Build trên bản sao ở ổ cứng máy này (ổ mạng rất chậm). Ví dụ:
#   .\tools\build.ps1 testDebugUnitTest assembleRelease lintDebug -Plive --continue
# Build được assembleRelease thì chép APK về thư mục gốc với tên AutoCar-<phiên bản>.apk
$root = Split-Path $PSScriptRoot
# Muốn chạy hai lượt cùng lúc thì đặt $env:AUTOCAR_WORK khác nhau cho mỗi lượt
$work = if ($env:AUTOCAR_WORK) { $env:AUTOCAR_WORK } else { "$env:LOCALAPPDATA\AutoCar-build" }
if (-not $env:JAVA_HOME) { $env:JAVA_HOME = (Get-ChildItem "$env:LOCALAPPDATA\Android\jdk")[0].FullName }
if (-not $env:ANDROID_HOME) { $env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk" }

robocopy $root $work /MIR /XD .git .gradle build .idea .vscode .claude /XF *.apk *.aab local.properties build.log /NFL /NDL /NJH /NJS /NP | Out-Null
if ($LASTEXITCODE -ge 8) { throw "Không chép được mã nguồn sang $work" }

$ErrorActionPreference = 'Continue'
& "$work\gradlew.bat" -p $work --console=plain --no-daemon @args *> "$work\build.log"
$code = $LASTEXITCODE
Get-Content "$work\build.log" | Where-Object {
    $_ -notmatch 'kotlin.Metadata' -and
    $_ -match ' (PASSED|FAILED)$|^BUILD|went wrong|error:|^e: |AssertionError|Exception:|at vn.autocar' } | Select-Object -First 100

if ($code -eq 0 -and $args -contains 'assembleRelease') {
    $version = [regex]::Match([IO.File]::ReadAllText("$root\app\build.gradle.kts"), 'versionName = "([^"]+)"').Groups[1].Value
    Copy-Item "$work\app\build\outputs\apk\release\app-release.apk" "$root\AutoCar-$version.apk"
    "APK: AutoCar-$version.apk"
}
exit $code