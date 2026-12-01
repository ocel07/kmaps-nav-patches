package app.kmaps.patches.tmap

import app.kmaps.patches.shared.Constants.COMPATIBILITY_TMAP
import app.kmaps.patches.shared.Op
import app.kmaps.patches.shared.Site
import app.kmaps.patches.shared.applySites
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodeContext
import app.morphe.patcher.patch.deleteResource
import app.morphe.patcher.patch.listApkEntries
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceFile

/*
 * TMAP: high-rate GNSS (docs/tmap-rate-patch.md, docs/tmap/J_java.md).
 * Java side: open the 1 Hz gates so every gps fix reaches the engine. The native engine (libNavigationSDK.so)
 * counts fixes as seconds and is patched separately to count elapsed milliseconds (docs/tmap/N2_patch.md).
 *  J1  GpsProvider.requestUpdate: gps requested every 1000 ms -> 100 ms
 *  J3  LocationReliabilityChecker.isIrregularTime: gps fixes with < 4 satellites (tunnel, u-blox dead reckoning)
 *      were held to 1 Hz -> every gps fix is exempt from the interval check
 *  J4  V2FilterConfig.ignoreTimeAfterLocationReceived: 900 ms window after an accepted fix -> 80 ms
 *  J5  V2FilterConfig.maxConsecutiveReject: 20 rejections (= 20 s at 1 Hz) -> scaled to the gps rate
 *  J7  LocationPrioritySelector.selectBestLocation: equal priority kept the oldest queued fix -> newest
 *  J2  TmapNaviLocationManager.onLocationChanged: drop a fused fix while gps is flowing (extension UbxTmap.accept)
 *
 * Re-sign login (the patched APK is re-signed, so the SK T-ID login library's signature hash no longer matches
 * what T-ID registered and login is refused):
 *  S1  com.skt.tid.utils.Utils.getSignatures: return the original signing certificate (UbxTmap.signatures) so the
 *      hash in the authorize-request deviceInfo is computed from the original cert for any nonce (docs/tmap/J_java.md).
 */

private const val UT = "Lapp/kmaps/extension/tmap/UbxTmap;"
private const val LOC = "Lcom/skt/tmap/engine/navigation/location"

// J2 and S1 target app/library classes whose obfuscated names differ per app version, so each has one site per
// version (optional, required only in its own version). The anchor and ops are the same; only the class differs.
private val J2_ANCHOR = listOf(
    "move-object/from16 *, p0",
    "iget-object *, *, $LOC/TmapLocationManager;->context:Landroid/content/Context;",
)
private val J2_OPS = listOf(
    Op("I", 0, "invoke-static/range {p1 .. p1}, $UT->accept(Landroid/location/Location;)Z\nmove-result v0\nif-nez v0, :ubx_go\nreturn-void"),
)
private val J2_LABELS = mapOf("ubx_go" to ("K" to "0"))
// getSignatures reads the live SigningInfo; redirect it to the original certificate (the rest of the body becomes
// unreachable). getAppHashKey / getAppKeyHashValue both funnel through here, so every signature hash in the T-ID
// auth request is computed from the original cert.
private val S1_ANCHOR = listOf("const/high16 *, 0x8000000")
private val S1_OPS = listOf(
    Op("R", 0, "invoke-static {}, $UT->signatures()[Landroid/content/pm/Signature;\nmove-result-object {A0}\nreturn-object {A0}"),
)
private const val S1_DESC = "(Ljava/lang/String;Landroid/content/pm/PackageManager;)[Landroid/content/pm/Signature;"

