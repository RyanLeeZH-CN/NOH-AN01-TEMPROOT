# 第 8 步：KernelSU 模式（NOH 源码编译的 kernelsu_noh.ko LKM）
# 方案：用 Code_Opensource 内核源码编译出匹配 NOH-AN01 结构体的 KernelSU 兼容模块，
#       在 stage5 拿到 configfs 内核读写后：会话密钥环挂我们的签名证书 ->
#       临时替换 builtin_trusted_keys -> init_module 加载已签名模块 -> 立即还原；
#       随后部署 /data/adb/{su,ksu/bin/{su,ksud}}、安装 KernelSU 管理器并验证。
# 说明：本脚本与 6-阶段6-临时root.ps1（Magisk 方案）互不破坏；KernelSU 模式仅在本次开机启用，
#       重启恢复原状。成功后后台利用进程仍需保持存活（不要 kill）。
# 用法：手机连电脑 -> 打开 USB 调试并允许本电脑 -> 双击本文件。
#       若本次开机已运行过旧会话，脚本会自动重启手机等 60-90 秒后再继续（-NoReboot 可禁止）。
param([string]$Serial = "", [switch]$NoReboot)

$ErrorActionPreference = "Continue"
$kit      = Split-Path -Parent $MyInvocation.MyCommand.Path
$outDir   = Join-Path $kit "报告"
if (-not (Test-Path $outDir)) { New-Item -ItemType Directory -Path $outDir | Out-Null }

$stage5   = Join-Path $kit "probe\stage5"
$nohsu    = Join-Path $kit "probe\nohsu"
$ksuDir   = Join-Path $kit "ksu"
$ko       = Join-Path $ksuDir "kernelsu_noh.ko"
$cert     = Join-Path $ksuDir "ksu_noh_cert.der"
$ksuTest  = Join-Path $ksuDir "ksu_test"
$ksuSu    = Join-Path $ksuDir "su"
$ksud     = Join-Path $ksuDir "ksud"
$apk      = Join-Path $ksuDir "KernelSU_manager.apk"
$deploySh = Join-Path $ksuDir "noh_ksu_deploy.sh"
$verifySh = Join-Path $ksuDir "noh_ksu_verify.sh"
$modSh    = Join-Path $ksuDir "noh_ksu_modules.sh"

function Say($t, $c = "White") { Write-Host $t -ForegroundColor $c }

$adb = (Get-Command adb -ErrorAction SilentlyContinue).Source
if (-not $adb) { foreach ($p in @("C:\Windows\system32\adb.exe", "$kit\adb.exe")) { if (Test-Path $p) { $adb = $p; break } } }
if (-not $adb) { Say "找不到 adb。请先安装 Android platform-tools 或把 adb.exe 放到本文件夹。" "Red"; exit 1 }

foreach ($f in @($stage5, $nohsu, $ko, $cert, $ksuTest, $ksuSu, $ksud, $apk, $deploySh, $verifySh, $modSh)) {
  if (-not (Test-Path $f)) { Say ("找不到文件: " + $f) "Red"; exit 1 }
}

function Get-Devices {
  try { return @(& $adb devices 2>$null | Select-Object -Skip 1 | Where-Object { $_ -match "\sdevice$" }) } catch { return @() }
}
function Wait-BootReady([int]$maxLoops = 60) {
  for ($w = 0; $w -lt $maxLoops; $w++) {
    try { $bc = (& $adb -s $Serial shell "getprop sys.boot_completed" 2>$null | Out-String).Trim() } catch { $bc = "" }
    try { $up = (& $adb -s $Serial shell "cut -d' ' -f1 /proc/uptime" 2>$null | Out-String).Trim() } catch { $up = "" }
    $upv = 0.0; [void][double]::TryParse($up, [ref]$upv)
    if ($bc -eq "1" -and $upv -ge 60) { return $true }
    if (($w % 5) -eq 0) { Say ("  等待系统稳定（boot_completed=" + $bc + " uptime=" + $up + "）...") "DarkGray" }
    Start-Sleep -Seconds 3
  }
  return $false
}

