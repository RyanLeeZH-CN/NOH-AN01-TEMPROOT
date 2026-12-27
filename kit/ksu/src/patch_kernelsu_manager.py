#!/usr/bin/env python3
"""Patch KernelSU manager v3.3.2 (32767) release APK for NOH-AN01 (Android 10 / API 29).

Usage:
    python patch_kernelsu_manager.py <original-release.apk> <out-unsigned.apk>
    zipalign -f -p 4 out-unsigned.apk out-aligned.apk
    apksigner sign --ks ksu_debug.keystore --ks-key-alias ksu \
        --ks-pass pass:android --key-pass pass:android \
        --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
        --v4-signing-enabled false --out KernelSU_manager.apk out-aligned.apk

Patches:
  1) AndroidManifest.xml: minSdkVersion 31 -> 29 (AXML data at 0x17d8)
  2) lib/arm64-v8a/libksud.so: both reboot(142,0xdeadbeef,0xcafebabe,0,&fd) GET_FD
     sites -> prctl(0xdeadbeef,100,&fd,0,0) so app seccomp cannot SIGSYS it:
       - vaddr 0x3a0940..0x3a0964 (inline svc #0)
       - vaddr 0x3b9284..0x3b92a8 (libc syscall@plt -> prctl@plt 0x512710)
  3) classes.dex: Android 10 compatibility fallbacks for APIs added in 30/31
     (Compose / AndroidX were built with minSdk 31, so R8 removed version checks),
     plus nop of all 40 Objects.checkIndex(int,int) calls (return values unused).
     DEX SHA-1 signature and Adler32 checksum are recomputed.
"""
import hashlib
import struct
import sys
import zlib
from zipfile import ZipFile

MIN_SDK_OFF = 0x17D8  # AXML attr data for uses-sdk/@android:minSdkVersion

# libksud.so arm64 patch sites (file offset == vaddr in .text of this binary)
LIBS1_OFF = 0x3A0940
LIBS1_WORDS = [
    0x12800008,  # mov  w8, #-1
    0xB90B93E8,  # str  w8, [sp, #0xb90]
    0x5297DDE0,  # mov  w0, #0xbeef
    0x72BBD5A0,  # movk w0, #0xdead, lsl #16
    0x52800C81,  # mov  w1, #100 (KSU_PRCTL_CMD_GET_FD)
    0x912E43E2,  # add  x2, sp, #0xb90
    0x2A1F03E3,  # mov  w3, wzr
    0x2A1F03E4,  # mov  w4, wzr
    0x528014E8,  # mov  w8, #0xa7 (__NR_prctl)
    0xD4000001,  # svc  #0
]
LIBS2_OFF = 0x3B9284
LIBS2_WORDS = [
    0x52800028,  # mov  w8, #1
    0x39000008,  # strb w8, [x0]
    0x5297DDE0,  # mov  w0, #0xbeef
    0x72BBD5A0,  # movk w0, #0xdead, lsl #16
    0x52800C81,  # mov  w1, #100
    0x910073A2,  # add  x2, x29, #0x1c
    0x2A1F03E3,  # mov  w3, wzr
    0x2A1F03E4,  # mov  w4, wzr
    0xD503201F,  # nop
    0x9405651A,  # bl   prctl@plt (0x512710)
]

# bn5.e custom Android 10 window-metrics implementation (Resources Configuration * density)
BN5_E = bytes.fromhex(
    "6e10590303000c01"  # invoke-virtual {v3}, Context.getResources -> v1
    "6e10020401000c00"  # invoke-virtual {v1}, Resources.getDisplayMetrics -> v0
    "52026c03"          # iget v2, v0, DisplayMetrics.density:F
    "6e10000401000c00"  # invoke-virtual {v1}, Resources.getConfiguration -> v0
    "5201cf02"          # iget v1, v0, Configuration.screenWidthDp:I
    "5200ce02"          # iget v0, v0, Configuration.screenHeightDp:I
    "8211c821"          # int-to-float v1,v1; mul-float/2addr v1,v2
    "7110da3001000a01"  # Math.round(F)I -> v1
    "8200c820"          # int-to-float v0,v0; mul-float/2addr v0,v2
    "7110da3000000a00"  # Math.round(F)I -> v0
    "22033001"          # new-instance v3, Rect
    "701067050300"      # Rect.<init>()
    "59313303"          # iput v1, v3, Rect.right
    "59303103"          # iput v0, v3, Rect.bottom
    "22002d19"          # new-instance v0, Lwm5;
    "7030e56d3002"      # invoke-direct {v0,v3,v2}, wm5.<init>(Rect,F)V
    "1100"              # return-object v0
)
YZ4_E_DELEGATE = bytes.fromhex(
    "62005b07"          # sget-object v0, Lbn5;.f:Lbn5;
    "6e305b0f1002"      # invoke-virtual {v0,v1,v2}, Lbn5;.e:(Context,La5)Lwm5;
    "0c00"              # move-result-object v0
    "1100"              # return-object v0
)

