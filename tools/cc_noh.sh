#!/bin/bash
HERE="$(cd "$(dirname "$0")" && pwd)"
K="${K:-./kernel}"
G="${G:-$HERE/kgen_noh}"
ZIG="${ZIG:-zig}"
exec "$ZIG" cc -target aarch64-linux-musl -D__KERNEL__ -DMODULE -nostdinc \
  -I "$K/arch/arm64/include" -I "$G/arch/arm64/include/generated" -I "$G/arch/arm64/include" \
  -I "$K/include" -I "$G/include" -I "$G/include/generated" \
  -I "$K/include/uapi" -I "$K/arch/arm64/include/uapi" -I "$G/include/uapi" \
  -include "$K/include/linux/kconfig.h" \
  -fno-PIE -fno-pic -mno-outline-atomics -mgeneral-regs-only -fno-asynchronous-unwind-tables "$@"
