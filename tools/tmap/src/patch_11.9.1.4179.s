// libNavigationSDK.so (TMAP 11.9.1.4179) time-weighted fix-rate patch.
// Linked at .text = 0xf0000 so that every label sits at its real file offset (== VA in the RX segment).
// Addresses re-derived from the 11.9.1.4179 arm64 .so (sha256 7df721f5...); design unchanged from 11.8.4.4075.
// Only structural change vs 11.8.4.4075: the SDI section-end grace counter moved from this+0x320 to this+0x328.
    // extern SLOT = 0x1e9780 (--defsym)
    .equ S_NOW,     0x00            // int64  last fix time (CNaviModule+0x2A8, ms)
    .equ S_W,       0x08            // int32  w = clamp(dt,1..1000) ms
    .equ S_SMACC,   0x0C            // int32  tunnel-speed smoothing 1 Hz accumulator
    .equ S_ODOT,    0x10            // double odometer fraction (total, +0x7CC)
    .equ S_ODOR,    0x18            // double odometer fraction (on-route, +0x7D0)
    .equ S_SAVE,    0x30            // int64  last SavePersistentState time
    .equ S_LOG1,    0x38            // int64  last SpeedCalculator "Update(shaded)" log
    .equ S_LOG2,    0x40            // int64  last SpeedCalculator "Update:" log
    .equ S_TRKT,    0x48            // int32  ms accumulated since last route-track write
    .equ S_TRKTRY,  0x50            // int64  last route-track write attempt
    // extern PLT_RTENV_GETINSTANCE = 0x1bbef0 (--defsym)
    // extern PLT_SAVEPERSIST = 0x1beb30 (--defsym)
    // extern PLT_LOG = 0x1bec90 (--defsym)
    .equ CAVE,                  0x15abc4   // CRGServiceConfig::FileWriteDefaultConfig (no callers)
    // extern T_f8934 = 0xf8934 (--defsym)   route-track write path
    // extern T_f893c = 0xf893c (--defsym)   route-track skip path
    // extern T_f9768 = 0xf9768 (--defsym)   WriteRouteTrackFile reset continuation
    // extern T_10a08c = 0x10a08c (--defsym) tunnel smooth return
    // extern T_10ee44 = 0x10ee44 (--defsym) odometer epilogue
    // extern T_110280 = 0x110280 (--defsym) off-route merge
    // extern T_1102ac = 0x1102ac (--defsym) highway counter continuation
    // extern T_1105ac = 0x1105ac (--defsym) shade state 0 (reset)
    // extern T_1105b0 = 0x1105b0 (--defsym) shade state 1
    // extern T_1105b8 = 0x1105b8 (--defsym) shade confirmed
    // extern T_134cec = 0x134cec (--defsym) SDI b.ge target
    // extern T_134d78 = 0x134d78 (--defsym) SDI b.lt target

    .equ BASE, 0xf0000
    .text
    .globl _start
_start:

// ---------------- in-place patch sites (ascending) ----------------
    .org 0xf867c - BASE
b_f867c:  bl   cave_w                    // CNaviModule::MapMatch: was BL CRuntimeEnv::GetInstance
e_f867c:
    .org 0xf8918 - BASE
b_f8918:  b    cave_trk                  // was LDR W8,[X19,#0x3F0] (route-track counter)
e_f8918:
    .org 0xf89f4 - BASE
b_f89f4:  b    cave_flush                // was CMP W1,#1 (flush when RG service ends)
e_f89f4:
    .org 0xf9640 - BASE
b_f9640:  bl   cave_wrinit               // was ADD W9,W25,#2
          nop                            // was SUB W10,W11,W25
e_f9640:
    .org 0xf9650 - BASE
b_f9650:  sub  w9, w9, w28               // was SUB W9,W9,#3
e_f9650:
    .org 0xf96fc - BASE
b_f96fc:  cmp  w9, w25                   // was CMP W9,#2
          add  w10, w10, w28             // was ADD W10,W10,#3
e_f96fc:
    .org 0xf9764 - BASE
b_f9764:  b    cave_wrreset              // was STR WZR,[X20,#0x3E0]
e_f9764:
    .org 0x10a088 - BASE
b_10a088: b    cave_smooth               // was ADD W8,W8,W23
e_10a088:
    .org 0x10a090 - BASE
b_10a090: nop                            // was LSR W8,W8,#1 (moved into cave_smooth)
e_10a090:
    .org 0x10a180 - BASE
b_10a180: bl   stub_w3                   // was MOV W3,#1000
e_10a180:
    .org 0x10a5ac - BASE
b_10a5ac: bl   stub_ramp                 // was CMP W9,#0xA
          nop                            // was MOV W10,#0xA
