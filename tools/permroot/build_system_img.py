#!/usr/bin/env python3
"""Build the 11.0.0.192 FEC-defect system image (v3) from stock system_192_stock.img.

Requires liblz4 (e.g. liblz4.so.1 on Linux / WSL) via ctypes.
Reproduces Mate40Pro-FEC-defect-11.0.0.192.img
(SHA-256 d6436b70ef4703dbafa064568c526ceeb33c3b60b0b20cdd545d56e13f1221b5)
and can optionally export the 5 modified block ranges, stock block ranges, and
stock FEC parity area into kit/permroot/.
"""
import argparse
import bisect
import ctypes
import hashlib
import os
import shutil
import struct
import sys

BS = 4096
FEC_OFF = 0xD3C7F000
FEC_SZ = 0x1ACA000  # 6858 * 4096 = 28,090,368 B
INIT_INJECT = b'     exec u:r:shell:s0 root shell -- /system/bin/sh -c "/data/adb/noh/boot.sh up"\n'
INIT_ANCHOR = b"     mkdir /data/per_boot 0700 system system\n"

BLOCK_RANGES = (
    ("2", 2, 1),
    ("4_7", 4, 4),
    ("221532", 221532, 1),
    ("223070", 223070, 1),
    ("223489_570", 223489, 82),
)


def load_lz4(lib_name):
    lib = ctypes.CDLL(lib_name)
    hc = lib.LZ4_compress_HC
    hc.restype = ctypes.c_int
    hc.argtypes = [ctypes.c_char_p, ctypes.c_char_p, ctypes.c_int, ctypes.c_int, ctypes.c_int]
    return hc


def lz4_comp(lz4_hc, data, cap=4096, lvl=12):
    src = ctypes.create_string_buffer(data, len(data))
    dst = ctypes.create_string_buffer(cap)
    r = lz4_hc(src, dst, len(data), cap, lvl)
    return r, (dst.raw[:r] if r > 0 else b"")


def segment(lz4_hc, data, maxlen=262144):
    """Greedy fixed-block segmentation: each extent compresses to <= 4096 bytes."""
    segs = []
    pos = 0
    total = len(data)
    while pos < total:
        rem = total - pos
        hi = min(rem, maxlen)
        lo = 1
        r, _ = lz4_comp(lz4_hc, data[pos : pos + min(rem, 4000)])
        if r <= 0:
            raise RuntimeError(f"cannot compress at offset {pos}")
        while lo < hi:
            mid = (lo + hi + 1) // 2
            r, _ = lz4_comp(lz4_hc, data[pos : pos + mid])
            if r > 0:
                lo = mid
            else:
                hi = mid - 1
        r, comp = lz4_comp(lz4_hc, data[pos : pos + lo])
        assert 0 < r <= 4096
        segs.append((pos, lo, comp))
        pos += lo
    return segs


def enc_entry(lo, typ):
    return (lo & 0xFFF) | ((typ & 3) << 12)


def nblk_walk(entries, i):
    """Port of kernel unpack_compacted_index() backward walk."""
    nblk = 1
    j = i
    while j > 0:
        j -= 1
        lo, t = entries[j]
        if t == 2:  # NONHEAD
            j -= lo
        if j >= 0:
            nblk += 1
    return nblk


def pack4b(entries, pblks, vcnt=2):
    n = len(entries)
    e = []
    for i in range(vcnt):
        if i < n:
            d = entries[i]
            if d["type"] == 2 and i == vcnt - 1:
                assert d["lo1"] is not None, "missing lookahead delta"
                lo = d["lo1"]
            elif d["type"] == 2:
                lo = d["lo0"]
            else:
                lo = d["c"]
            e.append((lo, d["type"]))
        else:
            e.append((0, 2))
    out = bytearray(8)
    struct.pack_into("<H", out, 0, enc_entry(e[0][0], e[0][1]))
    struct.pack_into("<H", out, 2, enc_entry(e[1][0], e[1][1]))
    heads = [i for i in range(n) if entries[i]["type"] == 1]
    base = None
    for idx in heads:
        nb = nblk_walk(e, idx)
        if base is None:
            base = pblks[idx] - nb
        assert base + nb == pblks[idx], f"pack4b pblk mismatch idx={idx}"
    if base is None:
        base = 0
    struct.pack_into("<I", out, 4, base & 0xFFFFFFFF)
    return bytes(out)


