param(
    [ValidateRange(1,86400)][int]$DurationSeconds = 1860,
    [ValidateRange(1,300)][int]$CycleSeconds = 90,
    [ValidatePattern('^emulator-[0-9]+$')][string]$Device = 'emulator-5554'
)

$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [Text.Encoding]::UTF8

$Pkg = "com.bykite.fieldlens.preview"
$OutDir = Join-Path $PSScriptRoot "../shots/soak-$(Get-Date -Format yyyyMMdd-HHmmss)"
New-Item -ItemType Directory -Path $OutDir | Out-Null

$ReportLog = Join-Path $OutDir "soak_30min_report.log"
$LogcatOut = Join-Path $OutDir "soak_30min_logcat.txt"
$CsvOut    = Join-Path $OutDir "soak_30min_metrics.csv"

"timestamp,elapsed_sec,pid,total_pss_kb,java_heap_kb,native_heap_kb,action" | Set-Content -Path $CsvOut -Encoding UTF8

function Write-Log([string]$Msg) {
    $ts = (Get-Date).ToString("yyyy-MM-dd HH:mm:ss")
    $line = "[$ts] $Msg"
    Write-Host $line
    Add-Content -Path $ReportLog -Value $line -Encoding UTF8
}

function Save-SpatialShot([string]$Name) {
    $path = Join-Path $OutDir $Name
    pico-cli capture screenshot -d $Device --spatial --size 2560x1440 --out $path | Out-Null
    if ($LASTEXITCODE -ne 0 -or !(Test-Path $path) -or (Get-Item $path).Length -eq 0) {
        throw "Could not capture $Name"
    }
}

function Get-AppPid {
    $processId = "$(adb -s $Device shell pidof $Pkg)".Trim()
    if ($LASTEXITCODE -ne 0 -or $processId -notmatch '^\d+$') {
        throw "Cannot verify $Pkg PID on $Device (device disconnected or app stopped)"
    }
    return $processId
}

"" | Set-Content -Path $ReportLog -Encoding UTF8
Write-Log "=== FieldLens 30-Minute Stability Soak Test Starting (target=${DurationSeconds}s) ==="

$apk = Join-Path $PSScriptRoot '../app/build/outputs/apk/debug/app-debug.apk'
$hash = (Get-FileHash $apk -Algorithm SHA256).Hash
$installed = (adb -s $Device shell pm path $Pkg | Select-Object -First 1) -replace '^package:', ''
if (!$installed -or (adb -s $Device shell sha256sum $installed) -notmatch "^$hash\s") {
    throw "Install the current debug APK before running this test."
}
Write-Log "APK SHA256=$hash Device=$Device Output=$OutDir"