Say "正在查找手机（若刚重启，请等它 40-60 秒恢复）..." "Cyan"
$devs = @(Get-Devices)
if ($devs.Count -eq 0) {
  for ($w = 0; $w -lt 20; $w++) {
    Start-Sleep -Seconds 3
    $devs = @(Get-Devices)
    if ($devs.Count -gt 0) { break }
    Write-Host ("  等待设备上线... " + ($w + 1) + "/20") -ForegroundColor DarkGray
  }
}
if ($devs.Count -eq 0) {
  Say "没有发现手机。请解锁手机屏幕；检查数据线/USB口；确认 设置->开发者选项->USB调试 已打开并已允许本电脑。" "Red"
  exit 1
}
if ($Serial -eq "") { $Serial = ($devs[0] -split "\s+")[0] }
Say ("发现设备: " + $Serial) "Green"
if (-not (Wait-BootReady 60)) { Say "等待开机完成/开机 60 秒超时，请解锁手机后再试。" "Red"; exit 1 }

# 是否本 boot 已加载模块
$modNow = ""
try { $modNow = (& $adb -s $Serial shell "cat /proc/modules 2>/dev/null | grep kernelsu_noh" 2>$null | Out-String).Trim() } catch { $modNow = "" }
$alreadyLoaded = ($modNow -match "kernelsu_noh")
if ($alreadyLoaded) {
  Say "检测到本开机已加载 kernelsu_noh 模块，跳过利用链，直接进入部署/验证。" "Green"
} else {
  # 本次开机是否已有 root 会话（stage5 存活）→ 无法重复加载，需重启
  $stale = ""
  try { $stale = (& $adb -s $Serial shell "pidof stage5" 2>$null | Out-String).Trim() } catch { $stale = "" }
  if ($stale -ne "") {
    if ($NoReboot) {
      Say "检测到当前开机已有 stage5 会话且未加载 KernelSU；同一开机不能重跑利用链，请手动重启手机后再试（或去掉 -NoReboot）。" "Yellow"
      exit 1
    }
    Say "检测到当前开机已有旧 root 会话（未加载 KernelSU）。将自动重启手机获得干净启动..." "Yellow"
    try { & $adb -s $Serial reboot | Out-Null } catch { }
    Start-Sleep -Seconds 5
    for ($w = 0; $w -lt 20; $w++) { if (@(Get-Devices).Count -eq 0) { break }; Start-Sleep -Seconds 2 }
    Say "等待手机重启上线（约 40-90 秒）..." "Cyan"
    $back = $false
    for ($w = 0; $w -lt 60; $w++) {
      Start-Sleep -Seconds 3
      if (@(Get-Devices).Count -gt 0) { $back = $true; break }
      if (($w % 5) -eq 0) { Write-Host ("  等待上线... " + ($w + 1) + "/60") -ForegroundColor DarkGray }
    }
    if (-not $back) { Say "重启后设备未上线，请手动检查手机后再双击本脚本。" "Red"; exit 2 }
    if (-not (Wait-BootReady 80)) { Say "开机完成等待超时，请解锁手机后再试。" "Red"; exit 2 }
  }

  Say "正在推送内核模块与相关工具..." "Cyan"
  & $adb -s $Serial push $stage5   /data/local/tmp/stage5   | Out-Null
  & $adb -s $Serial push $nohsu    /data/local/tmp/nohsu    | Out-Null
  & $adb -s $Serial push $ko       /data/local/tmp/kernelsu_noh.ko | Out-Null
  & $adb -s $Serial push $cert     /data/local/tmp/kernelsu_noh_cert.der | Out-Null
  & $adb -s $Serial push $ksuTest  /data/local/tmp/ksu_test | Out-Null
  & $adb -s $Serial push $ksuSu    /data/local/tmp/ksu_su   | Out-Null
  & $adb -s $Serial push $ksud     /data/local/tmp/ksud_bin | Out-Null
  & $adb -s $Serial push $deploySh /data/local/tmp/noh_ksu_deploy.sh | Out-Null
  & $adb -s $Serial push $verifySh /data/local/tmp/noh_ksu_verify.sh | Out-Null
  & $adb -s $Serial shell "chmod 755 /data/local/tmp/stage5 /data/local/tmp/nohsu /data/local/tmp/ksu_test /data/local/tmp/ksu_su /data/local/tmp/ksud_bin; chmod 644 /data/local/tmp/kernelsu_noh.ko /data/local/tmp/kernelsu_noh_cert.der /data/local/tmp/noh_ksu_deploy.sh /data/local/tmp/noh_ksu_verify.sh; rm -f /data/local/tmp/stage34.log /data/local/tmp/stage5_stdout.txt /data/local/tmp/noh_root.sock 2>/dev/null" | Out-Null

  Say "正在运行利用链并加载 KernelSU 模块（约 15-45 秒）..." "Cyan"
  $launch = "cd /data/local/tmp; NOH_KSU=1 setsid ./stage5 > stage5_stdout.txt 2>&1 < /dev/null &"
  try { & $adb -s $Serial shell $launch | Out-Null } catch { }

  $ready = $false; $ksuOk = $false; $ksuFail = $false; $lost = 0
  $tail = ""
  for ($i = 0; $i -lt 90; $i++) {
    Start-Sleep -Seconds 2
    try { $tail = (& $adb -s $Serial shell "tail -n 140 /data/local/tmp/stage34.log 2>/dev/null" 2>$null | Out-String) } catch { $tail = "" }
    if ([string]::IsNullOrWhiteSpace($tail)) {
      $lost++
      if ($lost -ge 4) {
        if (@(Get-Devices).Count -eq 0) {
          Say ""; Say "设备掉线了（多半是触发阶段遇到竞态导致自动重启）。" "Yellow"
          Say "请等手机重启完成（约 40-60 秒）、屏幕解锁后，再双击本脚本重试。" "Yellow"
          exit 2
        }
      }
      continue
    }
    $lost = 0
    if ($tail -match "NOH_KSU_LOADED") { $ksuOk = $true }
    if ($tail -match "NOH_KSU_LOAD_FAIL") { $ksuFail = $true }
    if ($tail -match "NOH_ROOT_READY") { $ready = $true }
    if ($ready) { break }
    if ($tail -match "stage5 FAIL|KASLR slide leak failed|prepare_kernel_page failed") { break }
  }
  if (-not $ready) {
    Say "利用链未完成（没有看到 NOH_ROOT_READY）。" "Red"
    if ($tail.Trim() -ne "") { $tail -split "`r?`n" | Select-Object -Last 15 | ForEach-Object { Say ("  " + $_) "Gray" } }
    Say "若手机刚重启，等 40-60 秒后再双击本脚本；否则请把日志发回分析。" "Yellow"
    exit 1
  }
  if (-not $ksuOk) {
    Say "root 已拿到，但 KernelSU 模块加载失败（NOH_KSU_LOAD_FAIL）。" "Red"
    if ($tail.Trim() -ne "") { $tail -split "`r?`n" | Where-Object { $_ -match "ksu:|NOH_KSU" } | Select-Object -Last 25 | ForEach-Object { Say ("  " + $_) "Gray" } }
    exit 1
  }
}

