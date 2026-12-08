# 檔案: deploy.ps1
# 目的: 「一鍵部署.bat」的第 2～4 步（Minecraft 26.3 / NeoForge 26.3.0.119 / Java 25）：
#   - 備份並替換 MC 26.3 伺服器（C:\mcdatapack\server_mc26\mods）模組 jar（嚴禁觸碰 1.20.1 舊伺服器與 backups）
#   - 打包純淨 26.3 客戶端整合包與單一模組 zip 到桌面（僅含 provinggrounds-<version>.jar 與原創安全設定，排除 TACZ / lrtactical / connectedglass / doomsday_decoration 等 1.20.1 舊模組）
#   - 啟動 26.3 測試伺服器並即時篩選 ERROR / Exception / Mixin（可加 -SkipServer 僅打包與部署不阻塞啟動）
param([switch]$BuildFailed, [switch]$AskVersion, [switch]$NotesOnly, [switch]$SkipServer, [switch]$ClientOnly)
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

$BackupKeep = 3
function Limit-Backups([string]$backupDir, [int]$Keep) {
    $jars = @(Get-ChildItem -LiteralPath $backupDir -Filter 'provinggrounds-*.jar' -File -ErrorAction SilentlyContinue |
        Sort-Object LastWriteTime -Descending)
    foreach ($j in ($jars | Select-Object -Skip $Keep)) {
        Remove-Item -LiteralPath $j.FullName -Force -ErrorAction Stop
        Write-Host "  刪除較舊備份：$($j.Name)"
    }
}

function Assert-SafeTargetPath([string]$path, [string]$label) {
    if ($path -match '(?i)1\.20\.1|\\backups(\\|$)') {
        Stop-Deploy "安全紅線阻擋：$label 指向受保護的舊版或備份路徑（$path），禁止修改！"
    }
}

# ── 讀取 gradle.properties（唯一版本來源） ──
$propsPath = Join-Path $root 'gradle.properties'
$props = [System.IO.File]::ReadAllText($propsPath)
$vm = [regex]::Match($props, '(?m)^mod_version=([^\r\n]*)')
if (-not $vm.Success) { Stop-Deploy 'gradle.properties 找不到 mod_version' }
$version = $vm.Groups[1].Value.Trim()
$mcMatch = [regex]::Match($props, '(?m)^minecraft_version=([^\r\n]*)')
$mcVersion = if ($mcMatch.Success) { $mcMatch.Groups[1].Value.Trim() } else { '26.3' }
$neoMatch = [regex]::Match($props, '(?m)^neo_version=([^\r\n]*)')
$neoVersion = if ($neoMatch.Success) { $neoMatch.Groups[1].Value.Trim() } else { '26.3.0.119' }

# ── 讀取本機路徑設定（tools\release.local.json，缺失時套用 MC 26.3 安全預設） ──
$cfgPath = Join-Path $PSScriptRoot 'release.local.json'
$cfg = if (Test-Path -LiteralPath $cfgPath) { Get-Content -LiteralPath $cfgPath -Raw -Encoding UTF8 | ConvertFrom-Json } else { [pscustomobject]@{} }

$modsDirs = if ($cfg.modsDirs -and @($cfg.modsDirs).Count -gt 0) {
    @($cfg.modsDirs | ForEach-Object { [Environment]::ExpandEnvironmentVariables("$_") })
} else {
    @('C:\mcdatapack\server_mc26\mods')
}
$serverDir = if ($cfg.serverDir) { [Environment]::ExpandEnvironmentVariables("$($cfg.serverDir)") } else { Split-Path -Parent $modsDirs[0] }
$packName = if ($cfg.packName) { "$($cfg.packName)" } else { 'ProvingGrounds_26.3_Client' }
$javaExe = if ($cfg.javaExe) { [Environment]::ExpandEnvironmentVariables("$($cfg.javaExe)") } else { 'C:\Program Files\Java\jdk-25\bin\java.exe' }
if (-not (Test-Path -LiteralPath $javaExe)) { $javaExe = 'java' }

foreach ($dir in $modsDirs) { Assert-SafeTargetPath $dir 'modsDirs' }
Assert-SafeTargetPath $serverDir 'serverDir'

