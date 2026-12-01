"""Turn blocks_<VER>.json plus the ELF-header slot edits into ../navsdk_<VER>.json.

usage: mkjson.py <original libNavigationSDK.so> <version>
The slot is a zeroed 0x58 B region at the end of the last RW PT_LOAD; its p_memsz and the .bss section
header sh_size are grown by that amount. All ELF offsets are read from the file, so this works per version.
"""
import json, hashlib, os, struct, sys
HERE = os.path.dirname(os.path.abspath(__file__))
SO = sys.argv[1]
VER = sys.argv[2]
OUT = os.path.join(HERE, "..", "navsdk_%s.json" % VER)
orig = open(SO, "rb").read()
blocks = json.load(open(os.path.join(HERE, "blocks_%s.json" % VER)))["blocks"]

# label -> (patch id, description). Labels are version-specific (address-named); both versions coexist here.
DESC_11_8_4_4075 = {
    "f7c74": ("W", "CNaviModule::MapMatch: BL CRuntimeEnv::GetInstance -> BL cave_w (w = clamp(fix_ms - prev_ms, 1..1000))"),
    "f7f10": ("N2-10", "CNaviModule::MapMatch: route-track counter -> B cave_trk (time-based trigger, >= 900 ms retry gate)"),
    "f7fec": ("N2-10", "CNaviModule::MapMatch: flush when RG service ends -> B cave_flush (>= 900 ms retry gate)"),
    "f8c38": ("N2-10", "WriteRouteTrackFile: loop setup -> BL cave_wrinit (step ~3 s worth of entries), NOP"),
    "f8c48": ("N2-10", "WriteRouteTrackFile: SUB W9,W9,#3 -> SUB W9,W9,W28 (step)"),
    "f8cf4": ("N2-10", "WriteRouteTrackFile: CMP W9,#2 / ADD W10,W10,#3 -> CMP W9,W25 / ADD W10,W10,W28"),
    "f8d5c": ("N2-10", "WriteRouteTrackFile: STR WZR,[X20,#0x3E0] -> B cave_wrreset (also clears ms accumulator)"),
    "109674": ("N2-1", "ICalcMapMatching: tunnel speed hold ADD -> B cave_smooth (halving once per accumulated 1000 ms)"),
    "10967c": ("N2-1", "ICalcMapMatching: LSR W8,W8,#1 -> NOP (moved into cave_smooth)"),
    "10976c": ("N2-1", "ICalcMapMatching: MOV W3,#1000 -> BL stub_w3 (virtual GPS step = w ms)"),
    "109b98": ("N2-1", "MakeVirtualGPS: speed ramp cap 10 -> max(1, w/100) km/h per fix; BL stub_ramp, NOP"),
    "109dd0": ("N2-1", "MakeVirtualGPS: seconds += step/1000 -> new_ms/1000 - old_ms/1000 (BL stub_secs)"),
    "10e400": ("N2-5", "NcRouteMatchEX::SetGpsParsedData: int-truncated >=2 m odometer -> B cave_odo (rate gate + fractional carry)"),
    "10f7b8": ("N2-3", "NcRouteMatchEX::MapMatching: highway counter +1 cap 300 -> +w cap 300000 (B cave_hwinc)"),
    "10f7f0": ("N2-2", "NcRouteMatchEX::MapMatching: off-route counter +1 -> +w (B cave_off1)"),
    "10f868": ("N2-2", "NcRouteMatchEX::MapMatching: off-route counter +2 -> +2w (B cave_off2)"),
    "10f878": ("N2-2", "NcRouteMatchEX::MapMatching: CMP W8,#4 -> CMP W8,#4000"),
    "10f880": ("N2-2", "NcRouteMatchEX::MapMatching: CMP W8,#3 -> CMP W8,#3999"),
    "10fb74": ("N2-4", "NcRouteMatchEX::MapMatching: shadow-mode confirm (<=9 m per fix, 10 fixes) -> B cave_shade (d*100<w, 10000 ms)"),
    "110994": ("N2-3", "NcRouteMatchEX::CheckHighwayDrivingException -> B cave_hde (31000 ms, -5w / -(35-v)w)"),
    "1336dc": ("N2-7", "CSafeDriveInfomation::GetSDIInfo: mode-change debounce +1 / CMP #1 -> +w / CMP #1000"),
    "133fdc": ("N2-7", "CSafeDriveInfomation::GetSDIInfo: section-end grace +1 / CMP #2 -> +w / CMP #2000"),
    "139448": ("N2-9", "SectionSpeedMonitor::Update: BL SavePersistentState -> BL cave_save (>= 900 ms apart)"),
    "1427e4": ("N2-9", "SpeedCalculator::Update: INFO log (initial/shaded) -> BL cave_log1 (>= 900 ms apart)"),
    "142850": ("N2-9", "SpeedCalculator::Update: INFO log (Update: totalDist) -> BL cave_log2 (>= 900 ms apart)"),
    "cave": ("CAVE", "code cave over CRGServiceConfig::FileWriteDefaultConfig @0x15956c (no callers, 2680 B; 1072 B used)"),
}
DESC_11_9_1_4179 = {
    "f867c": ("W", "CNaviModule::MapMatch: BL CRuntimeEnv::GetInstance -> BL cave_w (w = clamp(fix_ms - prev_ms, 1..1000))"),
    "f8918": ("N2-10", "CNaviModule::MapMatch: route-track counter -> B cave_trk (time-based trigger, >= 900 ms retry gate)"),
    "f89f4": ("N2-10", "CNaviModule::MapMatch: flush when RG service ends -> B cave_flush (>= 900 ms retry gate)"),
    "f9640": ("N2-10", "WriteRouteTrackFile: loop setup -> BL cave_wrinit (step ~3 s worth of entries), NOP"),
    "f9650": ("N2-10", "WriteRouteTrackFile: SUB W9,W9,#3 -> SUB W9,W9,W28 (step)"),
    "f96fc": ("N2-10", "WriteRouteTrackFile: CMP W9,#2 / ADD W10,W10,#3 -> CMP W9,W25 / ADD W10,W10,W28"),
    "f9764": ("N2-10", "WriteRouteTrackFile: STR WZR,[X20,#0x3E0] -> B cave_wrreset (also clears ms accumulator)"),
    "10a088": ("N2-1", "ICalcMapMatching: tunnel speed hold ADD -> B cave_smooth (halving once per accumulated 1000 ms)"),
    "10a090": ("N2-1", "ICalcMapMatching: LSR W8,W8,#1 -> NOP (moved into cave_smooth)"),
    "10a180": ("N2-1", "ICalcMapMatching: MOV W3,#1000 -> BL stub_w3 (virtual GPS step = w ms)"),
    "10a5ac": ("N2-1", "MakeVirtualGPS: speed ramp cap 10 -> max(1, w/100) km/h per fix; BL stub_ramp, NOP"),
    "10a7e4": ("N2-1", "MakeVirtualGPS: seconds += step/1000 -> new_ms/1000 - old_ms/1000 (BL stub_secs)"),
    "10ee14": ("N2-5", "NcRouteMatchEX::SetGpsParsedData: int-truncated >=2 m odometer -> B cave_odo (rate gate + fractional carry)"),
    "1101cc": ("N2-3", "NcRouteMatchEX::MapMatching: highway counter +1 cap 300 -> +w cap 300000 (B cave_hwinc)"),
    "110204": ("N2-2", "NcRouteMatchEX::MapMatching: off-route counter +1 -> +w (B cave_off1)"),
    "11027c": ("N2-2", "NcRouteMatchEX::MapMatching: off-route counter +2 -> +2w (B cave_off2)"),
    "11028c": ("N2-2", "NcRouteMatchEX::MapMatching: CMP W8,#4 -> CMP W8,#4000"),
    "110294": ("N2-2", "NcRouteMatchEX::MapMatching: CMP W8,#3 -> CMP W8,#3999"),
    "110588": ("N2-4", "NcRouteMatchEX::MapMatching: shadow-mode confirm (<=9 m per fix, 10 fixes) -> B cave_shade (d*100<w, 10000 ms)"),
    "1113a8": ("N2-3", "NcRouteMatchEX::CheckHighwayDrivingException -> B cave_hde (31000 ms, -5w / -(35-v)w)"),
    "1343d4": ("N2-7", "CSafeDriveInfomation::GetSDIInfo: mode-change debounce +1 / CMP #1 -> +w / CMP #1000 (global counter)"),
    "134cd0": ("N2-7", "CSafeDriveInfomation::GetSDIInfo: section-end grace (this+0x328) +1 / CMP #2 -> +w / CMP #2000"),
    "13a2ac": ("N2-9", "SectionSpeedMonitor::Update: BL SavePersistentState -> BL cave_save (>= 900 ms apart)"),
    "143db0": ("N2-9", "SpeedCalculator::Update: INFO log (Update(shaded)) -> BL cave_log1 (>= 900 ms apart)"),
    "143e1c": ("N2-9", "SpeedCalculator::Update: INFO log (Update: totalDist) -> BL cave_log2 (>= 900 ms apart)"),
    "cave": ("CAVE", "code cave over CRGServiceConfig::FileWriteDefaultConfig @0x15abc4 (no callers, 2680 B; ~1072 B used)"),
}
DESC = dict(DESC_11_8_4_4075)
DESC.update(DESC_11_9_1_4179)

