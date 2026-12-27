# 檔案: deploy.ps1
# 目的: 「一鍵編譯與部署.bat」的第 2～4 步：替換客戶端與伺服器的模組 → 打包客戶端 zip（整包＋只有本模組各一份）到桌面 → 啟動伺服器並篩選報錯。
#   路徑讀 tools\release.local.json（modsDirs、clientInstance、packName）。-BuildFailed 只顯示紅字（編譯失敗時）。
#   -NotesOnly：只從 GitHub 抓更新內容輸出兩個 txt 到桌面（不編譯、不替換）。
#   -AskVersion：編譯前顯示舊版本號、詢問這次的版本，寫回 gradle.properties（版本號要在編譯前定好，jar 檔名與遊戲內顯示都用它）。
param([switch]$BuildFailed, [switch]$AskVersion, [switch]$NotesOnly)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$enc = New-Object System.Text.UTF8Encoding $false
function Stop-Deploy([string]$msg) { Write-Host "停止：$msg" -ForegroundColor Red; exit 1 }
if ($BuildFailed) { Stop-Deploy '編譯失敗，沒有替換任何檔案。請看上面的錯誤訊息。' }

# 從 GitHub Releases 抓更新內容（公開儲存庫，不需要登入），輸出「所有版本」與「本次」兩個 txt 到桌面。
# 抓不到只顯示黃字，不中斷部署。
function Export-ReleaseNotes([string]$ver) {
    try {
        [Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12
        $all = @()
        for ($page = 1; $page -le 20; $page++) {
            $batch = @((Invoke-RestMethod -UseBasicParsing -TimeoutSec 30 -Headers @{ 'User-Agent' = 'deploy-script' } `
                -Uri "https://api.github.com/repos/hison950424/proving-grounds-mod/releases?per_page=100&page=$page") | ForEach-Object { $_ })
            $all += $batch
            if ($batch.Count -lt 100) { break }
        }
        $all = @($all | Where-Object { -not $_.draft } | Sort-Object { [datetime]$_.published_at } -Descending)
        if (-not $all) { throw 'GitHub 上沒有任何版本' }
        $format = {
            param($r)
            $date = ([datetime]$r.published_at).ToLocalTime().ToString('yyyy-MM-dd')
            $body = ("$($r.body)" -replace "`r`n", "`n" -replace "`n", "`r`n").Trim()
            "========== $($r.tag_name)（$date） ==========`r`n$body`r`n"
        }
        $desktop = [Environment]::GetFolderPath('Desktop')
        $bom = New-Object System.Text.UTF8Encoding $true # 記事本開中文不亂碼
        $allFile = Join-Path $desktop 'ProvingGrounds_所有版本更新內容.txt'
        [System.IO.File]::WriteAllText($allFile, (($all | ForEach-Object { & $format $_ }) -join "`r`n"), $bom)
        $this = $all | Where-Object { $_.tag_name -eq "v$ver" } | Select-Object -First 1
        $head = ''
        if (-not $this) {
            $this = $all[0]
            $head = "注意：GitHub 上還沒有 v$ver 的發佈說明，以下是目前最新發佈的版本。`r`n`r`n"
            Write-Host "  GitHub 上還沒有 v$ver，本次更新內容改放最新發佈的 $($this.tag_name)" -ForegroundColor Yellow
        }
        $thisFile = Join-Path $desktop 'ProvingGrounds_本次更新內容.txt'
        [System.IO.File]::WriteAllText($thisFile, $head + (& $format $this), $bom)
        Write-Host "  更新內容（共 $($all.Count) 個版本）：$allFile" -ForegroundColor Green
        Write-Host "  本次更新內容：$thisFile" -ForegroundColor Green
    } catch {
        Write-Host "  抓不到 GitHub 更新內容（沒有更新 txt）：$($_.Exception.Message)" -ForegroundColor Yellow
    }
}

$cfg = Get-Content (Join-Path $PSScriptRoot 'release.local.json') -Raw -Encoding UTF8 | ConvertFrom-Json
$modsDirs = @($cfg.modsDirs | ForEach-Object { [Environment]::ExpandEnvironmentVariables($_) })
$instance = [Environment]::ExpandEnvironmentVariables($cfg.clientInstance)
$mcDir = Join-Path $instance 'minecraft'

# ── 詢問版本號（編譯前） ──
if ($AskVersion) {
    $propsPath = Join-Path $root 'gradle.properties'
    $props = [System.IO.File]::ReadAllText($propsPath)
    $vm = [regex]::Match($props, '(?m)^mod_version=([^\r\n]*)')
    if (-not $vm.Success) { Stop-Deploy 'gradle.properties 找不到 mod_version' }
    $current = $vm.Groups[1].Value.Trim()
    Write-Host '目前安裝的舊版本：' -ForegroundColor Cyan
    foreach ($dir in $modsDirs) {
        $old = @(Get-ChildItem -LiteralPath $dir -File -Filter 'provinggrounds-*.jar' -ErrorAction SilentlyContinue |
            ForEach-Object { '{0}（{1:yyyy-MM-dd HH:mm}）' -f ($_.BaseName -replace '^provinggrounds-', ''), $_.LastWriteTime })
        $text = if ($old) { $old -join '、' } else { '沒有安裝' }
        Write-Host "  $text  ← $dir"
    }
    Write-Host "專案目前的版本號：$current" -ForegroundColor Cyan
    while ($true) {
        $answer = "$(Read-Host "這次的版本號是多少？（直接按 Enter 沿用 $current，輸入 q 取消）")".Trim()
        if ($answer -eq 'q') { Stop-Deploy '已取消，沒有編譯也沒有替換任何檔案。' }
        if (-not $answer) { $answer = $current }
        if ($answer -match '^\d+\.\d+\.\d+$') { break }
        Write-Host '格式要是三個數字，例如 0.42.2' -ForegroundColor Yellow
    }
    if ($answer -ne $current) {
        $props = $props.Substring(0, $vm.Index) + "mod_version=$answer" + $props.Substring($vm.Index + $vm.Length)
        [System.IO.File]::WriteAllText($propsPath, $props, $enc)
    }
    Write-Host "本次版本：$answer（舊：$current）" -ForegroundColor Green
    exit 0
}

if ($NotesOnly) {
    $v = [regex]::Match((Get-Content (Join-Path $root 'gradle.properties') -Raw), '(?m)^mod_version=(\S+)').Groups[1].Value
    Export-ReleaseNotes $v
    exit 0
}

$m = [regex]::Match((Get-Content (Join-Path $root 'gradle.properties') -Raw), '(?m)^mod_version=(\S+)')
$version = $m.Groups[1].Value
$jar = Join-Path $root "build\libs\provinggrounds-$version.jar"
if (-not (Test-Path -LiteralPath $jar)) { Stop-Deploy "找不到編譯好的 $jar" }

# ── 2. 替換模組 ──
Write-Host "[2/4] 替換模組（$version）" -ForegroundColor Cyan
# 伺服器與客戶端分開偵測：開著的那一邊只跳過它的步驟並提示，其他步驟照常做完，最後列出結果。
$procs = @(Get-CimInstance Win32_Process -Filter "Name='java.exe' OR Name='javaw.exe'")
$serverRunning = @($procs | Where-Object { $_.CommandLine -match 'forge/1\.20\.1-[\d.]+/win_args\.txt' }).Count -gt 0
$clientRunning = @($procs | Where-Object { $_.CommandLine -match 'Proving Grounds_Client_Mod' }).Count -gt 0
$summary = New-Object System.Collections.Generic.List[string]
if ($serverRunning) { Write-Host '  偵測到伺服器還開著：會跳過伺服器的模組替換與測試伺服器啟動（其他步驟照常）。' -ForegroundColor Yellow }
if ($clientRunning) { Write-Host '  偵測到 Minecraft 客戶端還開著：會跳過客戶端的模組替換與整包打包（其他步驟照常）。' -ForegroundColor Yellow }
foreach ($dir in $modsDirs) { if (-not (Test-Path -LiteralPath $dir)) { Stop-Deploy "找不到資料夾：$dir" } }
foreach ($dir in $modsDirs) {
    $isClientDir = $dir.StartsWith($instance, [StringComparison]::OrdinalIgnoreCase)
    if ($isClientDir -and $clientRunning) { Write-Host "  跳過（客戶端還開著）：$dir" -ForegroundColor Yellow; $summary.Add("跳過：客戶端模組替換（客戶端還開著）"); continue }
    if (-not $isClientDir -and $serverRunning) { Write-Host "  跳過（伺服器還開著）：$dir" -ForegroundColor Yellow; $summary.Add("跳過：伺服器模組替換（伺服器還開著）"); continue }
    Get-ChildItem -LiteralPath $dir -File -Filter '*.jar' |
        Where-Object { $_.Name -like 'provinggrounds-*.jar' -or $_.Name -like 'proving-grounds-mod*.jar' } |
        ForEach-Object { Remove-Item -LiteralPath $_.FullName -Force; Write-Host "  刪除舊版：$($_.FullName)" }
    Copy-Item -LiteralPath $jar -Destination $dir -Force
    Write-Host "  已放入：$dir" -ForegroundColor Green
    $summary.Add($(if ($isClientDir) { '已部署：客戶端模組' } else { '已部署：伺服器模組' }))
}

# 刪除目錄裡舊版本的單一模組 zip（只認 provinggrounds-數字.數字.數字.zip，且不是這次的檔名；其他檔案一律不碰）
function Remove-OldModZips([string]$dir, [string]$keepName) {
    Get-ChildItem -LiteralPath $dir -Filter 'provinggrounds-*.zip' -File -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -match '^provinggrounds-\d+\.\d+\.\d+\.zip$' -and $_.Name -ne $keepName } |
        ForEach-Object { Remove-Item -LiteralPath $_.FullName -Force; Write-Host "  刪除舊版壓縮檔：$($_.FullName)" }
}

# ── 3. 打包客戶端模組包 ──
Write-Host '[3/4] 打包客戶端模組包到桌面' -ForegroundColor Cyan
$packName = $cfg.packName
$zipPath = Join-Path ([Environment]::GetFolderPath('Desktop')) "$packName.zip"
$forge = '47.4.8'
$mmc = Join-Path $instance 'mmc-pack.json'
if (Test-Path -LiteralPath $mmc) {
    $f = (Get-Content -LiteralPath $mmc -Raw | ConvertFrom-Json).components | Where-Object { $_.uid -eq 'net.minecraftforge' }
    if ($f) { $forge = $f.version }
}
# 不放進模組包的東西（備份、紀錄、存檔、截圖等）
$exclude = @('mods-backup', 'tacz_backup', 'logs', 'crash-reports', 'saves', 'screenshots', 'servers.dat_old',
             'coremods', 'texturepacks', 'server-resource-packs', '.fabric', 'downloads')
Add-Type -AssemblyName System.IO.Compression, System.IO.Compression.FileSystem
$tmp = "$zipPath.tmp"
if ($clientRunning) {
    Write-Host '  跳過整包打包（客戶端還開著，裡面的模組還是舊版）；桌面上原有的整包不動。' -ForegroundColor Yellow
    $summary.Add('跳過：客戶端整包 zip（客戶端還開著）')
} else {
if (Test-Path -LiteralPath $tmp) { Remove-Item -LiteralPath $tmp -Force }
$zip = [System.IO.Compression.ZipFile]::Open($tmp, [System.IO.Compression.ZipArchiveMode]::Create)
try {
    # Modrinth 格式（Prism 可直接匯入）：modrinth.index.json ＋ overrides/
    $index = [ordered]@{
        formatVersion = 1; game = 'minecraft'; versionId = $version; name = $packName
        summary = "Proving Grounds 客戶端（模組 v$version）"
        files = @(); dependencies = [ordered]@{ minecraft = '1.20.1'; forge = $forge }
    }
    $w = New-Object System.IO.StreamWriter($zip.CreateEntry('modrinth.index.json').Open(), $enc)
    try { $w.Write(($index | ConvertTo-Json -Depth 5)) } finally { $w.Dispose() }
    foreach ($top in Get-ChildItem -LiteralPath $mcDir -Force) {
        if ($exclude -contains $top.Name) { continue }
        $files = if ($top.PSIsContainer) { Get-ChildItem -LiteralPath $top.FullName -Recurse -File -Force } else { @($top) }
        foreach ($file in $files) {
            $rel = $file.FullName.Substring($mcDir.Length + 1).Replace('\', '/')
            [void][System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $file.FullName, "overrides/$rel",
                [System.IO.Compression.CompressionLevel]::Optimal)
        }
    }
} finally { $zip.Dispose() }
Move-Item -LiteralPath $tmp -Destination $zipPath -Force
Write-Host "  完成：$zipPath" -ForegroundColor Green
$summary.Add('已完成：客戶端整包 zip')
}

# 另外打包一份只有本模組 jar 的 zip（給已經有整包、只需要更新模組的玩家）
$modZip = Join-Path ([Environment]::GetFolderPath('Desktop')) "provinggrounds-$version.zip"
$modTmp = "$modZip.tmp"
if (Test-Path -LiteralPath $modTmp) { Remove-Item -LiteralPath $modTmp -Force }
$zip = [System.IO.Compression.ZipFile]::Open($modTmp, [System.IO.Compression.ZipArchiveMode]::Create)
try {
    [void][System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $jar, (Split-Path -Leaf $jar),
        [System.IO.Compression.CompressionLevel]::Optimal)
} finally { $zip.Dispose() }
Move-Item -LiteralPath $modTmp -Destination $modZip -Force
Write-Host "  單一模組：$modZip" -ForegroundColor Green
$summary.Add('已完成：單一模組 zip')
Remove-OldModZips (Split-Path -Parent $modZip) (Split-Path -Leaf $modZip)

Export-ReleaseNotes $version
$summary.Add('已執行：抓更新內容 txt（抓不到只提示）')

function Show-Summary {
    Write-Host ''
    Write-Host '── 部署結果 ──' -ForegroundColor Cyan
    foreach ($line in $summary) { Write-Host "  $line" -ForegroundColor $(if ($line.StartsWith('跳過')) { 'Yellow' } else { 'Green' }) }
}
if ($serverRunning) {
    Write-Host '[4/4] 跳過啟動測試伺服器（伺服器還開著）。' -ForegroundColor Yellow
    $summary.Add('跳過：啟動測試伺服器（伺服器還開著）')
    Show-Summary
    exit 0
}

# ── 4. 啟動測試伺服器，只顯示報錯 ──
$serverDir = Split-Path -Parent $modsDirs[0]
$winArgs = Get-ChildItem (Join-Path $serverDir 'libraries\net\minecraftforge\forge\*\win_args.txt') | Select-Object -Last 1
if (-not $winArgs) { Stop-Deploy "在 $serverDir 找不到 Forge 啟動參數" }
$java = 'C:\Program Files\Java\jdk-17\bin\java.exe'
if (-not (Test-Path -LiteralPath $java)) { $java = 'java' }
$rel = $winArgs.FullName.Substring($serverDir.Length + 1).Replace('\', '/')
$logDir = Join-Path $root 'logs'
New-Item -ItemType Directory -Force $logDir | Out-Null
$logFile = Join-Path $logDir 'deploy-server.log'
Write-Host '[4/4] 啟動測試伺服器（只顯示 ERROR／Exception／Mixin；要關閉請在這個視窗輸入 stop 按 Enter）' -ForegroundColor Cyan
Write-Host "  完整日誌：$logFile"
Set-Location $serverDir
$ErrorActionPreference = 'Continue' # java 寫到錯誤輸出時不要中斷腳本
$writer = New-Object System.IO.StreamWriter($logFile, $false, $enc)
$writer.AutoFlush = $true
$count = 0
try {
    & $java '@user_jvm_args.txt' "@$rel" nogui 2>&1 | ForEach-Object {
        $line = "$_"
        $writer.WriteLine($line)
        if ($line -match '/(ERROR|FATAL)\]|Exception|Caused by|Mixin apply failed|/WARN\] \[mixin.*provinggrounds') { $count++; Write-Host $line -ForegroundColor Red }
        elseif ($line -match 'Done \(') { Write-Host $line -ForegroundColor Green; Write-Host '  伺服器啟動完成，測完輸入 stop 關閉。' -ForegroundColor Green }
    }
} finally { $writer.Dispose() }
Write-Host "伺服器已結束，共篩出 $count 行報錯／相關訊息。" -ForegroundColor Cyan
$summary.Add('已完成：測試伺服器啟動與報錯篩選')
Show-Summary