e_10a5ac:
    .org 0x10a7e4 - BASE
b_10a7e4: bl   stub_secs                 // was LSR X8,X8,#0x26 (ms/1000)
e_10a7e4:
    .org 0x10ee14 - BASE
b_10ee14: b    cave_odo                  // was FCVTZS W8,D0
e_10ee14:
    .org 0x1101cc - BASE
b_1101cc: b    cave_hwinc                // was CMP W8,#0x12C
e_1101cc:
    .org 0x110204 - BASE
b_110204: b    cave_off1                 // was ADD W8,W8,#1
e_110204:
    .org 0x11027c - BASE
b_11027c: b    cave_off2                 // was ADD W8,W8,#2
e_11027c:
    .org 0x11028c - BASE
b_11028c: cmp  w8, #4000                 // was CMP W8,#4
e_11028c:
    .org 0x110294 - BASE
b_110294: cmp  w8, #3999                 // was CMP W8,#3
e_110294:
    .org 0x110588 - BASE
b_110588: b    cave_shade                // was FCVTZS W8,D0
e_110588:
    .org 0x1113a8 - BASE
b_1113a8: b    cave_hde                  // CheckHighwayDrivingException entry
e_1113a8:
    .org 0x1343d4 - BASE
b_1343d4: bl   stub_sdib                 // was ADD W11,W9,#1
          cmp  w9, #1000                 // was CMP W9,#1
e_1343d4:
    .org 0x134cd0 - BASE
