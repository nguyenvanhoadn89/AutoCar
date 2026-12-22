# Đăng APK của phiên bản hiện tại lên GitHub Releases. Mã nguồn phải được commit và push trước.
#   .\tools\release.ps1 -NotesFile ghi-chu.txt
# Dùng đăng nhập GitHub mà git đã lưu trên máy này.
param([Parameter(Mandatory)][string]$NotesFile)
$ErrorActionPreference = 'Stop'
[Net.ServicePointManager]::SecurityProtocol = 'Tls12'
$ProgressPreference = 'SilentlyContinue'
$root = Split-Path $PSScriptRoot
$signer = '1cabbd4c2649c19c516017e094ed76e336f43ede4c8859fea19ddeca4b5b3f3a'

$gradle = [IO.File]::ReadAllText("$root\app\build.gradle.kts")
$version = [regex]::Match($gradle, 'versionName = "([^"]+)"').Groups[1].Value
$code = [regex]::Match($gradle, 'versionCode = (\d+)').Groups[1].Value
$repo = [regex]::Match([IO.File]::ReadAllText("$root\update.properties"), '(?m)^repo=(.*)$').Groups[1].Value.Trim()
$notes = [IO.File]::ReadAllText((Resolve-Path $NotesFile)).Trim()
$apk = "$root\AutoCar-$version.apk"
$tag = "v$version"

# APK phải đúng phiên bản và ký đúng khoá, nếu không máy người dùng sẽ không cập nhật được
if (-not $env:JAVA_HOME) { $env:JAVA_HOME = (Get-ChildItem "$env:LOCALAPPDATA\Android\jdk")[0].FullName }
$tools = (Get-ChildItem "$env:LOCALAPPDATA\Android\Sdk\build-tools" | Sort-Object Name | Select-Object -Last 1).FullName
$badging = (& "$tools\aapt2.exe" dump badging $apk) -join "`n"
if (-not $badging.Contains("versionCode='$code' versionName='$version'")) { throw "APK không phải bản $version ($code)" }
$certs = (& "$tools\apksigner.bat" verify --min-sdk-version 23 --print-certs $apk) -join "`n"
if ($LASTEXITCODE -ne 0 -or -not $certs.Contains($signer)) { throw 'APK không ký bằng khoá phát hành' }

$git = @('-c', 'safe.directory=*', '-c', 'core.autocrlf=false', '-c', 'core.fileMode=false', '-C', $root)
if (git @git status --porcelain) { throw 'Còn thay đổi chưa commit' }
$head = git @git rev-parse HEAD
if (((git @git ls-remote origin refs/heads/main) -split '\s')[0] -ne $head) { throw 'Chưa push commit mới nhất' }

# Lấy đăng nhập đã lưu của git; không in ra và không lưu ở đâu khác
$info = New-Object Diagnostics.ProcessStartInfo 'git', 'credential fill'
$info.UseShellExecute = $false
$info.RedirectStandardInput = $true
$info.RedirectStandardOutput = $true
$info.EnvironmentVariables['GIT_TERMINAL_PROMPT'] = '0'
$info.EnvironmentVariables['GCM_INTERACTIVE'] = 'never'
$process = [Diagnostics.Process]::Start($info)
$process.StandardInput.Write("protocol=https`nhost=github.com`nusername=$($repo.Split('/')[0])`n`n")
$process.StandardInput.Close()
$token = [regex]::Match($process.StandardOutput.ReadToEnd(), '(?m)^password=(\S+)').Groups[1].Value
if (-not $token) { throw 'Git chưa lưu đăng nhập GitHub trên máy này' }
$headers = @{ Authorization = "Bearer $token"; Accept = 'application/vnd.github+json'; 'User-Agent' = 'AutoCar-release' }
$api = "https://api.github.com/repos/$repo/releases"

function Send-Json($method, $url, $data) {
    Invoke-RestMethod -Method $method $url -Headers $headers -ContentType 'application/json; charset=utf-8' `
        -Body ([Text.Encoding]::UTF8.GetBytes(($data | ConvertTo-Json)))
}

$existing = @(Invoke-RestMethod "${api}?per_page=100" -Headers $headers | ForEach-Object { $_ } | Where-Object { $_.tag_name -eq $tag })
if ($existing.Count) { throw "Đã có bản $tag trên GitHub. Hãy tăng versionCode và versionName." }

# Tạo bản nháp trước, tải APK xong mới công bố để app không thấy bản thiếu tệp
$release = Send-Json 'Post' $api @{ tag_name = $tag; target_commitish = $head; name = "AutoCar $version"; body = $notes; draft = $true }
try {
    $upload = "https://uploads.github.com/repos/$repo/releases/$($release.id)/assets?name=AutoCar-$version.apk"
    $asset = Invoke-RestMethod -Method Post $upload -Headers $headers -InFile $apk -ContentType 'application/vnd.android.package-archive'
    if ($asset.size -ne (Get-Item $apk).Length) { throw 'APK tải lên bị thiếu' }
    if ($asset.digest -and $asset.digest -ne "sha256:$((Get-FileHash $apk).Hash.ToLower())") { throw 'APK tải lên bị hỏng' }
    $release = Send-Json 'Patch' "$api/$($release.id)" @{ draft = $false; make_latest = 'true' }
} catch {
    Invoke-RestMethod -Method Delete "$api/$($release.id)" -Headers $headers | Out-Null # bỏ bản nháp vừa tạo
    throw
}
"Đã phát hành: $($release.html_url)"