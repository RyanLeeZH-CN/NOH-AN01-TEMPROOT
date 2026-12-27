import os, shutil, hashlib

ROOT = r"D:/AI Project"
REPO = os.path.join(ROOT, "NOH-AN01-TempRoot")
KIT = os.path.join(ROOT, "NOH-AN01-Kit")

if os.path.exists(REPO):
    shutil.rmtree(REPO)
os.makedirs(REPO)


def norm(p):
    return p.replace(os.sep, "/")


def copy_file(src, dst):
    os.makedirs(os.path.dirname(dst), exist_ok=True)
    shutil.copy2(src, dst)


def is_text(p, maxsize=1048576):
    try:
        if os.path.getsize(p) > maxsize:
            return False
        b = open(p, "rb").read(4096)
    except OSError:
        return False
    if b"\x00" in b:
        return False
    return True


# ---------- docs ----------
for name in ["HANDOFF.md", "NOH-AN01-4.14.116-port-plan.md"]:
    copy_file(os.path.join(ROOT, name), os.path.join(REPO, "docs", name))
copy_file(os.path.join(ROOT, "noh_an01_4.14.116_target.conf"), os.path.join(REPO, "docs", "noh_an01_4.14.116_target.conf"))
copy_file(os.path.join(ROOT, "huawei.svg"), os.path.join(REPO, "docs", "images", "logo.svg"))

# selected screenshots
shots = {
    "阶段6_App_v3.9.3_主页_Root.png": "app-home.png",
    "阶段6_App_v3.9.3_运行日志_命令栏底部.png": "app-log.png",
    "阶段6_App_v3.9.3_导出成功_命令栏.png": "app-export.png",
    "阶段6_App_v3_Magisk警告弹窗_20261227_1140.png": "app-magisk-warning.png",
    "阶段6_KernelSU_管理器界面_20261227_0847.png": "ksu-manager.png",
    "阶段6_DeviceFaker_WebUI_新版WebView_20261227.png": "devicefaker-webui.png",
    "阶段6_KernelSU_软重启按钮_20261227.png": "soft-reboot.png",
}
for src, dst in shots.items():
    copy_file(os.path.join(KIT, "报告", src), os.path.join(REPO, "docs", "images", dst))

# ---------- kit ----------
kit_dst = os.path.join(REPO, "kit")
skip_exact = {
    "kit/app/NOH-Root.apk",
    "kit/app/NOH-Root.apk.idsig",
    "kit/ksu/src/webui_patch",
    "kit/probe/stage5.v18_bak",
}
skip_prefix = ("kit/app/build/", "kit/app/assets/")
n = 0
total = 0
for dp, dns, fns in os.walk(KIT):
    dns.sort()
    for fn in sorted(fns):
        src = os.path.join(dp, fn)
        rel = norm(os.path.relpath(src, KIT))
        dst_rel = "kit/" + rel
        if dst_rel in skip_exact:
            continue
        if any(dst_rel.startswith(p) for p in skip_prefix):
            continue
        # reports: only text-ish files <= 1MB, skip screenshots
        if rel.startswith("报告/"):
            if fn.lower().endswith((".png", ".jpg", ".jpeg")):
                continue
            if os.path.getsize(src) > 1048576:
                continue
        copy_file(src, os.path.join(kit_dst, rel))
        n += 1
        total += os.path.getsize(src)
print("kit copied", n, "files", round(total / 1048576, 1), "MB")

# ensure reports dir exists
os.makedirs(os.path.join(kit_dst, "报告"), exist_ok=True)

# ---------- tools ----------
tools = os.path.join(REPO, "tools")
os.makedirs(tools, exist_ok=True)
skip_tools = {
    "build_archive.py", "finalize_manifest.py", "make_large_lists.py", "make_release.py",
    "audit_archive.py", "archive_repo_mapping.tsv",
}
tn = 0
tt = 0
for fn in sorted(os.listdir(os.path.join(ROOT, "_work"))):
    p = os.path.join(ROOT, "_work", fn)
    if not os.path.isfile(p) or fn in skip_tools:
        continue
    if not fn.lower().endswith((".py", ".sh", ".c")):
        continue
    if not is_text(p):
        continue
    copy_file(p, os.path.join(tools, fn))
    tn += 1
    tt += os.path.getsize(p)
# config.txt / kgen_noh / icon scripts
copy_file(os.path.join(ROOT, "_work", "config.txt"), os.path.join(tools, "config.txt"))
for rel in ["_work/kgen_noh", "_work/icon"]:
    base = os.path.join(ROOT, rel)
    for dp, dns, fns in os.walk(base):
        for fn in sorted(fns):
            src = os.path.join(dp, fn)
            if not is_text(src):
                continue
            r = os.path.relpath(src, os.path.join(ROOT, "_work"))
            copy_file(src, os.path.join(tools, r))
# ksu_apk helper scripts / upstream reference
for rel in ["ksu_apk/allowlist_upstream.c", "ksu_apk/allowlist_uapi_upstream.h",
            "ksu_apk/dev_mod.sh", "ksu_apk/dev_mod2.sh", "ksu_apk/make_softmod.sh",
            "ksu_apk/remove_patch_device.sh"]:
    src = os.path.join(ROOT, "_work", rel)
    if os.path.exists(src):
        copy_file(src, os.path.join(tools, rel))
print("tools copied", tn, "files", round(tt / 1024, 1), "KB (+ kgen/icon/helpers)")

# ---------- root docs copies ----------
for name in ["HANDOFF.md"]:
    pass
print("repo skeleton ready:", REPO)
