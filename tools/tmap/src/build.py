"""Assemble and link the per-site patch blocks for one TMAP version into blocks_<VER>.json.

usage: build.py <original libNavigationSDK.so> <version>
  e.g. build.py .../11.9.1.4179/.../libNavigationSDK.so 11.9.1.4179
Reads patch_<VER>.s + defsyms_<VER>.txt, links at .text=0xf0000 so every label sits at its real file
offset, and writes blocks_<VER>.json (per-site new bytes + original bytes). NDK path via NDK_LLVM_BIN.
"""
import json, re, subprocess, sys, os
HERE = os.path.dirname(os.path.abspath(__file__))
BIN = os.environ.get("NDK_LLVM_BIN", r"C:\Apps\android-sdk\ndk\29.0.14206865\toolchains\llvm\prebuilt\windows-x86_64\bin")
SO = sys.argv[1]
VER = sys.argv[2]
PATCH_S = os.path.join(HERE, "patch_%s.s" % VER)
DEFSYMS = os.path.join(HERE, "defsyms_%s.txt" % VER)
BLOCKS = os.path.join(HERE, "blocks_%s.json" % VER)
BASE = 0xF0000

def run(*a):
    r = subprocess.run(a, capture_output=True, text=True)
    if r.returncode:
        print(r.stdout, r.stderr); sys.exit(1)
    return r.stdout

run(os.path.join(BIN, "clang.exe"), "--target=aarch64-linux-android30", "-c", PATCH_S, "-o", os.path.join(HERE, "patch.o"))
DEFS = ["--defsym=" + l.strip() for l in open(DEFSYMS) if l.strip()]
run(os.path.join(BIN, "ld.lld.exe"), *DEFS, "-static", "--no-pie", "-e", "_start", "--section-start=.text=0x%x" % BASE,
    os.path.join(HERE, "patch.o"), "-o", os.path.join(HERE, "patch.elf"))
syms = {}
for line in run(os.path.join(BIN, "llvm-nm.exe"), os.path.join(HERE, "patch.elf")).splitlines():
    p = line.split()
    if len(p) == 3:
        syms[p[2]] = int(p[0], 16)
# .text contents
hdr = run(os.path.join(BIN, "llvm-readelf.exe"), "-S", os.path.join(HERE, "patch.elf"))
m = re.search(r"\.text\s+PROGBITS\s+([0-9a-f]+)\s+([0-9a-f]+)\s+([0-9a-f]+)", hdr)
va, off, size = (int(x, 16) for x in m.groups())
assert va == BASE
elf = open(os.path.join(HERE, "patch.elf"), "rb").read()
text = elf[off:off + size]
orig = open(SO, "rb").read()
blocks = []
for name, start in sorted(syms.items(), key=lambda kv: kv[1]):
    if not name.startswith("b_"):
        continue
    end = syms["e_" + name[2:]]
    new = text[start - BASE:end - BASE]
    o = start  # file offset == VA in the RX segment
    blocks.append({"offset": o, "orig": orig[o:o + len(new)].hex(), "new": new.hex(), "label": name[2:]})
json.dump({"blocks": blocks, "syms": {k: v for k, v in syms.items()}}, open(BLOCKS, "w"), indent=1)
for b in blocks:
    print("%-8s 0x%06x len %4d" % (b["label"], b["offset"], len(b["new"]) // 2))
print("cave end 0x%x" % syms["e_cave"])