# Stream from launch; a final dump only retains the tail of Android's ring buffer.
adb -s $Device shell am force-stop $Pkg
if ($LASTEXITCODE) { throw "Cannot stop $Pkg on $Device" }
Start-Sleep -Seconds 2
$stream = Start-Process adb -ArgumentList "-s $Device logcat -T 1 -s FieldLens:E FieldLens3D:E AndroidRuntime:E ActivityManager:E" -RedirectStandardOutput $LogcatOut -WindowStyle Hidden -PassThru
try {
pico-cli app launch $Pkg -d $Device | Out-Null
if ($LASTEXITCODE) { throw "Cannot launch $Pkg on $Device" }
Start-Sleep -Seconds 8

$InitialPid = Get-AppPid
Write-Log "Launched $Pkg with PID=$InitialPid"
# A running process can still show an empty room during cold ECS initialization.
$deadline = (Get-Date).AddSeconds(35)
do {
    $buttons = (pico-cli interact query -d $Device --package $Pkg --action click --format json | ConvertFrom-Json).data.controls.name
    if ($buttons -contains '复位' -and $buttons -contains '自动演示' -and $buttons -contains '剖面') { break }
    if ((Get-Date) -ge $deadline) { throw "Three startup windows not ready on $Device" }
    Start-Sleep -Seconds 1
} while ($true)
Write-Log "Volume, console and analyzer ready"
$ecsDeadline = (Get-Date).AddSeconds(20)
while ((Get-Date) -lt $ecsDeadline) {
    if ((Test-Path $LogcatOut) -and ((Get-Content $LogcatOut -Encoding UTF8 -ErrorAction SilentlyContinue) -match "\s$InitialPid\s+\d+ E FieldLens3D: 3D Volumetric RF stage initialized")) {
        Start-Sleep -Seconds 2
        break
    }
    Start-Sleep -Milliseconds 500
}
Save-SpatialShot 'soak-00min-start.png'

$Actions = @(
    "0.67 λ",
    "查看最强方向",
    "0.50 λ",
    "切比雪夫  ·  关",
    "自动演示",
    "工作台",
    "锁定参考 A",
    "观察栅瓣",
    "消除栅瓣",
    "抑制旁瓣",
    "恢复 A",
    "清除 A",
    "自动扫描",
    "显示设置",
    "曲面网格",
    "返回调参",
    "8×8 毫米波",
    "^切比雪夫$",
    "自动扫描",
    "宽距线阵",
    "显示设置",
    "结构线框",
    "热力曲面",
    "返回调参",
    "半波偶极子",
    "四单元八木",
    "8元圆阵",
    "4×4 相控阵",
    "汉明",
    "自动扫描",
    "二项式",
    "4×4 相控阵",
    "空间实验"
)
$Expected = @{
    "0.67 λ" = "-32\.35 dB"
    "查看最强方向" = "沿最强方向剖开"
    "0.50 λ" = "达标\s+·"
    "切比雪夫  ·  关" = "主束宽度\s+33\.6°"
    "自动演示" = "停止演示"
    "工作台" = "锁定参考 A"
    "空间实验" = "上半球方向图"
    "锁定参考 A" = "参考 A 已锁定|虚线 A\s+/\s+实线 B"
    "观察栅瓣" = "出现栅瓣"
    "消除栅瓣" = "栅瓣消除"
    "抑制旁瓣" = "相对 A\s+次峰 -\d+\.\d dB\s+Ⅰ 宽 \+\d+\.\d°"
    "恢复 A" = "切比雪夫 → 均匀"
    "清除 A" = "锁定参考 A"
    "自动扫描" = "停止扫描"
    "显示设置" = "仿真更新 #"
    "返回调参" = "幅度窗"
    "二项式" = "^自动扫描$"
    "8×8 毫米波" = "28\.00 GHz · 64 阵元"
    "宽距线阵" = "5\.80 GHz · 4 阵元"
    "半波偶极子" = "2\.40 GHz · 1 阵元"
    "四单元八木" = "0\.433 GHz · 4 阵元"
    "8元圆阵" = "3\.50 GHz · 8 阵元"
    "4×4 相控阵" = "5\.80 GHz · 16 阵元"
}

$StartTime = Get-Date
$Cycle = 0
$Shot15Taken = $false
$Failed = $false

while ($true) {
    $Elapsed = [int]((Get-Date) - $StartTime).TotalSeconds
    $CurrentPid = Get-AppPid
    if ($stream.HasExited) { throw "Logcat stream stopped at ${Elapsed}s" }
    if ($CurrentPid -ne $InitialPid) {
        Write-Log "FAIL at ${Elapsed}s: PID changed from $InitialPid to $CurrentPid (SILENT RESTART)!"
        $Failed = $true
        break
    }

    # Sample memory via dumpsys meminfo
    $memText = adb -s $Device shell dumpsys meminfo $Pkg
    $pssKb = 0; $javaKb = 0; $nativeKb = 0
    foreach ($ln in $memText) {
        if ($ln -match "TOTAL PSS:\s+(\d+)") { $pssKb = [int]$Matches[1] }
        elseif ($ln -match "TOTAL\s+(\d+)\s+") { if ($pssKb -eq 0) { $pssKb = [int]$Matches[1] } }
        if ($ln -match "Java Heap:\s+(\d+)") { $javaKb = [int]$Matches[1] }
        if ($ln -match "Native Heap:\s+(\d+)") { $nativeKb = [int]$Matches[1] }
    }

    if (!$pssKb) { throw "Missing PSS at ${Elapsed}s" }
    $targetPattern = $Actions[$Cycle % $Actions.Count]
    $actionLabel = "none"
    try {
        $raw = pico-cli interact query -d $Device --package $Pkg --action click --format json
        $parsed = $raw | ConvertFrom-Json
        # Keep input on the console when the same action is also on the volume toolbar.
        $console = $parsed.data.controls | Where-Object { $_.name -in '4×4 相控阵','0.67 λ' } | Select-Object -First 1
        $nodeObj = $parsed.data.controls | Where-Object { $_.window -eq $console.window -and ($_.name -replace '\s+',' ') -match ($targetPattern -replace '\s+',' ') } | Select-Object -First 1
        if (!$nodeObj) { throw "Control not found: $targetPattern" }
        $click = pico-cli interact perform -d $Device --package $Pkg --node $nodeObj.node --action-id 16 --format json | ConvertFrom-Json
        if (!$click.data.performed) { throw "Click failed: $targetPattern" }
        $actionLabel = $targetPattern
        if ($Expected.ContainsKey($targetPattern)) {
            Start-Sleep -Milliseconds 500
            $after = (pico-cli interact query -d $Device --package $Pkg --format json | ConvertFrom-Json).data
            $names = @($after.controls.name) + @($after.content.name)
            $match = $names -match $Expected[$targetPattern] | Select-Object -First 1
            if (!$match) { throw "Expected after ${targetPattern}: $($Expected[$targetPattern])" }
            Write-Log "Verified $targetPattern => $match"
            if ($targetPattern -eq '抑制旁瓣' -and $Cycle -lt $Actions.Count) {
                Save-SpatialShot 'soak-reference-overlay.png'
            }
        }
    } catch {
        Write-Log "FAIL at ${Elapsed}s: $($_.Exception.Message)"
        $Failed = $true
        break
    }

    $tsIso = (Get-Date).ToString("yyyy-MM-ddTHH:mm:ss")
    "$tsIso,$Elapsed,$CurrentPid,$pssKb,$javaKb,$nativeKb,$actionLabel" | Add-Content -Path $CsvOut -Encoding UTF8
    Write-Log ("Cycle #{0} elapsed={1}s pid={2} PSS={3}MB Java={4}MB Native={5}MB action={6}" -f $Cycle, $Elapsed, $CurrentPid, [math]::Round($pssKb/1024,1), [math]::Round($javaKb/1024,1), [math]::Round($nativeKb/1024,1), $actionLabel)

    if (-not $Shot15Taken -and $Elapsed -ge 900) {
        $Shot15Taken = $true
        Save-SpatialShot 'soak-15min-mid.png'
        Write-Log "Captured 15-minute midpoint screenshot"
    }

    if ($Elapsed -ge $DurationSeconds) {
        break
    }

    $Cycle++
    Start-Sleep -Seconds $CycleSeconds
}

# Capture final screenshot and full filtered logcat
Save-SpatialShot 'soak-30min-end.png'
$FinalPid = Get-AppPid
if ($stream.HasExited) { throw "Logcat ended before the final capture" }
} finally {
    if (!$stream.HasExited) { $stream.Kill() }
    $stream.WaitForExit()
}
$logDump = Get-Content $LogcatOut -Encoding UTF8