patches = []
for b in blocks:
    pid, desc = DESC[b["label"]]
    o = b["offset"]
    # the cave address is version-specific; derive its desc from the actual offset (the DESC entries share one label)
    if b["label"] == "cave":
        desc = "code cave over CRGServiceConfig::FileWriteDefaultConfig @0x%x (no callers, 2680 B; %d B used)" % (o, len(b["new"]) // 2)
    assert orig[o:o + len(b["new"]) // 2].hex() == b["orig"]
    patches.append({"id": pid, "offset": o, "orig": b["orig"], "new": b["new"], "desc": desc})

# ELF: grow the last RW PT_LOAD p_memsz by 0x58 for a zeroed slot at its current end VA; keep .bss sh_size consistent.
SLOT_SIZE = 0x58
assert orig[:4] == b"\x7fELF" and orig[4] == 2 and orig[5] == 1
e_phoff = struct.unpack_from("<Q", orig, 0x20)[0]
e_shoff = struct.unpack_from("<Q", orig, 0x28)[0]
e_phentsize, e_phnum = struct.unpack_from("<HH", orig, 0x36)
e_shentsize, e_shnum, e_shstrndx = struct.unpack_from("<HHH", orig, 0x3a)
last_rw = None
for i in range(e_phnum):
    off = e_phoff + i * e_phentsize
    p_type, p_flags, p_off, p_va, p_pa, p_fs, p_ms, p_al = struct.unpack_from("<IIQQQQQQ", orig, off)
    if p_type == 1 and (p_flags & 2):
        last_rw = (off, p_off, p_va, p_fs, p_ms, p_al)
phoff, p_offset, p_va, p_fs, p_ms, p_al = last_rw
memsz_off = phoff + 0x28
slot_va = p_va + p_ms
assert (slot_va + SLOT_SIZE + 0xFFF) // 0x1000 == (slot_va + 0xFFF) // 0x1000, "slot would grow memsz across a page"
assert p_offset % p_al == p_va % p_al
patches.append({"id": "SLOT", "offset": memsz_off, "orig": orig[memsz_off:memsz_off + 8].hex(),
                "new": struct.pack("<Q", p_ms + SLOT_SIZE).hex(),
                "desc": "last RW PT_LOAD p_memsz 0x%x -> 0x%x (zeroed slot 0x%x B at VA 0x%x, same 4 KB page)"
                        % (p_ms, p_ms + SLOT_SIZE, SLOT_SIZE, slot_va)})
# .bss section header sh_size (section headers do not affect loading; kept consistent)
shstr_off = struct.unpack_from("<Q", orig, e_shoff + e_shstrndx * e_shentsize + 0x18)[0]
bss_off = None
for i in range(e_shnum):
    off = e_shoff + i * e_shentsize
    sh_name = struct.unpack_from("<I", orig, off)[0]
    end = orig.index(b"\x00", shstr_off + sh_name)
    if orig[shstr_off + sh_name:end] == b".bss":
        bss_off = off
        break
shsz_off = bss_off + 0x20
old_sz = struct.unpack_from("<Q", orig, shsz_off)[0]
patches.append({"id": "SLOT", "offset": shsz_off, "orig": orig[shsz_off:shsz_off + 8].hex(),
                "new": struct.pack("<Q", old_sz + SLOT_SIZE).hex(),
                "desc": ".bss sh_size 0x%x -> 0x%x (section header only, cosmetic)" % (old_sz, old_sz + SLOT_SIZE)})

patches.sort(key=lambda p: p["offset"])
out = bytearray(orig)
for p in patches:
    n = bytes.fromhex(p["new"])
    out[p["offset"]:p["offset"] + len(n)] = n
doc = {
    "target": "lib/arm64-v8a/libNavigationSDK.so (split_config.arm64_v8a.apk)",
    "app": "com.skt.tmap.ku %s" % VER,
    "design": "time-weighted fix counters; see docs/tmap/N2_patch.md",
    "sha256_in": hashlib.sha256(orig).hexdigest(),
    "sha256_out": hashlib.sha256(out).hexdigest(),
    "size": len(orig),
    "slot": {"va": hex(slot_va), "size": SLOT_SIZE, "fields": {
        "0x00": "int64 last fix time ms (CNaviModule+0x2A8)", "0x08": "int32 w ms (1..1000)",
        "0x0c": "int32 tunnel smoothing accumulator", "0x10": "double odometer fraction total",
        "0x18": "double odometer fraction on-route", "0x20": "reserved", "0x28": "reserved",
        "0x30": "int64 last SavePersistentState", "0x38": "int64 last log1", "0x40": "int64 last log2",
        "0x48": "int32 route-track ms accumulator", "0x50": "int64 last route-track attempt"}},
    "patches": patches,
}
os.makedirs(os.path.dirname(OUT), exist_ok=True)
with open(OUT, "w", newline="\n") as f:
    json.dump(doc, f, indent=1)
    f.write("\n")
print(len(patches), doc["sha256_out"])