def pack2b(entries, pblks, vcnt=16):
    """16 entries -> 32-byte pack: 16 x 14-bit values LSB-first + u32 base."""
    assert len(entries) == vcnt
    got = []
    for i, d in enumerate(entries):
        if d["type"] == 2 and i == vcnt - 1:
            assert d["lo1"] is not None, "missing lookahead delta"
            lo = d["lo1"]
        elif d["type"] == 2:
            lo = d["lo0"]
        else:
            lo = d["c"]
        got.append((lo, d["type"]))
    buf = bytearray(28)
    for i, (lo, t) in enumerate(got):
        v = enc_entry(lo, t) & 0x3FFF
        off = 14 * i
        byte_i, shift = off // 8, off % 8
        val = v << shift
        nb = (shift + 14 + 7) // 8
        b = val.to_bytes(nb, "little")
        for k in range(nb):
            buf[byte_i + k] |= b[k]
    heads = [i for i, d in enumerate(entries) if d["type"] == 1]
    base = None
    for idx in heads:
        nb = nblk_walk(got, idx)
        if base is None:
            base = pblks[idx] - nb
        assert base + nb == pblks[idx], f"pack2b pblk mismatch idx={idx}"
    if base is None:
        base = 0
    return bytes(buf) + struct.pack("<I", base & 0xFFFFFFFF)


