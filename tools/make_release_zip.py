#!/usr/bin/env python3
"""Package a GitHub-ready release from the repository.

Outputs (in --out, default ./dist):
  NOH-AN01-Kit-<tag>.zip
  NOH-AN01-Kit-<tag>.tar.gz
  KirinSU-<tag>.apk
  RELEASE_NOTES.md
  SHA256SUMS.txt

Usage: python3 tools/make_release_zip.py [--tag v3.9.3] [--out dist]
"""
import argparse
import gzip
import hashlib
import os
import re
import shutil
import sys
import tarfile
import tempfile
import zipfile

REPO = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
KIT = os.path.join(REPO, "kit")


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        while True:
            b = f.read(1024 * 1024)
            if not b:
                break
            h.update(b)
    return h.hexdigest()


def read_manifest():
    p = os.path.join(KIT, "app", "AndroidManifest.xml")
    txt = open(p, encoding="utf-8").read()
    vc = re.search(r'android:versionCode="(\d+)"', txt)
    vn = re.search(r'android:versionName="([^"]+)"', txt)
    return (vc.group(1) if vc else "?"), (vn.group(1) if vn else "?")


def skip_kit(rel):
    r = rel.replace(os.sep, "/")
    if r.startswith("app/build/") or r == "app/build":
        return True
    if r.startswith("app/assets/") or r == "app/assets":
        return True
    if r in ("app/KirinSU.apk", "app/NOH-Root.apk") or r.endswith(".idsig"):
        return True
    if r.endswith((".pyc", ".swp", ".tmp")):
        return True
    if r.startswith("报告/") and r.lower().endswith((".png", ".jpg", ".jpeg")):
        return True
    return False


def stage_kit(stage_dir):
    n = 0
    total = 0
    for dp, dns, fns in os.walk(KIT):
        dns[:] = sorted(d for d in dns if d not in (".git", "__pycache__", "build", "assets")
                        or os.path.relpath(dp, KIT).replace(os.sep, "/") not in ("app",))
        for fn in sorted(fns):
            src = os.path.join(dp, fn)
            rel = os.path.relpath(src, KIT)
            if skip_kit(rel):
                continue
            dst = os.path.join(stage_dir, rel)
            os.makedirs(os.path.dirname(dst), exist_ok=True)
            shutil.copy2(src, dst)
            n += 1
            total += os.path.getsize(src)
    for doc in ("README.md", "README_CN.md", "LICENSE", "DISCLAIMER.md", "CREDITS.md", "CHANGELOG.md"):
        p = os.path.join(REPO, doc)
        if os.path.exists(p):
            shutil.copy2(p, os.path.join(stage_dir, doc))
            n += 1
            total += os.path.getsize(p)
    return n, total


def zip_dir(stage_dir, base_name, zip_path):
    with zipfile.ZipFile(zip_path, "w", zipfile.ZIP_DEFLATED, compresslevel=6) as z:
        for dp, dns, fns in os.walk(stage_dir):
            dns.sort()
            for fn in sorted(fns):
                p = os.path.join(dp, fn)
                arc = os.path.join(base_name, os.path.relpath(p, stage_dir))
                z.write(p, arc.replace(os.sep, "/"))


def tar_dir(stage_dir, base_name, tar_path):
    with gzip.open(tar_path, "wb", compresslevel=6) as gz:
        with tarfile.open(fileobj=gz, mode="w") as tf:
            tf.add(stage_dir, arcname=base_name)


def extract_changelog(tag):
    p = os.path.join(REPO, "CHANGELOG.md")
    if not os.path.exists(p):
        return ""
    txt = open(p, encoding="utf-8").read()
    ver = tag[1:] if tag.startswith("v") else tag
    m = re.search(r"^## v?%s\b[^\n]*\n(.*?)(?=^## |\Z)" % re.escape(ver), txt, re.S | re.M)
    if m:
        return m.group(1).strip()
    # fallback: first section body
    m = re.search(r"^## [^\n]*\n(.*?)(?=^## |\Z)", txt, re.S | re.M)
    return m.group(1).strip() if m else ""


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--tag", default=os.environ.get("GITHUB_REF_NAME", ""))
    ap.add_argument("--out", default=os.path.join(REPO, "dist"))
    args = ap.parse_args()
    vc, vn = read_manifest()
    tag = args.tag.strip()
    if not tag:
        tag = "v" + vn
    if not tag.startswith("v"):
        tag = "v" + tag
    out = os.path.abspath(args.out)
    os.makedirs(out, exist_ok=True)

    apk_src = os.path.join(KIT, "KirinSU.apk")
    if not os.path.exists(apk_src):
        print("missing kit/KirinSU.apk", file=sys.stderr)
        return 1

    tmp = tempfile.mkdtemp(prefix="noh_release_")
    try:
        base = "NOH-AN01-Kit-" + tag
        stage = os.path.join(tmp, base)
        os.makedirs(stage)
        n, total = stage_kit(stage)
        zip_path = os.path.join(out, base + ".zip")
        tar_path = os.path.join(out, base + ".tar.gz")
        zip_dir(stage, base, zip_path)
        tar_dir(stage, base, tar_path)
    finally:
        shutil.rmtree(tmp, ignore_errors=True)

    apk_out = os.path.join(out, "KirinSU-%s.apk" % tag)
    shutil.copy2(apk_src, apk_out)

    notes = extract_changelog(tag) or "- 常规问题修复与体验优化。"
    note_path = os.path.join(out, "RELEASE_NOTES.md")
    with open(note_path, "w", encoding="utf-8", newline="\n") as f:
        f.write("## 更新内容\n\n")
        f.write(notes + "\n\n")
        f.write("## 使用说明\n\n")
        f.write("1. **手机端直接使用（推荐）**：下载并安装 `KirinSU-%s.apk`（若旧版已激活 Root，请**先重启手机**再覆盖安装）。\n" % tag)
        f.write("2. 打开 **KirinSU** 并保持屏幕常亮在前台，点击 **「一键激活 KernelSU 模式」**，等待约 15–45 秒完成激活。\n")
        f.write("3. **电脑端脚本工具包（可选）**：如需通过电脑一键执行或收集日志，可下载解压 `NOH-AN01-Kit-%s.zip`（详见包内 `说明.md`）。\n\n" % tag)
        f.write("> **提示**：适用于华为 Mate 40 Pro（`NOH-AN00` / `NOH-AN01`，`EMUI 11.0.0.192`，Linux `4.14.116`）。本工具为临时 Root，重启手机即完全恢复原状；激活过程中偶发自动重启属正常现象，开机后重试即可。文件校验值见附件 `SHA256SUMS.txt`。\n")

    files = [base + ".zip", base + ".tar.gz", os.path.basename(apk_out), "RELEASE_NOTES.md"]
    lines = []
    for fn in files:
        p = os.path.join(out, fn)
        lines.append("%s  %s" % (sha256_file(p), fn))
    with open(os.path.join(out, "SHA256SUMS.txt"), "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(lines) + "\n")

    print("tag:", tag, "app:", vn, "versionCode:", vc)
    print("kit files:", n, "bytes:", total)
    for fn in files + ["SHA256SUMS.txt"]:
        print("  %-40s %d" % (fn, os.path.getsize(os.path.join(out, fn))))
    return 0


if __name__ == "__main__":
    sys.exit(main())
