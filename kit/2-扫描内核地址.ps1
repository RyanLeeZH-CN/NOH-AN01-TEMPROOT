# 第 2 步（研究用）：扫描内核虚拟地址的“页表层级”，为 KASLR 定位找线索（只读、无副作用）
param([string]$Serial = "")

$ErrorActionPreference = "Stop"
$kit = Split-Path -Parent $MyInvocation.MyCommand.Path
$bin = Join-Path $kit "probe\stage1_scan3"
$outDir = Join-Path $kit "报告"
if (-not (Test-Path $outDir)) { New-Item -ItemType Directory -Path $outDir | Out-Null }
function Say($t, $c = "White") { Write-Host $t -ForegroundColor $c }

$adb = (Get-Command adb -ErrorAction SilentlyContinue).Source
if (-not $adb) { foreach ($p in @("C:\Windows\system32\adb.exe", "$kit\adb.exe")) { if (Test-Path $p) { $adb = $p; break } } }
if (-not $adb) { Say "找不到 adb。" "Red"; exit 1 }

$devs = @(& $adb devices | Select-Object -Skip 1 | Where-Object { $_ -match "\sdevice$" })
if ($devs.Count -eq 0) { Say "没有发现手机，请插好数据线并允许 USB 调试。" "Red"; exit 1 }
if ($Serial -eq "") { $Serial = ($devs[0] -split "\s+")[0] }
Say ("设备: " + $Serial) Green

Say "正在扫描内核地址空间（约 10 秒，只做读取式的计时探测，不会改手机）..." Cyan
& $adb -s $Serial push $bin /data/local/tmp/s1s3 | Out-Null
& $adb -s $Serial shell "chmod 755 /data/local/tmp/s1s3; /data/local/tmp/s1s3 0xffffff8000000000 0xffffffc000000000 512" | Out-Null

$stamp = Get-Date -Format "yyyyMMdd_HHmmss"
$dst = Join-Path $outDir ("地址扫描_" + $stamp + ".txt")
& $adb -s $Serial pull /data/local/tmp/s1s3.txt $dst | Out-Null
if (-not (Test-Path $dst)) { Say "没取到扫描结果，请确认手机亮屏并重试。" "Red"; exit 1 }

$rows = Get-Content $dst | ForEach-Object { $p = $_ -split " "; [pscustomobject]@{ A = [Convert]::ToUInt64($p[0], 16); T = [int]$p[1] } }
$min = ($rows | Measure-Object T -Minimum).Minimum
$max = ($rows | Measure-Object T -Maximum).Maximum
$avg = [math]::Round((($rows | Measure-Object T -Average).Average), 1)
Say ("扫描完成: 共 " + $rows.Count + " 个地址槽 (2MB 步长), 耗时值 min=" + $min + " avg=" + $avg + " max=" + $max) Cyan
Say ""
Say "各耗时值出现次数 (耗时越大 = 页表层级越深):" Gray
$rows | Group-Object T | Sort-Object { [int]$_.Name } | ForEach-Object { Say ("  " + $_.Name + " : " + $_.Count) Gray }
Say ""
Say ("结果文件: " + $dst) Yellow
Say "把这个文件发回给我即可。" Yellow
