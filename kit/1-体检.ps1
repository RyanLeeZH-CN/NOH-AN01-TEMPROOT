# 第 1 步：体检（只读，不会改动手机、不会重启、不会丢数据）
# 用法：手机用数据线连电脑 -> 打开“USB 调试”并允许本电脑调试 -> 双击本文件，或在 PowerShell 里运行它
param([string]$Serial = "")

$ErrorActionPreference = "Stop"
$kit  = Split-Path -Parent $MyInvocation.MyCommand.Path
$bin  = Join-Path $kit "probe\probe"
$outDir = Join-Path $kit "报告"
if (-not (Test-Path $outDir)) { New-Item -ItemType Directory -Path $outDir | Out-Null }

function Say($t, $c = "White") { Write-Host $t -ForegroundColor $c }

# ---- 找 adb ----
$adb = (Get-Command adb -ErrorAction SilentlyContinue).Source
if (-not $adb) { foreach ($p in @("C:\Windows\system32\adb.exe", "$kit\adb.exe")) { if (Test-Path $p) { $adb = $p; break } } }
if (-not $adb) { Say "找不到 adb。请先安装 Android platform-tools 或把 adb.exe 放到本文件夹。" "Red"; exit 1 }

# ---- 找手机 ----
Say "正在查找手机..." Cyan
$devs = @(& $adb devices | Select-Object -Skip 1 | Where-Object { $_ -match "\sdevice$" })
if ($devs.Count -eq 0) {
  Say "没有发现手机。请检查：" "Red"
  Say "  1) 数据线是否插好（不是只能充电的线）" "Red"
  Say "  2) 手机是否已打开“开发者选项 -> USB 调试”" "Red"
  Say "  3) 手机上是否弹出了“允许 USB 调试”的对话框，需要点“允许”" "Red"
  exit 1
}
if ($Serial -eq "") { $Serial = ($devs[0] -split "\s+")[0] }
Say ("发现设备: " + $Serial) Green

# ---- 推送并运行 ----
Say "正在把体检程序送到手机并运行（约 3 秒）..." Cyan
& $adb -s $Serial push $bin /data/local/tmp/noh_an01_probe | Out-Null
& $adb -s $Serial shell "chmod 755 /data/local/tmp/noh_an01_probe; /data/local/tmp/noh_an01_probe >/dev/null 2>&1" | Out-Null

# ---- 取回报告 ----
$stamp = Get-Date -Format "yyyyMMdd_HHmmss"
$dst = Join-Path $outDir ("体检报告_" + $stamp + ".txt")
& $adb -s $Serial pull /data/local/tmp/noh_an01_probe_report.txt $dst | Out-Null
if (-not (Test-Path $dst)) { Say "没有取到报告，可能手机拒绝了运行。请把上面的红字截图发回。" "Red"; exit 1 }

$lines = Get-Content -Path $dst -Encoding UTF8
Say ""
Say "================= 体检结果 =================" Cyan
$lines | Where-Object { $_ -match "^\[PASS\]|^\[FAIL\]|^\[WARN\]|^>>>>|^\[info\] (perf_event|SELinux 域|内核|perf_|ASHMEM)" } | ForEach-Object {
  if ($_ -match "^\[PASS\]") { Say $_ Green }
  elseif ($_ -match "^\[FAIL\]") { Say $_ Red }
  elseif ($_ -match "^\[WARN\]") { Say $_ Yellow }
  else { Say $_ Gray }
}
$sum = $lines | Where-Object { $_ -match "^================ 汇总" }
Say ""
if ($sum) { Say $sum Cyan }
Say ("完整报告已保存到: " + $dst) Yellow
Say ""
Say "下一步：把上面这个 体检报告_*.txt 文件发回给我即可。" Yellow
