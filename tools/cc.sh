#!/bin/bash
K="${K:-./kernel}"
ZIG="${ZIG:-zig}"
exec "$ZIG" cc -target aarch64-linux-musl -D__KERNEL__ -DMODULE -nostdinc \
  -I "$K/arch/arm64/include" -I "$K/include" \
  -I "$K/arch/arm64/include/generated" -I "$K/include/generated" \
  -I "$K/include/uapi" -I "$K/arch/arm64/include/uapi" -I "$K/include/generated/uapi" \
  -include "$K/include/linux/kconfig.h" \
  -fno-PIE -fno-pic -mno-outline-atomics -mgeneral-regs-only "$@"