$fatalHits = ($logDump | Select-String -Pattern "FATAL EXCEPTION|ANR in com\.bykite\.fieldlens|Error updating RfVolumeStage|FATAL initializing|Error during VolumeSceneHolder|Window navigation failed").Count
$heartbeats = ($logDump | Select-String -Pattern "\s$InitialPid\s+\d+ E FieldLens: HEARTBEAT").Count
$finalElapsed = [int]((Get-Date) - $StartTime).TotalSeconds

Write-Log "=== SOAK SUMMARY ==="
Write-Log "Elapsed=${finalElapsed}s InitialPID=$InitialPid FinalPID=$FinalPid Heartbeats=$heartbeats FatalOrErrorHits=$fatalHits"

if ($Failed -or $fatalHits -gt 0 -or $InitialPid -ne $FinalPid -or $finalElapsed -lt $DurationSeconds -or
    $heartbeats -lt [math]::Floor($DurationSeconds / 60) -or
    !($logDump -match "\s$InitialPid\s+\d+ E FieldLens3D: 3D Volumetric RF stage initialized")) {
    Write-Log "SOAK RESULT: FAIL"
    exit 1
} elseif ($DurationSeconds -lt 1800) {
    Write-Log "SMOKE RESULT: PASS (short run only)"
} else {
    Write-Log "SOAK RESULT: PASS (Continuous >= 30 min, 0 crashes, 0 ANR, 0 3D update errors)"
    exit 0
}