$stamp = Get-Date -Format "yyyyMMdd_HHmmss"
Say ""; Say "KernelSU 模块已加载，开始部署 /data/adb 与验证..." "Cyan"

# 推送模块激活脚本（每次开机 root 后自动重新激活 /data/adb/modules 里的 KernelSU 模块）
& $adb -s $Serial push $modSh /data/local/tmp/noh_ksu_modules.sh | Out-Null
& $adb -s $Serial shell "chmod 755 /data/local/tmp/noh_ksu_modules.sh" | Out-Null

# 部署 /data/adb（通过 stage5 的 root 命令服务）
$tmpCmd = Join-Path $env:TEMP ("ksu_deploy_cmd_" + $stamp + ".txt")
[IO.File]::WriteAllText($tmpCmd, "sh /data/local/tmp/noh_ksu_deploy.sh`n", (New-Object System.Text.UTF8Encoding($false)))
& $adb -s $Serial push $tmpCmd /data/local/tmp/.ksucmd | Out-Null
Remove-Item -Force $tmpCmd -ErrorAction SilentlyContinue
try { $deployOut = (& $adb -s $Serial shell "/data/local/tmp/nohsu < /data/local/tmp/.ksucmd" 2>&1 | Out-String) } catch { $deployOut = "" }
$deployOk = ($deployOut -match "DEPLOY_OK")