# ── 詢問版本號（編譯前） ──
if ($AskVersion) {
    Write-Host "目標環境：Minecraft $mcVersion / NeoForge $neoVersion（獨立模組模式）" -ForegroundColor Cyan
    Write-Host '目前伺服器安裝的舊版本：' -ForegroundColor Cyan
    foreach ($dir in $modsDirs) {
        $old = @(Get-ChildItem -LiteralPath $dir -File -Filter 'provinggrounds-*.jar' -ErrorAction SilentlyContinue |
            ForEach-Object { '{0}（{1:yyyy-MM-dd HH:mm}）' -f ($_.BaseName -replace '^provinggrounds-', ''), $_.LastWriteTime })
        $text = if ($old) { $old -join '、' } else { '沒有安裝' }
        Write-Host "  $text  ← $dir"
    }
    Write-Host "專案目前的版本號：$version" -ForegroundColor Cyan
    while ($true) {
        $answer = "$(Read-Host "這次的版本號是多少？（直接按 Enter 沿用 $version，輸入 q 取消）")".Trim()
        if ($answer -eq 'q') { Stop-Deploy '已取消，沒有編譯也沒有替換任何檔案。' }
        if (-not $answer) { $answer = $version }
        if ($answer -match '^\d+\.\d+\.\d+$') { break }
        Write-Host '格式要是三個數字，例如 0.49.0' -ForegroundColor Yellow
    }
    if ($answer -ne $version) {
        $props = $props.Substring(0, $vm.Index) + "mod_version=$answer" + $props.Substring($vm.Index + $vm.Length)
        [System.IO.File]::WriteAllText($propsPath, $props, $enc)
    }
    Write-Host "本次版本：$answer（舊：$version）" -ForegroundColor Green
    exit 0
}

if ($NotesOnly) {
    Export-ReleaseNotes $version
    exit 0
}

$jar = Join-Path $root "build\libs\provinggrounds-$version.jar"
if (-not (Test-Path -LiteralPath $jar)) { Stop-Deploy "找不到編譯好的 $jar" }

# ── 2. 備份並替換 MC 26.3 伺服器模組 ──
if (-not $ClientOnly) {
Write-Host "[2/4] 備份並替換 MC $mcVersion 伺服器模組（$version）" -ForegroundColor Cyan
$running = Get-CimInstance Win32_Process -Filter "Name='java.exe' OR Name='javaw.exe'" |
    Where-Object { $_.CommandLine -match 'neoforge/26\.3|server_mc26' }
if ($running) { Stop-Deploy 'MC 26.3 測試伺服器還在執行中，請關閉後再重新部署。' }

$forbiddenLegacyPattern = '(?i)^(tacz|lrtactical|connectedglass|doomsday_decoration|simplebedrockmodel|mcef|embeddium|oculus|rubidium|modernfix|immediatelyfast|entityculling|ferritecore|fusion|supermartijn642corelib).*\.jar$'
foreach ($dir in $modsDirs) {
    if (-not (Test-Path -LiteralPath $dir)) { New-Item -ItemType Directory -Force -Path $dir | Out-Null }
    $backupDir = Join-Path (Split-Path -Parent $dir) 'mods-backup'
    New-Item -ItemType Directory -Force -Path $backupDir | Out-Null

    Get-ChildItem -LiteralPath $dir -File -Filter '*.jar' -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -like 'provinggrounds-*.jar' -or $_.Name -like 'proving-grounds-mod*.jar' } |
        ForEach-Object {
            $bakName = if (Test-Path -LiteralPath (Join-Path $backupDir $_.Name)) {
                "{0}_{1}{2}" -f $_.BaseName, (Get-Date -Format 'yyyyMMddHHmmss'), $_.Extension
            } else { $_.Name }
            Move-Item -LiteralPath $_.FullName -Destination (Join-Path $backupDir $bakName) -Force
            Write-Host "  已備份舊版：$($_.Name) → mods-backup\$bakName"
        }
    Limit-Backups $backupDir $BackupKeep

    # 防呆：若誤放 1.20.1 舊第三方依賴 jar 一併清理隔離到 mods-backup
    Get-ChildItem -LiteralPath $dir -File -Filter '*.jar' -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -match $forbiddenLegacyPattern } |
        ForEach-Object {
            Move-Item -LiteralPath $_.FullName -Destination (Join-Path $backupDir "$($_.BaseName)_legacy1201$($_.Extension)") -Force
            Write-Host "  已移除不相容 1.20.1 舊模組：$($_.Name)" -ForegroundColor Yellow
        }

    Copy-Item -LiteralPath $jar -Destination (Join-Path $dir (Split-Path -Leaf $jar)) -Force
    Write-Host "  已部署新版：$(Join-Path $dir (Split-Path -Leaf $jar))" -ForegroundColor Green
}
} else {
Write-Host "[2/4] 已略過伺服器模組替換（-ClientOnly 模式）。" -ForegroundColor Yellow
}

