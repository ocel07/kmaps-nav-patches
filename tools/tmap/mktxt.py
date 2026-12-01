"""Emit the patch resource navsdk_<VER>.txt (read by TmapPatch.kt) from navsdk_<VER>.json.

usage: mktxt.py <version>
Writes patches/src/main/resources/tmap/navsdk_<VER>.txt: a header (sha256_in / sha256_out / size) plus one
'offset orig_hex new_hex id' line per patch entry, offsets in decimal, sorted. The Kotlin patch checks each
original byte range and the whole-file input/output hashes against this list.
"""
import json, os, sys
HERE = os.path.dirname(os.path.abspath(__file__))
VER = sys.argv[1]
doc = json.load(open(os.path.join(HERE, "navsdk_%s.json" % VER), encoding="utf-8"))
out = os.path.join(HERE, "..", "..", "patches", "src", "main", "resources", "tmap", "navsdk_%s.txt" % VER)
lines = ["# generated from tools/tmap/navsdk_%s.json - libNavigationSDK.so (arm64) time-weighted patch" % VER,
         "sha256_in %s" % doc["sha256_in"],
         "sha256_out %s" % doc["sha256_out"],
         "size %d" % doc["size"]]
for p in sorted(doc["patches"], key=lambda p: p["offset"]):
    lines.append("%d %s %s %s" % (p["offset"], p["orig"], p["new"], p["id"]))
os.makedirs(os.path.dirname(out), exist_ok=True)
with open(out, "w", newline="\n") as f:
    f.write("\n".join(lines) + "\n")
print(out, len(doc["patches"]), "entries")
