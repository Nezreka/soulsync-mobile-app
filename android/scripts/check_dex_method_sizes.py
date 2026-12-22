#!/usr/bin/env python3
"""fail when an app method gets too big for the shield's compiler.

Android's compiler skips every method over 10,000 dex code units, on every
device, and says nothing ("huge method" in ART): it runs interpreted, always.
Home at 10,450 took 330 ms to come back to on the shield (Dec 21). the message
at ~20k ("exceeds compiler instruction limit") is a second, later limit, and
going by that one let Home, the guide and the video player through. this reads
every classes*.dex in the apk with dexdump and fails past the limit. to split a
page, wrap a stretch of it in Part { } (Part.kt).

usage: check_dex_method_sizes.py <apk> [--limit 9500] [--dexdump path] [--workdir dir]
dexdump defaults to $ANDROID_HOME/build-tools/<latest>/dexdump
"""
import argparse
import glob
import os
import re
import subprocess
import sys
import tempfile
import zipfile

PREFIXES = ("Lnet/ssync/app/", "Lnet/ssync/player/")


def find_dexdump():
    home = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not home:
        sys.exit("no ANDROID_HOME: pass --dexdump")
    def ver(p):
        return [int(x) if x.isdigit() else 0 for x in re.split(r"[.-]", os.path.basename(os.path.dirname(p)))]
    found = sorted(glob.glob(os.path.join(home, "build-tools", "*", "dexdump*")), key=ver)
    if not found:
        sys.exit("no dexdump under " + home + "/build-tools")
    return found[-1]


def methods(dexdump, dex):
    # run beside the file with a relative name (a windows dexdump can't read a wsl path)
    out = subprocess.run([dexdump, os.path.basename(dex)], cwd=os.path.dirname(dex), capture_output=True, check=True).stdout.decode("utf-8", "replace")
    cls = name = None
    for line in out.splitlines():
        s = line.strip()
        if s.startswith("#") and "(in L" in s:
            cls = s[s.index("(in ") + 4 : -1]
            name = None
        elif s.startswith("name") and cls:
            name = s.split(":", 1)[1].strip().strip("'")
        elif s.startswith("insns size") and cls and name:
            yield int(s.split(":", 1)[1].split()[0]), cls, name


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("apk")
    ap.add_argument("--limit", type=int, default=9500)
    ap.add_argument("--dexdump")
    ap.add_argument("--workdir", help="where the dex files are unpacked (default: a temp dir)")
    a = ap.parse_args()
    dexdump = a.dexdump or find_dexdump()
    found = []
    with tempfile.TemporaryDirectory(dir=a.workdir) as tmp:
        with zipfile.ZipFile(a.apk) as z:
            dexes = [n for n in z.namelist() if re.fullmatch(r"classes\d*\.dex", n)]
            for n in dexes:
                z.extract(n, tmp)
        for n in sorted(dexes):
            for size, cls, name in methods(dexdump, os.path.join(tmp, n)):
                if cls.startswith(PREFIXES):
                    found.append((size, cls, name))
    if not found:
        sys.exit("no net.ssync methods found: wrong apk?")
    found.sort(reverse=True)
    print(f"biggest methods (limit {a.limit} code units):")
    for size, cls, name in found[:5]:
        print(f"  {size:6d}  {cls[1:-1].replace('/', '.')}.{name}")
    over = [m for m in found if m[0] > a.limit]
    if over:
        print(f"\n{len(over)} method(s) over {a.limit}: the shield won't compile them (split the function)")
        for size, cls, name in over:
            print(f"  {size:6d}  {cls[1:-1].replace('/', '.')}.{name}")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