internal val TMAP_SITES: List<Site> = listOf(
    Site(
        cls = "$LOC/GpsProvider;", note = "J1 gps 100 ms", desc = null, count = 1,
        anchor = listOf(
            "const-wide/16 *, 0x3e8",
            "const/4 *, 0x0",
            "invoke-virtual/range {*}, Landroid/location/LocationManager;->requestLocationUpdates(Ljava/lang/String;JFLandroid/location/LocationListener;Landroid/os/Looper;)V",
        ),
        ops = listOf(Op("R", 0, "const-wide/16 {A0}, 0x64")), labels = emptyMap(),
    ),
    Site(
        cls = "$LOC/LocationReliabilityChecker;", note = "J3 gps interval exempt", desc = "(Landroid/location/Location;)Z", count = 1,
        anchor = listOf(
            "invoke-static {*}, Lcom/skt/tmap/engine/navigation/util/TmapExtenstionKt;->getSatelliteCount(Landroid/location/Location;)I",
            "move-result *",
            "const/4 *, 0x4",
            "if-lt *, *, L",
        ),
        ops = listOf(Op("R", 2, "const/4 {A2}, 0x0")), labels = emptyMap(),
    ),
    Site(
        cls = "$LOC/V2FilterConfig;", note = "J4 ignore window 80 ms", desc = "()I", count = 2,   // getter + componentN of the data class
        anchor = listOf("iget *, *, $LOC/V2FilterConfig;->ignoreTimeAfterLocationReceived:I", "return *"),
        ops = listOf(Op("R", 0, "const/16 {A0}, 0x50")), labels = emptyMap(),
    ),
    Site(
        cls = "$LOC/V2FilterConfig;", note = "J5 max rejects per second", desc = "()I", count = 2,   // getter + componentN of the data class
        anchor = listOf("iget *, *, $LOC/V2FilterConfig;->maxConsecutiveReject:I", "return *"),
        ops = listOf(Op("I", 1, "invoke-static {{A0}}, $UT->perSecond(I)I\nmove-result {A0}")), labels = emptyMap(),
    ),
    Site(
        cls = "$LOC/LocationPrioritySelector;", note = "J7 newest of equal priority", count = 1,
        desc = "(Ljava/util/List;Z)Landroid/location/Location;",
        anchor = listOf(
            "invoke-virtual {*}, $LOC/LocationPrioritySelector\$LocationPriority;->getPriority(Z)I",
            "move-result *",
            "if-le *, *, L",
            "move-object *, *",
        ),
        // if-le a, b -> if-lt a, b: the original branch is skipped by the inserted code
        ops = listOf(Op("CF", 2, "if-lt {A2}, {B2}, :ubx_t\ngoto :ubx_n")),
        labels = mapOf("ubx_t" to ("T" to "2"), "ubx_n" to ("K" to "3")),
    ),
    // J2 TmapNaviLocationManager.onLocationChanged (extends TmapLocationManager): drop a fused fix while gps flows.
    // 11.8.4.4075 kept the SourceFile name (src:); 11.9.1.4179 R8 replaced it with a map id, so the obfuscated type
    // is used. Each site is optional and required only in its own version, so the other version skips it cleanly.
    Site(
        cls = "src:TmapNaviLocationManager.java", note = "J2 fused while gps", desc = "(Landroid/location/Location;)V",
        count = 1, anchor = J2_ANCHOR, ops = J2_OPS, labels = J2_LABELS, optional = true, requiredIn = setOf("11.8.4.4075"),
    ),
    Site(
        cls = "Lcom/skt/tmap/location/x;", note = "J2 fused while gps", desc = "(Landroid/location/Location;)V",
        count = 1, anchor = J2_ANCHOR, ops = J2_OPS, labels = J2_LABELS, optional = true, requiredIn = setOf("11.9.1.4179"),
    ),
    // S1 SK T-ID getSignatures: com.skt.tid.utils.Utils (11.8.4.4075) -> the Kotlin file-class UtilsKt (11.9.1.4179).
    Site(
        cls = "Lcom/skt/tid/utils/Utils;", note = "S1 original signing cert for T-ID login", desc = S1_DESC,
        count = 1, anchor = S1_ANCHOR, ops = S1_OPS, labels = emptyMap(), optional = true, requiredIn = setOf("11.8.4.4075"),
    ),
    Site(
        cls = "Lcom/skt/tid/utils/UtilsKt;", note = "S1 original signing cert for T-ID login", desc = S1_DESC,
        count = 1, anchor = S1_ANCHOR, ops = S1_OPS, labels = emptyMap(), optional = true, requiredIn = setOf("11.9.1.4179"),
    ),
)

