param(
    [int]$DurationSeconds = 1860,
    [int]$CycleSeconds = 90
)

$ErrorActionPreference = 'Continue'
$env:PICO_HOME = "D:\myAPP\PicoHome"
$env:PICO_CLI_REGION = "cn"

$Pkg = "com.bykite.fieldlens"
$OutDir = "D:\myStudy\AndroidProjects\pico-space-2026\FieldLens\soak_evidence"
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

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

"" | Set-Content -Path $ReportLog -Encoding UTF8
Write-Log "=== FieldLens 30-Minute Stability Soak Test Starting (target=${DurationSeconds}s) ==="

# Ensure clean start with fresh PID and logcat
adb logcat -c
adb shell am force-stop $Pkg
Start-Sleep -Seconds 2
pico-cli app launch $Pkg | Out-Null
Start-Sleep -Seconds 8

$InitialPid = (adb shell pidof $Pkg).Trim()
if (-not $InitialPid) {
    Write-Log "FAIL: Could not find running PID for $Pkg after launch!"
    exit 1
}
Write-Log "Launched $Pkg with PID=$InitialPid"
pico-cli capture screenshot --spatial --size 1920x1080 --replace --out (Join-Path $OutDir "soak-00min-start.png") | Out-Null

$Actions = @(
    "开启自动波束扫描",
    "实体\+网格",
    "8×8 毫米波",
    "切比雪夫",
    "开启自动波束扫描",
    "栅瓣干涉阵",
    "全息线框",
    "热力实体",
    "半波偶极子",
    "四单元八木",
    "8元圆阵",
    "4×4 相控阵",
    "汉明",
    "开启自动波束扫描"
)

$StartTime = Get-Date
$Cycle = 0
$Shot15Taken = $false
$Failed = $false

while ($true) {
    $Elapsed = [int]((Get-Date) - $StartTime).TotalSeconds
    $CurrentPid = (adb shell pidof $Pkg).Trim()
    if (-not $CurrentPid) {
        Write-Log "FAIL at ${Elapsed}s: Process $Pkg disappeared (CRASH)!"
        $Failed = $true
        break
    }
    if ($CurrentPid -ne $InitialPid) {
        Write-Log "FAIL at ${Elapsed}s: PID changed from $InitialPid to $CurrentPid (SILENT RESTART)!"
        $Failed = $true
        break
    }

    # Sample memory via dumpsys meminfo
    $memText = adb shell dumpsys meminfo $Pkg
    $pssKb = 0; $javaKb = 0; $nativeKb = 0
    foreach ($ln in $memText) {
        if ($ln -match "TOTAL PSS:\s+(\d+)") { $pssKb = [int]$Matches[1] }
        elseif ($ln -match "TOTAL\s+(\d+)\s+") { if ($pssKb -eq 0) { $pssKb = [int]$Matches[1] } }
        if ($ln -match "Java Heap:\s+(\d+)") { $javaKb = [int]$Matches[1] }
        if ($ln -match "Native Heap:\s+(\d+)") { $nativeKb = [int]$Matches[1] }
    }

    # Execute scheduled interactive UI click
    $targetPattern = $Actions[$Cycle % $Actions.Count]
    $actionLabel = "none"
    try {
        $raw = pico-cli interact query --package $Pkg --format json 2>$null
        if ($raw) {
            $parsed = $raw | ConvertFrom-Json
            $nodeObj = $parsed.data.controls | Where-Object { $_.name -match $targetPattern } | Select-Object -First 1
            if ($nodeObj) {
                pico-cli interact perform --package $Pkg --node $nodeObj.node --action-id 16 --format json 2>$null | Out-Null
                $actionLabel = $targetPattern
            }
        }
    } catch {
        Write-Log "WARN at ${Elapsed}s: interact cycle warning: $($_.Exception.Message)"
    }

    $tsIso = (Get-Date).ToString("yyyy-MM-ddTHH:mm:ss")
    "$tsIso,$Elapsed,$CurrentPid,$pssKb,$javaKb,$nativeKb,$actionLabel" | Add-Content -Path $CsvOut -Encoding UTF8
    Write-Log ("Cycle #{0} elapsed={1}s pid={2} PSS={3}MB Java={4}MB Native={5}MB action={6}" -f $Cycle, $Elapsed, $CurrentPid, [math]::Round($pssKb/1024,1), [math]::Round($javaKb/1024,1), [math]::Round($nativeKb/1024,1), $actionLabel)

    if (-not $Shot15Taken -and $Elapsed -ge 900) {
        $Shot15Taken = $true
        pico-cli capture screenshot --spatial --size 1920x1080 --replace --out (Join-Path $OutDir "soak-15min-mid.png") | Out-Null
        Write-Log "Captured 15-minute midpoint screenshot"
    }

    if ($Elapsed -ge $DurationSeconds) {
        break
    }

    $Cycle++
    Start-Sleep -Seconds $CycleSeconds
}

# Capture final screenshot and full filtered logcat
pico-cli capture screenshot --spatial --size 1920x1080 --replace --out (Join-Path $OutDir "soak-30min-end.png") | Out-Null
$logDump = adb logcat -d -s FieldLens:E FieldLens3D:E AndroidRuntime:E ActivityManager:E
$logDump | Set-Content -Path $LogcatOut -Encoding UTF8

$fatalHits = ($logDump | Select-String -Pattern "FATAL EXCEPTION|ANR in com\.bykite\.fieldlens|Error updating RfVolumeStage|FATAL initializing").Count
$heartbeats = ($logDump | Select-String -Pattern "HEARTBEAT").Count
$finalElapsed = [int]((Get-Date) - $StartTime).TotalSeconds

Write-Log "=== SOAK SUMMARY ==="
Write-Log "Elapsed=${finalElapsed}s InitialPID=$InitialPid FinalPID=$((adb shell pidof $Pkg).Trim()) Heartbeats=$heartbeats FatalOrErrorHits=$fatalHits"

if ($Failed -or $fatalHits -gt 0 -or $finalElapsed -lt 1800) {
    Write-Log "SOAK RESULT: FAIL"
    exit 1
} else {
    Write-Log "SOAK RESULT: PASS (Continuous >= 30 min, 0 crashes, 0 ANR, 0 3D update errors)"
    exit 0
}
