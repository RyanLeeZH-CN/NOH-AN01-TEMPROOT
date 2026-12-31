#!/usr/bin/env python3
"""Patch stock EMUI 11.0.0.192 plat_sepolicy.cil with Magisk live-boot & module rules.

Reproduces plat_sepolicy_v2.cil (SHA-256 1674f16268a990f17fd5dab9e262e5310f588d4ed46b5a6218efc1e4ab9d0fbe)
for Huawei Mate 40 Pro (NOH-AN00 / NOH-AN01, EMUI 11.0.0.192).
"""
import argparse
import hashlib
import os
import sys

ANCHOR_PREFIX = b"(hwservice_manager (add)))\n;;* lme\n"
ANCHOR_FULL = ANCHOR_PREFIX + b"\n(allow sdcardd cgroup"


def main():
    here = os.path.dirname(os.path.abspath(__file__))
    ap = argparse.ArgumentParser(description="Build patched plat_sepolicy.cil for 11.0.0.192 permanent root")
    ap.add_argument("--stock-cil", required=True, help="Path to stock 11.0.0.192 plat_sepolicy.cil")
    ap.add_argument(
        "--patch-cil",
        default=os.path.join(here, "magisk_sepolicy_patch.cil"),
        help="Path to CIL rules patch (default: adjacent magisk_sepolicy_patch.cil)",
    )
    ap.add_argument("--out", required=True, help="Output path for patched plat_sepolicy.cil")
    args = ap.parse_args()

    with open(args.stock_cil, "rb") as f:
        stock = f.read()
    with open(args.patch_cil, "rb") as f:
        patch = f.read()

    if b"\r\n" in patch:
        patch = patch.replace(b"\r\n", b"\n")

    cnt = stock.count(ANCHOR_FULL)
    if cnt != 1:
        print(f"ERROR: expected anchor once in stock CIL, found {cnt}", file=sys.stderr)
        return 1

    pos = stock.find(ANCHOR_FULL) + len(ANCHOR_PREFIX)
    patched = stock[:pos] + patch + stock[pos:]

    out_dir = os.path.dirname(os.path.abspath(args.out))
    if out_dir:
        os.makedirs(out_dir, exist_ok=True)
    with open(args.out, "wb") as f:
        f.write(patched)

    digest = hashlib.sha256(patched).hexdigest()
    print(f"stock={len(stock)} patched={len(patched)} delta={len(patched) - len(stock)} sha256={digest}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
