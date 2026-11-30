#!/usr/bin/env python3
"""Copy an ELF entry (library or executable) and every non-system library it needs, strip them, and
list their sizes. docs/designs/android-phase0-spike.md, item 23.

usage: collect-native-libs.py <ndk-bin> <abi> <entry> <out-dir> <libs-txt> <search-dir>...

<libs-txt> gets one tab-separated line per library: name, raw_bytes, gzip9_bytes, and "ICU" when
the name contains "icu" (any case). The entry itself is listed only when it is a library.
"""
import gzip
import os
import re
import shutil
import subprocess
import sys

SYSTEM = {"libc.so", "libm.so", "libdl.so", "liblog.so", "libandroid.so", "libz.so"}
MACHINE = {"arm64-v8a": "AArch64", "x86_64": "X86-64"}


def readelf(ndk_bin, *args):
    return subprocess.run([os.path.join(ndk_bin, "llvm-readelf"), *args],
                          check=True, capture_output=True, text=True).stdout


def needed(ndk_bin, path):
    return re.findall(r"\(NEEDED\)\s+Shared library: \[([^\]]+)\]", readelf(ndk_bin, "-d", path))


def machine(ndk_bin, path):
    m = re.search(r"Machine:\s+(.+)", readelf(ndk_bin, "-h", path))
    return m.group(1).strip() if m else ""


def find(name, dirs):
    for d in dirs:
        p = os.path.join(d, name)
        if os.path.isfile(p):
            return p
    return None


def main(argv):
    if len(argv) < 7:
        print(__doc__, file=sys.stderr)
        return 2
    ndk_bin, abi, entry, out_dir, libs_txt = argv[1:6]
    search = [d for d in argv[6:] if d and os.path.isdir(d)]
    want = MACHINE[abi]
    os.makedirs(out_dir, exist_ok=True)

    entry_is_lib = entry.endswith(".so")
    copied, queue, seen = [], [entry], set()
    while queue:
        src = queue.pop(0)
        name = os.path.basename(src)
        if name in seen:
            continue
        seen.add(name)
        got = machine(ndk_bin, src)
        if want not in got:
            print(f"error: {src} is {got!r}, expected {want}", file=sys.stderr)
            return 1
        dst = os.path.join(out_dir, name)
        shutil.copy2(src, dst)
        if src != entry or entry_is_lib:
            subprocess.run([os.path.join(ndk_bin, "llvm-strip"), "--strip-unneeded", dst], check=True)
            copied.append(dst)
        for lib in needed(ndk_bin, src):
            if lib in SYSTEM or lib in seen:
                continue
            path = find(lib, search)
            if not path:
                print(f"error: {lib} (needed by {name}) not found in {search}", file=sys.stderr)
                return 1
            queue.append(path)

    os.makedirs(os.path.dirname(libs_txt) or ".", exist_ok=True)
    with open(libs_txt, "w") as f:
        for path in sorted(copied):
            data = open(path, "rb").read()
            name = os.path.basename(path)
            mark = "\tICU" if "icu" in name.lower() else ""
            f.write(f"{name}\t{len(data)}\t{len(gzip.compress(data, 9))}{mark}\n")
    print(open(libs_txt).read(), end="")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