# ── 3. 打包純淨 MC 26.3 客戶端整合包與單一模組 zip 到桌面 ──
Write-Host "[3/4] 匯出純淨 MC $mcVersion 客戶端整合包到桌面（僅含 provinggrounds-$version.jar 與原創資源）" -ForegroundColor Cyan
$desktop = [Environment]::GetFolderPath('Desktop')
foreach ($oldPattern in @('ProvingGrounds_26.3_Client_*.zip', 'ProvingGrounds_26.3_Client-*.zip', 'provinggrounds-*.zip', 'provinggrounds-*.jar', 'ProvingGrounds_*更新內容*.txt')) {
    Get-ChildItem -LiteralPath $desktop -Filter $oldPattern -File -ErrorAction SilentlyContinue |
        Where-Object { $_.Extension -ne '.lnk' } |
        ForEach-Object {
            Remove-Item -LiteralPath $_.FullName -Force -ErrorAction SilentlyContinue
            Write-Host "  已清除桌面舊檔：$($_.Name)" -ForegroundColor DarkGray
        }
}
$zipPath = Join-Path $desktop "$packName-$version.zip"
Add-Type -AssemblyName System.IO.Compression, System.IO.Compression.FileSystem

$tmp = "$zipPath.tmp"
if (Test-Path -LiteralPath $tmp) { Remove-Item -LiteralPath $tmp -Force }
$zip = [System.IO.Compression.ZipFile]::Open($tmp, [System.IO.Compression.ZipArchiveMode]::Create)
$packedFiles = 0
try {
    # Modrinth 格式（Prism Launcher 26.3 / NeoForge 26.3.0.119 可直接匯入）：modrinth.index.json ＋ overrides/
    $index = [ordered]@{
        formatVersion = 1
        game          = 'minecraft'
        versionId     = $version
        name          = "$packName v$version"
        summary       = "Proving Grounds 獨立多人競技模組（MC $mcVersion / NeoForge $neoVersion / v$version，無需 TaCZ 等舊版第三方模組）"
        files         = @()
        dependencies  = [ordered]@{
            minecraft = $mcVersion
            neoforge  = $neoVersion
        }
    }
    $w = New-Object System.IO.StreamWriter($zip.CreateEntry('modrinth.index.json').Open(), $enc)
    try { $w.Write(($index | ConvertTo-Json -Depth 5)) } finally { $w.Dispose() }

    # 僅打包新版獨立模組 JAR（所有原創模型/材質/音效/武器與配件 JSON 均已內嵌於 jar）
    $jarEntryName = "overrides/mods/$(Split-Path -Leaf $jar)"
    [void][System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $jar, $jarEntryName,
        [System.IO.Compression.CompressionLevel]::Optimal)
    $packedFiles++

    # 選擇性保留原創客戶端純淨設定（絕不打包 mods/、tacz/、lrtactical/connectedglass/doomsday_decoration 等 1.20.1 舊內容）
    if ($cfg.clientInstance) {
        $instance = [Environment]::ExpandEnvironmentVariables("$($cfg.clientInstance)")
        $mcDir = Join-Path $instance 'minecraft'
        if (Test-Path -LiteralPath $mcDir) {
            foreach ($safeRootFile in @('options.txt', 'servers.dat', 'icon.png')) {
                $srcFile = Join-Path $mcDir $safeRootFile
                if (Test-Path -LiteralPath $srcFile -PathType Leaf) {
                    [void][System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
                        $zip, $srcFile, "overrides/$safeRootFile", [System.IO.Compression.CompressionLevel]::Optimal)
                    $packedFiles++
                }
            }
            $cfgDir = Join-Path $mcDir 'config'
            $hasClientToml = $false
            if (Test-Path -LiteralPath $cfgDir -PathType Container) {
                Get-ChildItem -LiteralPath $cfgDir -File -Filter 'provinggrounds*' -ErrorAction SilentlyContinue | ForEach-Object {
                    if ($_.Name -eq 'provinggrounds-client.toml') { $hasClientToml = $true }
                    [void][System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
                        $zip, $_.FullName, "overrides/config/$($_.Name)", [System.IO.Compression.CompressionLevel]::Optimal)
                    $packedFiles++
                }
            }
            if (-not $hasClientToml) {
                $defaultClientToml = "[hud]`n`tshow_crosshair_v1 = false`n`tshow_crosshair_with_laser_v1 = false`n"
                $cw = New-Object System.IO.StreamWriter($zip.CreateEntry('overrides/config/provinggrounds-client.toml').Open(), $enc)
                try { $cw.Write($defaultClientToml) } finally { $cw.Dispose() }
                $packedFiles++
            }
            $rpDir = Join-Path $mcDir 'resourcepacks'
            if (Test-Path -LiteralPath $rpDir -PathType Container) {
                Get-ChildItem -LiteralPath $rpDir -Recurse -File -ErrorAction SilentlyContinue |
                    Where-Object { $_.FullName -notmatch '(?i)tacz|lrtactical|connectedglass|doomsday_decoration' } |
                    ForEach-Object {
                        $rel = $_.FullName.Substring($mcDir.Length + 1).Replace('\', '/')
                        [void][System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
                            $zip, $_.FullName, "overrides/$rel", [System.IO.Compression.CompressionLevel]::Optimal)
                        $packedFiles++
                    }
            }
        }
    }
} finally {
    $zip.Dispose()
}
Move-Item -LiteralPath $tmp -Destination $zipPath -Force
Write-Host "  完成客戶端整合包：$zipPath（共 $packedFiles 個檔案，僅含 v$version 獨立模組與原創設定）" -ForegroundColor Green

# 另外打包一份只有本模組 jar 的 zip（給已經建好 MC 26.3 NeoForge 客戶端的玩家直接覆蓋）
$modZip = Join-Path $desktop "provinggrounds-$version.zip"
$modTmp = "$modZip.tmp"
if (Test-Path -LiteralPath $modTmp) { Remove-Item -LiteralPath $modTmp -Force }
$zip = [System.IO.Compression.ZipFile]::Open($modTmp, [System.IO.Compression.ZipArchiveMode]::Create)
try {
    [void][System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $jar, (Split-Path -Leaf $jar),
        [System.IO.Compression.CompressionLevel]::Optimal)
} finally {
    $zip.Dispose()
}
Move-Item -LiteralPath $modTmp -Destination $modZip -Force
Write-Host "  單一模組更新包：$modZip" -ForegroundColor Green

# ── 3b. 自動同步覆蓋本機 Prism Launcher 的 MC 26.3 客戶端 mods 資料夾（嚴禁觸碰 1.20.1） ──
$clientModsDirs = @()
if ($cfg.clientModsDirs -and @($cfg.clientModsDirs).Count -gt 0) {
    $clientModsDirs += @($cfg.clientModsDirs | ForEach-Object { [Environment]::ExpandEnvironmentVariables("$_") })
}
$prismRoot = Join-Path $env:APPDATA 'PrismLauncher\instances'
if (Test-Path -LiteralPath $prismRoot -PathType Container) {
    Get-ChildItem -LiteralPath $prismRoot -Directory -ErrorAction SilentlyContinue | ForEach-Object {
        $instDir = $_.FullName
        if ($instDir -match '(?i)1\.20\.1') { return }
        $isMc26 = $_.Name -match '26\.3'
        $mmcPack = Join-Path $instDir 'mmc-pack.json'
        if (-not $isMc26 -and (Test-Path -LiteralPath $mmcPack -PathType Leaf)) {
            $mmcRaw = Get-Content -LiteralPath $mmcPack -Raw -Encoding UTF8 -ErrorAction SilentlyContinue
            if ($mmcRaw -match '"uid"\s*:\s*"net\.minecraft"' -and $mmcRaw -match '"version"\s*:\s*"26\.3"') {
                $isMc26 = $true
            }
        }
        if ($isMc26) {
            $cMods = Join-Path $instDir 'minecraft\mods'
            if ((Test-Path -LiteralPath (Join-Path $instDir 'minecraft') -PathType Container) -and ($clientModsDirs -notcontains $cMods)) {
                $clientModsDirs += $cMods
            }
        }
    }
}
foreach ($cMods in $clientModsDirs) {
    Assert-SafeTargetPath $cMods 'clientModsDirs'
    try {
        if (-not (Test-Path -LiteralPath $cMods)) { New-Item -ItemType Directory -Force -Path $cMods | Out-Null }
        $cBackup = Join-Path (Split-Path -Parent $cMods) 'mods-backup'
        New-Item -ItemType Directory -Force -Path $cBackup | Out-Null
        Get-ChildItem -LiteralPath $cMods -File -Filter '*.jar' -ErrorAction SilentlyContinue |
            Where-Object { $_.Name -like 'provinggrounds-*.jar' -or $_.Name -like 'proving-grounds-mod*.jar' } |
            ForEach-Object {
                $bakName = if (Test-Path -LiteralPath (Join-Path $cBackup $_.Name)) {
                    "{0}_{1}{2}" -f $_.BaseName, (Get-Date -Format 'yyyyMMddHHmmss'), $_.Extension
                } else { $_.Name }
                Move-Item -LiteralPath $_.FullName -Destination (Join-Path $cBackup $bakName) -Force -ErrorAction Stop
            }
        Limit-Backups $cBackup $BackupKeep
        Copy-Item -LiteralPath $jar -Destination (Join-Path $cMods (Split-Path -Leaf $jar)) -Force -ErrorAction Stop
        Write-Host "  已同步覆蓋 Prism 26.3 客戶端模組：$(Join-Path $cMods (Split-Path -Leaf $jar))" -ForegroundColor Green
    } catch {
        Write-Host "  警告：無法同步覆蓋客戶端模組（若遊戲視窗開啟中會鎖定 jar，請先關閉 Minecraft 再執行）：$cMods — $($_.Exception.Message)" -ForegroundColor Yellow
    }
}

Export-ReleaseNotes $version

if ($SkipServer) {
    Write-Host "[4/4] 已略過伺服器啟動（-SkipServer 模式）。" -ForegroundColor Yellow
    exit 0
}

# ── 4. 啟動 MC 26.3 測試伺服器，即時篩選報錯 ──
$winArgs = Get-ChildItem -LiteralPath (Join-Path $serverDir 'libraries\net\neoforged\neoforge') -Recurse -Filter 'win_args.txt' -ErrorAction SilentlyContinue |
    Select-Object -Last 1
if (-not $winArgs) { Stop-Deploy "在 $serverDir 找不到 NeoForge win_args.txt 啟動參數" }
$rel = $winArgs.FullName.Substring($serverDir.Length + 1).Replace('\', '/')
$logDir = Join-Path $root 'logs'
New-Item -ItemType Directory -Force $logDir | Out-Null
$logFile = Join-Path $logDir 'deploy-server.log'
Write-Host "[4/4] 啟動 MC $mcVersion 測試伺服器（Java: $javaExe；要關閉請輸入 stop 按 Enter）" -ForegroundColor Cyan
Write-Host "  完整日誌：$logFile"
Set-Location $serverDir
$ErrorActionPreference = 'Continue' # java 寫到 stderr 時不要中斷腳本
$writer = New-Object System.IO.StreamWriter($logFile, $false, $enc)
$writer.AutoFlush = $true
$count = 0
try {
    & $javaExe '@user_jvm_args.txt' "@$rel" nogui 2>&1 | ForEach-Object {
        $line = "$_"
        $writer.WriteLine($line)
        $isHarmlessNetty = ($line.Trim() -eq 'System.Management.Automation.RemoteException') -or
            ($line -match 'Appender DebugFile') -or
            ($line -match 'io\.netty\.channel\.(kqueue|epoll)\.Native') -or
            ($line -match 'Only supported on (OSX/BSD|Linux)')
        if ($isHarmlessNetty) {
            return
        }
        if ($line -match '/(ERROR|FATAL)\]|Exception|Caused by|Mixin apply failed|/WARN\] \[mixin.*provinggrounds') {
            $count++
            Write-Host $line -ForegroundColor Red
        } elseif ($line -match 'Done \(') {
            Write-Host $line -ForegroundColor Green
            Write-Host '  伺服器啟動完成，測完輸入 stop 關閉。' -ForegroundColor Green
        }
    }
} finally {
    $writer.Dispose()
}
Write-Host "伺服器已結束，共篩出 $count 行報錯／相關訊息。" -ForegroundColor Cyan
