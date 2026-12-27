# 重新编译体检程序（一般不需要用；只有改过 probe.c 才用）
$kit = Split-Path -Parent $MyInvocation.MyCommand.Path
$src = Join-Path $kit "..\probe\probe.c"
$out = Join-Path $kit "..\probe\probe"
$zig = (Get-ChildItem "$env:LOCALAPPDATA\Programs\Python" -Recurse -Filter zig.exe -ErrorAction SilentlyContinue | Select-Object -First 1).FullName
if (-not $zig) { Write-Host "找不到 zig.exe，请先运行: python -m pip install ziglang" -ForegroundColor Red; exit 1 }
& $zig cc -target aarch64-linux-musl -static -Os -o $out $src
Write-Host "编译完成: $out" -ForegroundColor Green