# 激活已安装的 KernelSU 模块（CDY 风格：ksud post-fs-data / services；有 LSPosed 时重启 zygote 注入）
$tmpMod = Join-Path $env:TEMP ("ksu_mods_cmd_" + $stamp + ".txt")
[IO.File]::WriteAllText($tmpMod, "sh /data/local/tmp/noh_ksu_modules.sh </dev/null >/data/local/tmp/.ksumod.out 2>&1`ncat /data/local/tmp/.ksumod.out`nrm -f /data/local/tmp/.ksumod.out`n", (New-Object System.Text.UTF8Encoding($false)))
& $adb -s $Serial push $tmpMod /data/local/tmp/.ksumod | Out-Null
Remove-Item -Force $tmpMod -ErrorAction SilentlyContinue
try { $modOut = (& $adb -s $Serial shell "/data/local/tmp/nohsu < /data/local/tmp/.ksumod" 2>&1 | Out-String) } catch { $modOut = "" }

# 收集 dmesg 里的模块加载日志
$tmpD = Join-Path $env:TEMP ("ksu_dmesg_" + $stamp + ".txt")
[IO.File]::WriteAllText($tmpD, "dmesg | grep -iE 'kernelsu_noh|module verification|PKCS#7|module: ' | tail -40; echo DMESG_DONE`n", (New-Object System.Text.UTF8Encoding($false)))
& $adb -s $Serial push $tmpD /data/local/tmp/.ksudmesg | Out-Null
Remove-Item -Force $tmpD -ErrorAction SilentlyContinue
try { $dmesgOut = (& $adb -s $Serial shell "/data/local/tmp/nohsu < /data/local/tmp/.ksudmesg" 2>&1 | Out-String) } catch { $dmesgOut = "" }

# 安装 KernelSU 管理器（已打过补丁的 32302 APK）
Say "正在安装 KernelSU 管理器 APK..." "Cyan"
$instOut = (& $adb -s $Serial install -r $apk 2>&1 | Out-String)
if ($instOut -match "INSTALL_FAILED_UPDATE_INCOMPATIBLE|signatures do not match|INSTALL_FAILED_ALREADY_EXISTS|INSTALL_FAILED_VERSION_DOWNGRADE|INSTALL_FAILED_PERMISSION_MODEL_DOWNGRADE") {
  & $adb -s $Serial uninstall me.weishu.kernelsu | Out-Null
  $instOut = (& $adb -s $Serial install $apk 2>&1 | Out-String)
}
$installed = ($instOut -match "Success")

# 运行验证脚本（uid=2000 shell）
try { $verifyOut = (& $adb -s $Serial shell "sh /data/local/tmp/noh_ksu_verify.sh" 2>&1 | Out-String) } catch { $verifyOut = "" }

$passKsu = ($verifyOut -match "ver=32302") -and ($verifyOut -match "fd=\d+")
$passSu  = ($verifyOut -match "uid=0\(root\)") -and ($verifyOut -match "CapEff:\s*0000007fffffffff")
$passMod = ($verifyOut -match "kernelsu_noh ")
$passCompat = ($verifyOut -match "3\.1\.0:KernelSU")
$pass = $deployOk -and $installed -and $passKsu -and $passSu -and $passMod -and $passCompat

# 拉取完整 stage5 日志
$logDst = Join-Path $outDir ("阶段6_KernelSU_stage5_" + $stamp + ".log")
try { & $adb -s $Serial pull /data/local/tmp/stage34.log $logDst | Out-Null } catch { }

