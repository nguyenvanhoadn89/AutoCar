# Báo lỗi nếu tệp sắp đưa lên GitHub chứa secret, mật khẩu hoặc khoá ký. Chạy sau "git add", trước "git commit".
$root = Split-Path $PSScriptRoot
function Get-Value($file, $key) {
    if (Test-Path "$root\$file") {
        [regex]::Match([IO.File]::ReadAllText("$root\$file"), "(?m)^$key=(.*)$").Groups[1].Value.Trim()
    }
}
$secrets = @((Get-Value 'keystore.properties' 'storePassword'), (Get-Value 'oauth.properties' 'clientSecret'), ('GOCSPX' + '-'), ('PRIVATE' + ' KEY')) | Where-Object { $_ }
$files = git -c safe.directory=* -c core.quotepath=false -C $root ls-files --cached
if (-not $files) { throw 'Không đọc được danh sách tệp của git' }
$bad = 0
foreach ($file in $files) {
    if (-not (Test-Path -LiteralPath "$root\$file")) { continue }
    $text = [IO.File]::ReadAllText("$root\$file")
    if ($file -match '\.(jks|keystore|apk|aab)$|(oauth|keystore|local)\.properties$' -or
        ($secrets | Where-Object { $text.Contains($_) })) { "KHÔNG ĐƯỢC ĐƯA LÊN: $file"; $bad++ }
}
if ($bad) { exit 1 }
"Đã quét $($files.Count) tệp, không có secret"
exit 0