b_134cd0: bl   stub_sdia                 // LDR W9,[X20,#0x328]; W10 = W9 + w
          cmp  w8, w27
          str  w10, [x20, #0x328]
          b.ge T_134cec
          cmp  w9, #2000                 // was CMP W9,#2
          b.lt T_134d78
          nop
e_134cd0:
    .org 0x13a2ac - BASE
b_13a2ac: bl   cave_save                 // was BL SectionSpeedMonitor::SavePersistentState
e_13a2ac:
    .org 0x143db0 - BASE
b_143db0: bl   cave_log1                 // was BL __android_log_print (Update(shaded))
e_143db0:
    .org 0x143e1c - BASE
b_143e1c: bl   cave_log2                 // was BL __android_log_print (Update: totalDist)
e_143e1c:

// ---------------- code cave ----------------
    .org CAVE - BASE
b_cave:

// MapMatch hook: w = clamp(t - t_prev, 1..1000); backwards/first -> 1000; equal -> 1.
cave_w:
    ldr   x9, [x0, #0x2a8]
    adrp  x10, SLOT
    add   x10, x10, :lo12:SLOT
    ldr   x11, [x10, #S_NOW]
    str   x9, [x10, #S_NOW]
    sub   x9, x9, x11
    mov   x11, #1000
    cmp   x9, x11
    csel  x9, x9, x11, ls
    cmp   x9, #0
    csinc x9, x9, xzr, ne
    str   w9, [x10, #S_W]
    b     PLT_RTENV_GETINSTANCE

// N2-1: virtual GPS step = w
stub_w3:
    adrp  x16, SLOT
    add   x16, x16, :lo12:SLOT
    ldr   w3, [x16, #S_W]
    ret

// N2-1: speed ramp cap = max(1, w/100) km/h per fix (10 km/h per second)
stub_ramp:
    adrp  x16, SLOT
    add   x16, x16, :lo12:SLOT
    ldr   w10, [x16, #S_W]
    mov   w16, #100
    udiv  w10, w10, w16
    cmp   w10, #1
    csinc w10, w10, wzr, hs
    cmp   w9, w10
    ret

// N2-1: seconds field += new_ms/1000 - old_ms/1000 (X27 = new ms, W21 = step)
stub_secs:
    mov   x16, #1000
    sdiv  x17, x27, x16
    sub   x8, x27, w21, uxtw
    sdiv  x8, x8, x16
    sub   x8, x17, x8
    ret

// N2-1: tunnel speed hold (max+cur)/2 applied once per accumulated second
cave_smooth:
    adrp  x16, SLOT
    add   x16, x16, :lo12:SLOT
    ldr   w17, [x16, #S_W]
    ldr   w9, [x16, #S_SMACC]
    add   w9, w9, w17
    cmp   w9, #1000
    b.lt  1f
    sub   w9, w9, #1000
    add   w8, w8, w23
    lsr   w8, w8, #1
1:  str   w9, [x16, #S_SMACC]
    b     T_10a08c

// N2-5: odometer. total: rate gate d/(w/1000) >= 2 m/s, on-route: >= 1 m/s; fractional carry.
cave_odo:
    fcmp  d0, d0
    b.vs  9f
    adrp  x16, SLOT
    add   x16, x16, :lo12:SLOT
    ldr   w9, [x16, #S_W]
    ucvtf d1, w9
    mov   w10, #500
    ucvtf d2, w10
    fmul  d2, d0, d2
    fcmp  d2, d1
    b.lt  1f
    ldr   d3, [x16, #S_ODOT]
    fadd  d3, d3, d0
    fcvtms w8, d3
    scvtf d2, w8
    fsub  d3, d3, d2
    str   d3, [x16, #S_ODOT]
    ldr   w9, [x19, #0x7cc]
    add   w9, w9, w8
    str   w9, [x19, #0x7cc]
1:  ldr   w9, [x19, #0x170]
    cmp   w9, #2
    b.ne  9f
    mov   w10, #1000
    ucvtf d2, w10
    fmul  d2, d0, d2
    fcmp  d2, d1
    b.lt  9f
    ldr   d3, [x16, #S_ODOR]
    fadd  d3, d3, d0
    fcvtms w8, d3
    scvtf d2, w8
    fsub  d3, d3, d2
    str   d3, [x16, #S_ODOR]
    ldr   w9, [x19, #0x7d0]
    add   w9, w9, w8
    str   w9, [x19, #0x7d0]
9:  b     T_10ee44

// N2-3: highway exception counter += w, cap 300000 ms
cave_hwinc:
    adrp  x16, SLOT
    add   x16, x16, :lo12:SLOT
    ldr   w9, [x16, #S_W]
    add   w8, w8, w9
    mov   w9, #0x93e0
    movk  w9, #0x4, lsl #16
    cmp   w8, w9
    csel  w8, w8, w9, lt
    str   w8, [x19, #0x988]
    b     T_1102ac

// N2-2: off-route counter += w / += 2w
cave_off1:
    adrp  x16, SLOT
    add   x16, x16, :lo12:SLOT
    ldr   w16, [x16, #S_W]
    add   w8, w8, w16
    b     T_110280
cave_off2:
    adrp  x16, SLOT
    add   x16, x16, :lo12:SLOT
    ldr   w16, [x16, #S_W]
    add   w8, w8, w16, lsl #1
    b     T_110280

// N2-4: shadow-mode route confirm. count phase: d*100 < w (<10 m/s per-second distance);
//       hold phase (>=10000 ms): absolute d < 10 m from stale reference. count += w, confirm at >=10000 ms.
cave_shade:
    ldr   w8, [x19, #0x4d0]
    adrp  x16, SLOT
    add   x16, x16, :lo12:SLOT
    ldr   w9, [x16, #S_W]
    mov   w10, #10000
    cmp   w8, w10
    b.ge  2f
    fmov  d1, #10.0
    fmul  d2, d0, d1
    fmul  d2, d2, d1
    ucvtf d1, w9
    fcmp  d2, d1
    b.ge  8f
    b     3f
2:  fmov  d1, #10.0
    fcmp  d0, d1
    b.ge  8f
3:  add   w8, w8, w9
    str   w8, [x19, #0x4d0]
    cmp   w8, w10
    b.lt  T_1105b0
    b     T_1105b8
8:  b     T_1105ac

// N2-3: NcRouteMatchEX::CheckHighwayDrivingException, ms version (31000 ms, -5w or -(35-speed)w)
cave_hde:
    ldr   w8, [x0, #0x2c8]
    orr   w8, w8, #2
    cmp   w8, #3
    b.ne  8f
    ldr   w8, [x0, #0x988]
    mov   w9, #31000
    cmp   w8, w9
    b.lt  8f
    adrp  x16, SLOT
    add   x16, x16, :lo12:SLOT
    ldr   w16, [x16, #S_W]
    ldr   s0, [x0, #0x524]
    mov   w9, #3
    str   w9, [x0, #0x170]
    fcmp  s0, #0.0
    b.ls  5f
    fmov  s1, #30.0
    fcmp  s0, s1
    b.gt  5f
    movz  w9, #0xc20c, lsl #16
    fmov  s1, w9
    fadd  s0, s0, s1
    ucvtf s1, w16
    fmul  s0, s0, s1
    scvtf s2, w8
    fadd  s0, s0, s2
    fcvtzs w8, s0
    b     6f
5:  add   w9, w16, w16, lsl #2
    sub   w8, w8, w9
6:  str   w8, [x0, #0x988]
    ret
8:  str   wzr, [x0, #0x988]
    ret

// N2-7a / N2-7b: SDI section debounce counters += w (section-end grace counter moved to this+0x328)
stub_sdia:
    ldr   w9, [x20, #0x328]
    adrp  x16, SLOT
    add   x16, x16, :lo12:SLOT
    ldr   w16, [x16, #S_W]
    add   w10, w9, w16
    ret
stub_sdib:
    adrp  x16, SLOT
    add   x16, x16, :lo12:SLOT
    ldr   w16, [x16, #S_W]
    add   w11, w9, w16
    ret

// N2-9: SavePersistentState at most once per 900 ms (X1 = time ms)
cave_save:
    adrp  x16, SLOT
    add   x16, x16, :lo12:SLOT
    ldr   x17, [x16, #S_SAVE]
    sub   x17, x1, x17
    cmp   x17, #900
    b.lo  1f
    str   x1, [x16, #S_SAVE]
    b     PLT_SAVEPERSIST
1:  ret

// N2-9: per-call INFO logs at most once per 900 ms of fix time
cave_log1:
    adrp  x16, SLOT
    add   x16, x16, :lo12:SLOT
    ldr   x17, [x16, #S_LOG1]
    ldr   x16, [x16, #S_NOW]
    sub   x17, x16, x17
    cmp   x17, #900
    b.lo  1f
    adrp  x17, SLOT
    add   x17, x17, :lo12:SLOT
    str   x16, [x17, #S_LOG1]
    b     PLT_LOG
1:  mov   w0, #0
    ret
cave_log2:
    adrp  x16, SLOT
    add   x16, x16, :lo12:SLOT
    ldr   x17, [x16, #S_LOG2]
    ldr   x16, [x16, #S_NOW]
    sub   x17, x16, x17
    cmp   x17, #900
    b.lo  1f
    adrp  x17, SLOT
    add   x17, x17, :lo12:SLOT
    str   x16, [x17, #S_LOG2]
    b     PLT_LOG
1:  mov   w0, #0
    ret

// N2-10: route-track write trigger. N = fixes since last write (cap 1200 < queue 1240),
//        T += w; write when T >= [this+0x3F0]*1000 (210 s) or N reaches 1200; attempts >= 900 ms apart.
cave_trk:
    adrp  x16, SLOT
    add   x16, x16, :lo12:SLOT
    ldr   w9, [x16, #S_W]
    ldr   w10, [x16, #S_TRKT]
    add   w10, w10, w9
    str   w10, [x16, #S_TRKT]
    add   w1, w1, #1
    mov   w11, #1200
    cmp   w1, w11
    csel  w1, w1, w11, lt
    str   w1, [x19, #0x3e0]
    b.ge  1f
    ldr   w8, [x19, #0x3f0]
    mov   w11, #1000
    mul   w8, w8, w11
    cmp   w10, w8
    b.lt  9f
1:  ldr   x9, [x16, #S_NOW]
    ldr   x10, [x16, #S_TRKTRY]
    sub   x10, x9, x10
    cmp   x10, #900
    b.lo  9f
    str   x9, [x16, #S_TRKTRY]
    b     T_f8934
9:  b     T_f893c

cave_flush:
    cmp   w1, #1
    b.lt  9f
    adrp  x16, SLOT
    add   x16, x16, :lo12:SLOT
    ldr   x9, [x16, #S_NOW]
    ldr   x10, [x16, #S_TRKTRY]
    sub   x10, x9, x10
    cmp   x10, #900
    b.lo  9f
    str   x9, [x16, #S_TRKTRY]
    b     T_f8934
9:  b     T_f893c

// WriteRouteTrackFile loop setup: step s = max(1, ceil(N/B), round(3000*N/T)) entries (~3 s apart).
// in: W25 = N, X20 = this. out: W28 = s, W9 = N+s-1, W10 = 1-N, W25 = s-1 (loop bound).
cave_wrinit:
    adrp  x16, SLOT
    add   x16, x16, :lo12:SLOT
    ldr   w17, [x16, #S_TRKT]
    mov   w9, #3000
    mul   w9, w25, w9
    add   w9, w9, w17, lsr #1
    udiv  w9, w9, w17
    ldr   w10, [x20, #0x3f0]
    add   w17, w25, w10
    sub   w17, w17, #1
    udiv  w17, w17, w10
    cmp   w9, w17
    csel  w9, w9, w17, hi
    cmp   w9, #1
    csinc w28, w9, wzr, hs
    add   w9, w25, w28
    sub   w9, w9, #1
    mov   w10, #1
    sub   w10, w10, w25
    sub   w25, w28, #1
    ret

cave_wrreset:
    str   wzr, [x20, #0x3e0]
    adrp  x16, SLOT
    add   x16, x16, :lo12:SLOT
    str   wzr, [x16, #S_TRKT]
    b     T_f9768
e_cave:
