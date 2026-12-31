#!/usr/bin/env python3
"""Repository sanity checks (run in CI and locally)."""
import os
import py_compile
import re
import shutil
import subprocess
import sys
import tempfile

REPO = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
errors = []
warnings = []


def rel(p):
    return p.replace(os.sep, "/")


def fail(msg):
    errors.append(msg)
    print("FAIL:", msg)


def warn(msg):
    warnings.append(msg)
    print("WARN:", msg)


def find_sh():
    if os.name == "nt":
        for cand in (
            r"C:\Program Files\Git\bin\bash.exe",
            r"C:\Program Files\Git\usr\bin\bash.exe",
            r"C:\Program Files (x86)\Git\bin\bash.exe",
        ):
            if os.path.isfile(cand):
                return cand
    return shutil.which("bash") or shutil.which("sh")


# 1) required files
required = [
    "README.md", "README_CN.md", "LICENSE", "CHANGELOG.md", "DISCLAIMER.md", "CREDITS.md",
    ".gitattributes", ".gitignore",
    "kit/KirinSU.apk", "kit/说明.md",
    "kit/app/AndroidManifest.xml", "kit/app/build.sh", "kit/app/src/com/noh/root/MainActivity.java",
    "kit/ksu/kernelsu_noh.ko", "kit/ksu/src/ksu_noh.c", "kit/ksu/src/extra.inc",
    "kit/ksu/noh_ksu_modules.sh", "kit/ksu/noh_softreboot_log.sh",
    "kit/probe/stage5", "kit/probe/stage5.c",
    "kit/dev/noh_an01_4.14.116_target.conf",
    "docs/DESIGN.md", "docs/TARGET.md", "docs/BUILDING.md", "docs/PERMROOT.md",
    "kit/probe/README.md", "kit/ksu/src/README.md",
    "tools/make_release_zip.py", "tools/check_repo.py",
    "tools/permroot/magisk_sepolicy_patch.cil",
    "tools/permroot/build_cil.py",
    "tools/permroot/build_system_img.py",
    ".github/workflows/release.yml",
    "kit/permroot/README.md", "kit/permroot/boot.sh", "kit/permroot/magisk_live_boot.sh",
    "kit/permroot/magisk", "kit/permroot/fec_stock_192.bin", "kit/permroot/blk_223070.bin",
    "kit/permroot/stock_blk_223070.bin", "kit/permroot/apply.sh", "kit/permroot/rollback.sh",
]
for r in required:
    if not os.path.exists(os.path.join(REPO, r)):
        fail("missing required file: " + r)

# 2) size limit (GitHub hard limit 100MB; keep margin)
for dp, dns, fns in os.walk(REPO):
    dns[:] = [d for d in dns if d != ".git"]
    for fn in fns:
        p = os.path.join(dp, fn)
        sz = os.path.getsize(p)
        if sz > 95 * 1024 * 1024:
            fail("file larger than 95MB: %s (%d)" % (rel(os.path.relpath(p, REPO)), sz))

# 3) PowerShell scripts: must be UTF-8 BOM + CRLF
ps1 = []
for dp, dns, fns in os.walk(REPO):
    dns[:] = [d for d in dns if d != ".git"]
    for fn in fns:
        if fn.lower().endswith(".ps1"):
            p = os.path.join(dp, fn)
            ps1.append(p)
            b = open(p, "rb").read()
            has_nonascii = any(x >= 0x80 for x in b)
            if has_nonascii and not b.startswith(b"\xef\xbb\xbf"):
                fail("ps1 with non-ASCII text missing UTF-8 BOM: " + rel(os.path.relpath(p, REPO)))
            if b"\n" in b and b"\r\n" not in b:
                fail("ps1 missing CRLF line endings: " + rel(os.path.relpath(p, REPO)))
            try:
                b.decode("utf-8-sig")
            except UnicodeDecodeError:
                fail("ps1 not valid UTF-8: " + rel(os.path.relpath(p, REPO)))
print("checked ps1:", len(ps1))

# 4) shell scripts: LF only; sh -n via stdin if available
sh = []
sh_bin = find_sh()
for dp, dns, fns in os.walk(REPO):
    dns[:] = [d for d in dns if d != ".git"]
    for fn in fns:
        if fn.lower().endswith(".sh"):
            p = os.path.join(dp, fn)
            sh.append(p)
            b = open(p, "rb").read()
            if b"\r\n" in b:
                fail("sh has CRLF (must be LF): " + rel(os.path.relpath(p, REPO)))
            if sh_bin:
                cp = subprocess.run([sh_bin, "-n"], input=b, capture_output=True)
                if cp.returncode != 0:
                    err = cp.stderr.decode("utf-8", errors="replace").strip()
                    fail("sh -n failed: %s: %s" % (rel(os.path.relpath(p, REPO)), err))
print("checked sh:", len(sh))

# 5) LF-only text files (.md, .py, .cil, .yml)
lf_checked = 0
for dp, dns, fns in os.walk(REPO):
    dns[:] = [d for d in dns if d not in (".git", "__pycache__")]
    for fn in fns:
        if fn.lower().endswith((".md", ".py", ".cil", ".yml")):
            p = os.path.join(dp, fn)
            lf_checked += 1
            b = open(p, "rb").read()
            if b"\r\n" in b:
                fail("text file has CRLF (must be LF): " + rel(os.path.relpath(p, REPO)))
print("checked lf text:", lf_checked)

# 6) python syntax (compile to temp dir so workspace stays clean)
py = []
with tempfile.TemporaryDirectory() as tmpdir:
    for dp, dns, fns in os.walk(REPO):
        dns[:] = [d for d in dns if d not in (".git", "__pycache__")]
        for fn in fns:
            if fn.endswith(".py"):
                p = os.path.join(dp, fn)
                py.append(p)
                cfile = os.path.join(tmpdir, "%d_%s.pyc" % (len(py), fn))
                try:
                    py_compile.compile(p, cfile=cfile, doraise=True)
                except Exception as e:
                    fail("python syntax error: %s: %s" % (rel(os.path.relpath(p, REPO)), e))
print("checked py:", len(py))

# 7) manifest version hint
man = open(os.path.join(REPO, "kit/app/AndroidManifest.xml"), encoding="utf-8").read()
m = re.search(r'android:versionName="([^"]+)"', man)
if m:
    print("app versionName:", m.group(1))

print("errors:", len(errors), "warnings:", len(warnings))
sys.exit(1 if errors else 0)
