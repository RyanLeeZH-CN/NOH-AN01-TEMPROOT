#!/bin/bash
# ============================================================================
# kernelsu_noh.ko 构建脚本（NOH-AN00 / NOH-AN01 · Kirin 9000 · Linux 4.14.116）
# 支持在 Linux / WSL / Windows Git Bash + zig 环境下复现模块构建。
# ============================================================================
# 依赖：
#   1) K：华为开源 Linux 4.14.116（baltimore）内核源码树路径
#   2) G：目标设备内核配置头文件目录（默认使用仓库内 tools/kgen_noh）
#   3) ZIG：zig 工具链（默认从 PATH 查找，可通过 pip install ziglang 安装）
#   4) openssl：用于生成 CMS (PKCS#7 / SHA-512) 分离签名
# ============================================================================
set -e
SRC="$(cd "$(dirname "$0")" && pwd)"
K="${K:-./kernel}"
G="${G:-$(cd "$SRC/../../../tools/kgen_noh" && pwd)}"
ZIG="${ZIG:-zig}"
OUT="${OUT:-$(cd "$SRC/.." && pwd)}"
WORK="${WORK:-${TMPDIR:-/tmp}/ksu_noh_build}"

mkdir -p "$WORK"
cd "$WORK"
export ZIG_LOCAL_CACHE_DIR="${ZIG_LOCAL_CACHE_DIR:-$WORK/.zig-cache}"
export ZIG_GLOBAL_CACHE_DIR="${ZIG_GLOBAL_CACHE_DIR:-$ZIG_LOCAL_CACHE_DIR}"

CC_FLAGS="-D__KERNEL__ -DMODULE -nostdinc \
 -I $K/arch/arm64/include -I $G/arch/arm64/include/generated -I $G/arch/arm64/include \
 -I $K/include -I $G/include -I $G/include/generated \
 -I $K/include/uapi -I $K/arch/arm64/include/uapi -I $G/include/uapi \
 -include $K/include/linux/kconfig.h \
 -fno-PIE -fno-pic -fno-asynchronous-unwind-tables -mgeneral-regs-only -mno-outline-atomics"
MOD_FLAGS="-O2 -mcmodel=large -fno-stack-protector -fno-builtin -fno-omit-frame-pointer \
 -DKBUILD_MODNAME=\"kernelsu_noh\""

# 1) 合并单翻译单元
cat "$SRC/ksu_noh.c" "$SRC/extra.inc" > kernelsu_noh_all.c

# 2) 编译生成可重定位 ELF（未签名 .ko 主体）
# shellcheck disable=SC2086
"$ZIG" cc -target aarch64-linux-musl $CC_FLAGS $MOD_FLAGS -c -o kernelsu_noh.unsigned.ko kernelsu_noh_all.c

# 3) CMS (PKCS#7) 分离签名（与内核 scripts/sign-file 默认一致：无证书、无 signedAttrs、SHA-512）
openssl cms -sign -binary -noattr -nosmimecap -nocerts -md sha512 \
  -signer "$SRC/../ksu_noh_cert.pem" -inkey "$SRC/../ksu_noh_key.pem" \
  -in kernelsu_noh.unsigned.ko -out sig.der -outform DER

# 4) 追加 signature + struct module_signature(12B) + "~Module signature appended~\n"
python3 - <<'PY'
import struct
u = open("kernelsu_noh.unsigned.ko", "rb").read()
s = open("sig.der", "rb").read()
ms = bytes([0, 0, 2, 0, 0, 0, 0, 0]) + struct.pack(">I", len(s))
mk = b"~Module signature appended~\n"
open("kernelsu_noh_signed.ko", "wb").write(u + s + ms + mk)
print("signed:", len(u) + len(s) + len(ms) + len(mk), "bytes")
PY

cp kernelsu_noh_signed.ko "$OUT/kernelsu_noh.ko"
echo "OK -> $OUT/kernelsu_noh.ko"