@Suppress("unused")
private object TmapRes

private const val NAVSDK = "lib/arm64-v8a/libNavigationSDK.so"

// One byte-patch list per supported app version; the one whose sha256_in matches the bundled .so is used.
private val NAVSDK_LISTS = listOf("tmap/navsdk_11.9.1.4179.txt", "tmap/navsdk_11.8.4.4075.txt")

private fun sha256(b: ByteArray): String =
    java.security.MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

private fun hex(s: String): ByteArray = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }

/**
 * N2: time-weighted fix counters in the native engine libNavigationSDK.so (arm64). The byte list is built from
 * tools/tmap/src (cave code + branch stubs, docs/tmap/N2_patch.md); every entry is checked against the original
 * bytes, and the whole file against the expected input and output hashes.
 */
private fun patchNavigationSdk(log: (String) -> Unit) {
    if (listApkEntries(NAVSDK).isEmpty()) {
        throw PatchException("$NAVSDK not in the APK: patch the whole bundle (.apkm), not only base.apk")
    }
    val file = resourceFile(NAVSDK)
    val data = file.readBytes()
    val have = sha256(data)
    // pick the byte-patch list whose input hash matches this engine build (so one patch supports every app version)
    var list: List<String>? = null
    var head: Map<String, String>? = null
    for (res in NAVSDK_LISTS) {
        val lines = TmapRes::class.java.classLoader.getResourceAsStream(res)?.bufferedReader()?.readLines() ?: continue
        val h = lines.filter { !it.startsWith("#") }.associate { it.substringBefore(' ') to it.substringAfter(' ') }
        if (h["sha256_in"] == have) { list = lines; head = h; break }
    }
    if (list == null || head == null) throw PatchException("$NAVSDK: no byte-patch list for sha256 $have")
    var n = 0
    for (line in list) {
        val f = line.split(' ')
        if (line.startsWith("#") || f.size < 4 || f[0].toIntOrNull() == null) continue
        val off = f[0].toInt()
        val orig = hex(f[1])
        val new = hex(f[2])
        if (!data.copyOfRange(off, off + orig.size).contentEquals(orig)) throw PatchException("$NAVSDK: bytes at $off differ (${f[3]})")
        new.copyInto(data, off)
        n++
    }
    if (sha256(data) != head["sha256_out"]) throw PatchException("$NAVSDK: patched sha256 mismatch")
    file.writeBytes(data)
    log("ok $NAVSDK: $n entries (time-weighted counters), sha256 ${head["sha256_out"]!!.take(16)}")
    // the 32-bit engine is not patched: keep the app arm64-only so it never runs an unpatched engine with 10 Hz input
    val v7 = listApkEntries("lib/armeabi-v7a/")
    v7.forEach { deleteResource(it) }
    if (v7.isNotEmpty()) log("removed ${v7.size} armeabi-v7a libraries (arm64 only)")
}

@Suppress("unused")
val tmapHighRateGnssPatch = patch(
    name = "TMAP high-rate GNSS",
    description = "Lets every GNSS fix (up to 10 Hz) reach the navigation engine and makes the engine's per-fix " +
        "counters count elapsed time. Patch the whole APKM bundle; the result is arm64 only.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_TMAP)
    extendWith("extensions/tmap.mpe")
    execute {
        bytecodeContext.applySites(TMAP_SITES) { println("TMAP high-rate GNSS: $it") }
        patchNavigationSdk { println("TMAP high-rate GNSS: $it") }
    }
}