$report = Join-Path $outDir ("阶段6_KernelSU_" + $stamp + ".txt")
$sb = New-Object System.Text.StringBuilder
[void]$sb.AppendLine("NOH-AN01 KernelSU 模式验证报告 " + (Get-Date -Format "yyyy-MM-dd HH:mm:ss"))
[void]$sb.AppendLine("serial=" + $Serial)
[void]$sb.AppendLine("deploy_ok=" + $deployOk + " apk_installed=" + $installed + " ksu_test=" + $passKsu + " su_root=" + $passSu + " module_line=" + $passMod + " sucompat=" + $passCompat)
[void]$sb.AppendLine("")
[void]$sb.AppendLine("===== deploy (/data/adb) =====")
[void]$sb.AppendLine($deployOut)
[void]$sb.AppendLine("===== KernelSU modules =====")
[void]$sb.AppendLine($modOut)
[void]$sb.AppendLine("===== install apk =====")
[void]$sb.AppendLine($instOut)
[void]$sb.AppendLine("===== verify (uid=2000) =====")
[void]$sb.AppendLine($verifyOut)
[void]$sb.AppendLine("===== dmesg (via nohsu) =====")
[void]$sb.AppendLine($dmesgOut)
if (Test-Path $logDst) {
  [void]$sb.AppendLine("===== stage34.log (last 120 lines) =====")
  [void]$sb.AppendLine((Get-Content -Path $logDst -Encoding UTF8 | Select-Object -Last 120) -join "`r`n")
}
[IO.File]::WriteAllText($report, $sb.ToString(), (New-Object System.Text.UTF8Encoding($false)))

Say ""
Say "================= KernelSU 模式结果 ==================" "Cyan"
if ($pass) {
  Say "结果: PASS ✅ KernelSU LKM 已加载并可正常提权" "Green"
  Say ""
  Say "--- 验证输出 (uid=2000 shell) ---" "Gray"
  $verifyOut -split "`r?`n" | Where-Object { $_.Trim() -ne "" } | ForEach-Object { Say ("  " + $_) "Gray" }
  Say ""
  Say "--- 部署输出 ---" "Gray"
  $deployOut -split "`r?`n" | Where-Object { $_.Trim() -ne "" } | ForEach-Object { Say ("  " + $_) "Gray" }
  if ($modOut.Trim() -ne "" -and $modOut -notmatch "NO_ACTIVE_MODULES") {
    Say ""; Say "--- KernelSU 模块激活 ---" "Gray"
    $modOut -split "`r?`n" | Where-Object { $_.Trim() -ne "" } | ForEach-Object { Say ("  " + $_) "Gray" }
  }
  Say ""
  Say "说明：KernelSU 管理器已安装（me.weishu.kernelsu，32302 补丁版），可在桌面打开查看 LKM 状态；" "Yellow"
  Say "      /system/bin/su 现在由 KernelSU 模块接管（sucompat 重定向到 /data/adb/su）；" "Yellow"
  Say "      重启手机后一切恢复原状，需要时重新双击 6-阶段6-临时root.ps1（Magisk 方案）或本脚本（KernelSU 方案）。" "Yellow"
  Say "      成功后不要 kill 后台 stage5 进程（它持有 payload 页）。" "Yellow"
  Say ("报告：" + $report) "Yellow"
  exit 0
} else {
  Say "结果: FAIL" "Red"
  Say ("  deployOk=" + $deployOk + " installed=" + $installed + " ksu_test=" + $passKsu + " su_root=" + $passSu + " module_line=" + $passMod + " sucompat=" + $passCompat) "Red"
  Say ""
  if ($verifyOut.Trim() -ne "") { $verifyOut -split "`r?`n" | Select-Object -Last 30 | ForEach-Object { Say ("  " + $_) "Gray" } }
  if ($deployOut.Trim() -ne "") { $deployOut -split "`r?`n" | Select-Object -Last 15 | ForEach-Object { Say ("  " + $_) "Yellow" } }
  Say ("报告：" + $report) "Yellow"
  exit 1
}
