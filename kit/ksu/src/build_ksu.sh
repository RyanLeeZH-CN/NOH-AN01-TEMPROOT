#!/bin/bash
# ============================================================================
# kernelsu_noh.ko 构建脚本（NOH-AN01 / Kirin 9000 / Linux 4.14.116）
# 记录本轮实际使用的构建方法，供以后复现/修改模块时参考（Windows MSYS + zig）
# ============================================================================
# 依赖：
#   1) 源码：D:/AI Project/Code_Opensource/kernel （华为 4.14.116 baltimore 源码）
#   2) 配置：真机 /proc/config.gz 解压出的 config.txt（本机 _work/config.txt），
#      由它生成 autoconf.h/bounds.h/timeconst.h 等（本机在 _work/kgen_noh）。
#   3) zig（pip install ziglang，本机为 0.17.1 / clang 22.1.8）。
#
# 关键点：
#   - 内核启用了 CONFIG_CFI_CLANG + CONFIG_MODULE_SIG_FORCE + CONFIG_MODVERSIONS：
#       * CFI：模块必须导出页对齐的 __cfi_check 桩（否则内核间接调用到模块会 CFI BUG）；
#       * MODVERSIONS：内核 check_version() 对模块 __versions 里没有的符号只警告放行，
#         所以 __versions 放一条占位条目即可；module_layout 也不列（不会触发 bad_version）；
#       * MODULE_SIG_FORCE：构建后用本机密钥做 CMS(PKCS#7) 签名并追加；
#         加载时临时把 builtin_trusted_keys 指向含本证书的会话密钥环（stage5 v18 完成）。
#   - zig 的链接器不支持 `-r`，所以把模块源码 + .mod.c 内容 + cfi 桩 + .plt 段
#     全部塞进同一个翻译单元，直接编译成可重定位 ELF（.ko 本质就是 ET_REL）。
#     注意 .gnu.linkonce.this_module 大小 832 必须等于内核 struct module 大小。
# ============================================================================
set -e
K="${K:-D:/AI Project/Code_Opensource/kernel}"
G="${G:-D:/AI Project/_work/kgen_noh}"
ZIG="${ZIG:-$LOCALAPPDATA/Programs/Python/Python313/Lib/site-packages/ziglang/zig.exe}"
OUT="${OUT:-D:/AI Project/NOH-AN01-Kit/ksu}"
SRC="$(cd "$(dirname "$0")" && pwd)"
WORK="${WORK:-D:/AI Project/_work/ksu_noh}"

mkdir -p "$WORK"
cd "$WORK"
export ZIG_LOCAL_CACHE_DIR="C:/Users/25130/AppData/Local/zig-noh-cache"
export ZIG_GLOBAL_CACHE_DIR="$ZIG_LOCAL_CACHE_DIR"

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

# 2) 编译（得到可重定位 ELF，直接当作 .ko 的未签名主体）
# shellcheck disable=SC2086
"$ZIG" cc -target aarch64-linux-musl $CC_FLAGS $MOD_FLAGS -c -o kernelsu_noh.unsigned.ko kernelsu_noh_all.c

# 3) CMS (PKCS#7) 分离签名：参数与内核 scripts/sign-file 默认一致（无证书、无 signedAttrs、SHA512）
openssl cms -sign -binary -noattr -nosmimecap -nocerts -md sha512 \
  -signer "$SRC/../ksu_noh_cert.pem" -inkey "$SRC/../ksu_noh_key.pem" \
  -in kernelsu_noh.unsigned.ko -out sig.der -outform DER

# 4) 追加 signature + struct module_signature(12B) + "~Module signature appended~\n"
python - <<'PY'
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