# (file offset, replacement bytes) in classes.dex
DEX_PATCHES = [
    # oa1.a: Configuration.fontWeightAdjustment (API 31) -> return 0
    (0x289490, bytes.fromhex("12000000")),
    # eh5.c: WindowInsetsAnimation$Callback callback -> return-void
    (0x4EA16C, bytes.fromhex("0e00") + bytes(24)),
    # yl3.B(Display,I): Display.getRoundedCorner (API 31) -> return null
    (0x3BC760, bytes.fromhex("12001100") + bytes(92)),
    # WindowInsets.getRoundedCorner -> null
    (0x4E10FE, bytes.fromhex("1207") + bytes(6)),
    (0x46F9B8, bytes.fromhex("1206") + bytes(6)),
    # lm5.a/mm5.a WindowInsets$Type mapping -> identity; sw4.a() -> 512
    (0x4F4D20, bytes.fromhex("01400f00") + bytes(164)),
    (0x4F4DD8, bytes.fromhex("01500f00") + bytes(178)),
    (0x49CD4C, bytes.fromhex("130000020f00") + bytes(4)),
    # nm5 factory: force fm5 (Impl29) instead of hm5 (Impl30); cm5.I -> null
    (0x4F51BE, bytes.fromhex("22004207")),
    (0x4F51C4, bytes.fromhex("4520")),
    (0x4F3FEC, bytes.fromhex("12001100") + bytes(12)),
    # vh4.onChildViewAdded (SplashScreenView API 31) -> no-op
    (0x459758, bytes.fromhex("0e00") + bytes(120)),
    # t14.y: skip second Window.setDecorFitsSystemWindows
    (0x403F04, bytes(6)),
    # dx0.a edge-to-edge tail: skip WindowInsetsController appearance calls
    (0x25D096, bytes.fromhex("0e00") + bytes(60)),
    # bh0 WindowInsetsHolder: return insets unchanged / no-op / skip zg0; field type Object
    (0x226088, bytes.fromhex("1107") + bytes(200)),
    (0x2261C0, bytes.fromhex("0e00") + bytes(150)),
    (0x226190, bytes(14)),
    (0x353BA2, bytes(10)),
    (0x3D6A6, bytes.fromhex("0B0B")),
    # View.setImportantForContentCapture / ViewTranslationCallback
    (0x10F554, bytes(6)),
    (0x13F430, bytes.fromhex("0e00") + bytes(6)),
    (0x13F448, bytes.fromhex("0e00") + bytes(10)),
    # pm5.b: DisplayCutout.getCutoutPath -> null
    (0x4F570C, bytes.fromhex("1206") + bytes(6)),
    # bn5.e custom window metrics (registers_size 3 -> 5) + yz4.e delegates to bn5.f
    (0x4F6518, bytes.fromhex("0500")),
    (0x4F6528, BN5_E + bytes(10)),
    (0x4A6C2C, YZ4_E_DELEGATE + bytes(56)),
    # RenderEffect (API 31): ea0.c -> null; kk1.l skip RenderNode.setRenderEffect
    (0x1D5334, bytes.fromhex("12001100") + bytes(22)),
    (0x2B2160, bytes(6)),
    # be3(Window) skip Window.getInsetsController; pi2.u -> Unit
    (0x3A35D8, bytes.fromhex("1202") + bytes(6)),
    (0x325C14, bytes.fromhex("6204ef411104") + bytes(236)),
    # jf.a: View.isShowingLayoutBounds -> false
    (0x13F070, bytes.fromhex("12000f00") + bytes(6)),
]


def patch_libksud(data: bytearray) -> None:
    for off, words in ((LIBS1_OFF, LIBS1_WORDS), (LIBS2_OFF, LIBS2_WORDS)):
        data[off:off + 4 * len(words)] = b"".join(struct.pack("<I", w) for w in words)


def patch_dex(data: bytearray) -> None:
    for off, rep in DEX_PATCHES:
        data[off:off + len(rep)] = rep
    # nop all Objects.checkIndex(int,int) invokes (API 30+, return value unused)
    pat = bytes.fromhex("7120f933")
    pos = 0
    while True:
        i = data.find(pat, pos)
        if i < 0:
            break
        data[i:i + 6] = bytes(6)
        pos = i + 6
    # recompute DEX signature + checksum
    data[12:32] = hashlib.sha1(data[32:]).digest()
    struct.pack_into("<I", data, 8, zlib.adler32(data[12:]) & 0xFFFFFFFF)


def main() -> None:
    if len(sys.argv) != 3:
        sys.exit(f"usage: {sys.argv[0]} <input-release.apk> <output-unsigned.apk>")
    src, out = sys.argv[1], sys.argv[2]
    with ZipFile(src) as zin, ZipFile(out, "w") as zout:
        for item in zin.infolist():
            content = zin.read(item.filename)
            if item.filename == "AndroidManifest.xml":
                b = bytearray(content)
                if struct.unpack_from("<I", b, MIN_SDK_OFF)[0] != 31:
                    sys.exit("unexpected manifest minSdkVersion; wrong APK version?")
                struct.pack_into("<I", b, MIN_SDK_OFF, 29)
                content = bytes(b)
            elif item.filename == "lib/arm64-v8a/libksud.so":
                b = bytearray(content)
                patch_libksud(b)
                content = bytes(b)
            elif item.filename == "classes.dex":
                b = bytearray(content)
                patch_dex(b)
                content = bytes(b)
            zout.writestr(item, content)
    print("patched", out)


if __name__ == "__main__":
    main()