def build_index(extents, filesize, ebase2, advise):
    totalidx = (filesize + BS - 1) // BS
    heads = {}
    for start, pblk in extents:
        lcn, c = start // BS, start % BS
        assert lcn not in heads, f"two extents in same lcluster at {start}"
        heads[lcn] = (c, pblk)
    head_lcns = sorted(heads)
    anchors = sorted(set(head_lcns + ([totalidx - 1] if (filesize % BS) != 0 else [])))
    ents = [None] * totalidx
    for lcn in head_lcns:
        ents[lcn] = dict(type=1, c=heads[lcn][0], pblk=heads[lcn][1])
    for lcn in range(totalidx):
        if ents[lcn] is not None:
            continue
        if lcn == totalidx - 1 and (filesize % BS) != 0:
            ents[lcn] = dict(type=0, c=filesize % BS)
            continue
        i = bisect.bisect_right(head_lcns, lcn) - 1
        assert i >= 0
        hl = head_lcns[i]
        j = bisect.bisect_right(anchors, lcn)
        nl = anchors[j] if j < len(anchors) else None
        ents[lcn] = dict(type=2, lo0=(lcn - hl), lo1=((nl - lcn) if nl is not None else None), pblk=None)

    def pblk_for(lcn):
        return ents[lcn]["pblk"] if ents[lcn]["type"] == 1 else None

    c4 = (32 - (ebase2 % 32)) // 4
    if c4 == 8:
        c4 = 0
    c2 = ((totalidx - c4) // 16 * 16) if (advise & 1) else 0
    out = bytearray()
    for b in range(0, c4, 2):
        chunk = list(range(b, min(b + 2, c4)))
        out += pack4b([ents[c] for c in chunk], [pblk_for(c) for c in chunk], 2)
    if c2:
        assert c4 + c2 <= totalidx
        for b in range(c4, c4 + c2, 16):
            chunk = list(range(b, b + 16))
            out += pack2b([ents[c] for c in chunk], [pblk_for(c) for c in chunk], 16)
    for b in range(c4 + c2, totalidx, 2):
        chunk = list(range(b, min(b + 2, totalidx)))
        out += pack4b([ents[c] for c in chunk], [pblk_for(c) for c in chunk], 2)
    return bytes(out), totalidx


def write_block(f, pblk, content):
    assert len(content) <= BS
    blk = b"\x00" * (BS - len(content)) + content
    f.seek(pblk * BS)
    f.write(blk)


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        while True:
            b = f.read(1 << 20)
            if not b:
                break
            h.update(b)
    return h.hexdigest()


def export_blocks(stock_path, out_path, export_dir):
    os.makedirs(export_dir, exist_ok=True)
    with open(stock_path, "rb") as fs, open(out_path, "rb") as fm:
        for tag, blk, cnt in BLOCK_RANGES:
            fs.seek(blk * BS)
            sdata = fs.read(cnt * BS)
            fm.seek(blk * BS)
            mdata = fm.read(cnt * BS)
            with open(os.path.join(export_dir, f"stock_blk_{tag}.bin"), "wb") as o:
                o.write(sdata)
            with open(os.path.join(export_dir, f"blk_{tag}.bin"), "wb") as o:
                o.write(mdata)
            print(f"exported blk_{tag}.bin ({len(mdata)} B) sha256={hashlib.sha256(mdata).hexdigest()}")
        fs.seek(FEC_OFF)
        fec_data = fs.read(FEC_SZ)
        with open(os.path.join(export_dir, "fec_stock_192.bin"), "wb") as o:
            o.write(fec_data)
        print(f"exported fec_stock_192.bin ({len(fec_data)} B) sha256={hashlib.sha256(fec_data).hexdigest()}")


def main():
    ap = argparse.ArgumentParser(description="Build 11.0.0.192 FEC-defect v3 system image")
    ap.add_argument("--stock-img", required=True, help="Path to stock system_192_stock.img")
    ap.add_argument("--init-rc", required=True, help="Path to extracted stock /init.rc")
    ap.add_argument("--cil", required=True, help="Path to patched plat_sepolicy_v2.cil")
    ap.add_argument("--out-img", required=True, help="Output path for modified system image")
    ap.add_argument("--in-place", action="store_true", help="Modify --out-img in place without copying --stock-img")
    ap.add_argument("--export-blocks-dir", default="", help="Optional directory to export blk_*, stock_blk_*, fec_stock_192.bin")
    ap.add_argument("--liblz4", default="liblz4.so.1", help="liblz4 shared library name/path (default: liblz4.so.1)")
    args = ap.parse_args()

    lz4_hc = load_lz4(args.liblz4)

    if not args.in_place:
        out_dir = os.path.dirname(os.path.abspath(args.out_img))
        if out_dir:
            os.makedirs(out_dir, exist_ok=True)
        shutil.copyfile(args.stock_img, args.out_img)

    with open(args.init_rc, "rb") as fi:
        init_stock = fi.read()
    assert init_stock.count(INIT_ANCHOR) == 1, "expected unique init.rc anchor"
    init_mod = init_stock.replace(INIT_ANCHOR, INIT_ANCHOR + INIT_INJECT)
    print(f"init.rc: {len(init_stock)} -> {len(init_mod)} B")

    with open(args.cil, "rb") as fc:
        cil_mod = fc.read()
    print(f"plat_sepolicy.cil (v2): {len(cil_mod)} B")

    with open(args.out_img, "r+b") as f:
        # 1) /init.rc (blocks 2, 4..7)
        segs = segment(lz4_hc, init_mod)
        print("init extents:", len(segs), "comp:", [len(s[2]) for s in segs])
        assert len(segs) <= 4, f"init.rc needs more than 4 blocks: {len(segs)}"
        for k, (_, _, c) in enumerate(segs):
            write_block(f, 4 + k, c)
        idx, totalidx = build_index([(s[0], 4 + k) for k, s in enumerate(segs)], len(init_mod), 0x2BB8, 1)
        print(f"init index bytes={len(idx)} totalidx={totalidx} (expect 40/10)")
        assert len(idx) == 40 and totalidx == 10
        f.seek(0x2B80 + 8)
        f.write(struct.pack("<I", len(init_mod)))
        f.seek(0x2B80 + 16)
        f.write(struct.pack("<I", len(segs)))
        f.seek(0x2BB8)
        f.write(idx)

        # 2) /system/etc/selinux/plat_sepolicy.cil (blocks 223070, 223489..223570)
        segs2 = segment(lz4_hc, cil_mod)
        print("cil extents:", len(segs2))
        assert len(segs2) <= 82, f"CIL needs more than 82 blocks: {len(segs2)}"
        for k, (_, _, c) in enumerate(segs2):
            write_block(f, 223489 + k, c)
        idx2, totalidx2 = build_index([(s[0], 223489 + k) for k, s in enumerate(segs2)], len(cil_mod), 0xC00, 1)
        print(f"cil index bytes={len(idx2)} totalidx={totalidx2} (expect 1008/492)")
        assert len(idx2) == 1008 and totalidx2 == 492
        f.seek(0x3675EBA0 + 8)
        f.write(struct.pack("<I", len(cil_mod)))
        f.seek(0x3675EBA0 + 16)
        f.write(struct.pack("<I", len(segs2)))
        f.seek(0x3675EC00)
        f.write(idx2)

        # 3) Rename plat_sepolicy_and_mapping.sha256 -> sha257 (block 221532)
        blkoff = 221532 * BS
        f.seek(blkoff)
        dblk = bytearray(f.read(BS))
        nm = b"plat_sepolicy_and_mapping.sha256"
        p = dblk.find(nm)
        assert p >= 0 and dblk.count(nm) == 1
        assert dblk[p + len(nm) - 1 : p + len(nm)] == b"6"
        dblk[p + len(nm) - 1] = ord("7")
        f.seek(blkoff)
        f.write(bytes(dblk))
        print("renamed sha256->sha257 at block 221532 offset", hex(p))

        # 4) Zero FEC parity region (blocks 867455..874312)
        f.seek(FEC_OFF)
        left = FEC_SZ
        chunk = b"\x00" * (1 << 20)
        while left > 0:
            n = min(left, len(chunk))
            f.write(chunk[:n])
            left -= n
        print("FEC zeroed:", FEC_SZ, "B")
        f.flush()

    if args.export_blocks_dir:
        export_blocks(args.stock_img, args.out_img, args.export_blocks_dir)

    print("output sha256:", sha256_file(args.out_img))
    return 0


if __name__ == "__main__":
    sys.exit(main())
