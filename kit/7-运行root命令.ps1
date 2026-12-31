# 第 7 步：以 root 身份执行一条命令（需要先成功运行过 6-阶段6-临时root.ps1）
# 用法：双击本文件 -> 按提示输入要执行的命令；或命令行：
#       powershell -File 7-运行root命令.ps1 -Command "id"
param([string]$Serial = "", [string]$Command = "")

$ErrorActionPreference = "Continue"
$kit  = Split-Path -Parent $MyInvocation.MyCommand.Path
$suBin = Join-Path $kit "probe\nohsu"

function Say($t, $c = "White") { Write-Host $t -ForegroundColor $c }

$adb = (Get-Command adb -ErrorAction SilentlyContinue).Source
if (-not $adb) { foreach ($p in @("C:\Windows\system32\adb.exe", "$kit\adb.exe")) { if (Test-Path $p) { $adb = $p; break } } }
if (-not $adb) { Say "找不到 adb。" "Red"; exit 1 }

$devs = @()
try { $devs = @(& $adb devices 2>$null | Select-Object -Skip 1 | Where-Object { $_ -match "\sdevice$" }) } catch { }
if ($devs.Count -eq 0) { Say "没有发现手机（请解锁并确认 USB 调试已允许本电脑）。" "Red"; exit 1 }
if ($Serial -eq "") { $Serial = ($devs[0] -split "\s+")[0] }

if ($Command -eq "") {
  Say "请输入要执行的 root 命令（例如：id    或：ls -l /data    或：cat /proc/sys/kernel/modprobe）" Cyan
  Write-Host -NoNewline "> " -ForegroundColor Cyan
  $Command = Read-Host
  if ([string]::IsNullOrWhiteSpace($Command)) { Say "没有输入命令，已退出。" Yellow; exit 0 }
}

if (-not (Test-Path $suBin)) { Say "找不到 $suBin。" "Red"; exit 1 }
& $adb -s $Serial push $suBin /data/local/tmp/nohsu | Out-Null
& $adb -s $Serial shell "chmod 755 /data/local/tmp/nohsu" | Out-Null

$tmpCmd = Join-Path $env:TEMP ("noh_cmd_" + (Get-Date -Format "yyyyMMdd_HHmmss") + ".txt")
[IO.File]::WriteAllText($tmpCmd, $Command, (New-Object System.Text.UTF8Encoding($false)))
& $adb -s $Serial push $tmpCmd /data/local/tmp/.nohcmd | Out-Null
Remove-Item -Force $tmpCmd -ErrorAction SilentlyContinue

$out = ""
try { $out = (& $adb -s $Serial shell "/data/local/tmp/nohsu < /data/local/tmp/.nohcmd" 2>&1 | Out-String) } catch { $out = "" }
if ($out -match "cannot connect") {
  Say "连接不到 root 命令服务：请先双击运行 6-阶段6-临时root.ps1 并等它 PASS（root 进程需保持存活）。" Red
  Say $out Gray
  exit 1
}
Say "---------------- root 输出 ----------------" Cyan
$out -split "`r?`n" | ForEach-Object { Write-Host $_ }
Say "------------------------------------------" Cyan
$rc = $LASTEXITCODE
Say ("（命令退出码: " + $rc + "）") Gray
exit $rc
