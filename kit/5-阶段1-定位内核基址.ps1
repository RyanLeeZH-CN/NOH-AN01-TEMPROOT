# 第 1 步（已打通）：定位本次开机的内核 KASLR 基址（只读，不改手机数据、不需要重启）
# 作用：打开内核 tracefs 的 sched_blocked_reason 事件 0.5 秒，读取 per-CPU raw trace 里的
#       内核代码地址（caller=xxx），与文本 trace 的「符号名+偏移」配对，算出本次开机的 KASLR slide。
# 用法：手机用数据线连电脑 -> 打开“USB 调试”并允许本电脑调试 -> 双击本文件
param([string]$Serial = "")

$ErrorActionPreference = "Stop"
$kit  = Split-Path -Parent $MyInvocation.MyCommand.Path
$bin  = Join-Path $kit "probe\stage1_slide"
$outDir = Join-Path $kit "报告"
if (-not (Test-Path $outDir)) { New-Item -ItemType Directory -Path $outDir | Out-Null }

function Say($t, $c = "White") { Write-Host $t -ForegroundColor $c }

$adb = (Get-Command adb -ErrorAction SilentlyContinue).Source
if (-not $adb) { foreach ($p in @("C:\Windows\system32\adb.exe", "$kit\adb.exe")) { if (Test-Path $p) { $adb = $p; break } } }
if (-not $adb) { Say "找不到 adb。请先安装 Android platform-tools 或把 adb.exe 放到本文件夹。" "Red"; exit 1 }

Say "正在查找手机..." Cyan
$devs = @(& $adb devices | Select-Object -Skip 1 | Where-Object { $_ -match "\sdevice$" })
if ($devs.Count -eq 0) {
  Say "没有发现手机。请解锁手机屏幕；检查数据线/USB口；确认 设置->开发者选项->USB调试 已打开并已允许本电脑。" "Red"
  exit 1
}
if ($Serial -eq "") { $Serial = ($devs[0] -split "\s+")[0] }
Say ("发现设备: " + $Serial) Green

Say "正在推送第 1 步程序..." Cyan
& $adb -s $Serial push $bin /data/local/tmp/noh_stage1_slide | Out-Null
& $adb -s $Serial shell "chmod 755 /data/local/tmp/noh_stage1_slide" | Out-Null

Say "正在采集内核地址（约 1 秒）..." Cyan
& $adb -s $Serial shell "/data/local/tmp/noh_stage1_slide 0.5 3 >/data/local/tmp/noh_stage1_report.txt 2>&1" | Out-Null

$stamp = Get-Date -Format "yyyyMMdd_HHmmss"
$dst = Join-Path $outDir ("阶段1_KASLR_" + $stamp + ".txt")
& $adb -s $Serial pull /data/local/tmp/noh_stage1_report.txt $dst | Out-Null
if (-not (Test-Path $dst)) { Say "没有取到结果文件，请把手机屏幕上的报错截图发回。" "Red"; exit 1 }

$lines = Get-Content -Path $dst -Encoding UTF8
Say ""
Say "================= 第 1 步结果 ==================" Cyan
$lines | Where-Object { $_ -match "^\[\+\]|^\[-\]|^\[\*\] (round|matched|slide)" } | ForEach-Object {
  if ($_ -match "^\[\+\]") { Say $_ Green }
  elseif ($_ -match "^\[-\]") { Say $_ Red }
  else { Say $_ Gray }
}
$ok = $lines | Where-Object { $_ -match "^\[\+\] slide=" }
Say ""
if ($ok) {
  $m = ($ok | Select-Object -Last 1)
  Say "结果: PASS（已算出本次开机的内核基址）" Green
  Say ("  " + $m) Gray
  Say "请把下面这个 txt 文件发回给我：$dst" Yellow
} else {
  Say "结果: FAIL（没有拿到内核基址，请把下面的 txt 发回给我分析）" Red
  Say "结果文件：$dst" Yellow
}
