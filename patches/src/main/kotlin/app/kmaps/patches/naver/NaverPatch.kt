package app.kmaps.patches.naver

import app.kmaps.patches.shared.Constants.COMPATIBILITY_NAVER_MAP
import app.kmaps.patches.shared.Op
import app.kmaps.patches.shared.Site
import app.kmaps.patches.shared.applySites
import app.morphe.patcher.patch.bytecodeContext
import app.morphe.patcher.patch.patch

/*
 * NAVER Map: GNSS fix rate up to 20 Hz for navigation.
 *  N1   location requests 1000 -> 125 ms (FusedLocationSource interval, SystemLocationSource minTime)
 *  N2   map matching per new fix through RateGate (extension) with time-weighted counters: NAVER_SITES
 *       (converted from the smali-text patch rate8v4, legacy/) + HAND_SITES below (code that moved or appeared in 6.11,
 *       and the 6.13 rewrites: coroutine runner timer, merged StopFilter, GpsItemValidator, used A2 detail counter)
 */

private const val RG = "Lcom/naver/maps/navi/mapmatching/RateGate;"
private const val MRC = "Lcom/naver/maps/navi/mapmatching/internal/routeMatching/reroute/internal/MergeRoadChecker;"
private const val RMR = "Lcom/naver/maps/navi/mapmatching/RealMapMatchingRunner;"
private const val TER = "Lcom/naver/maps/navi/v2/internal/remote/trafficevent/TrafficEventRepository;"
private const val MMLOC = "Lcom/naver/maps/navi/v2/shared/api/mapmatching/model/MMNaviLocation;"
private const val SUSPEND = "(Lkotlin/coroutines/Continuation;)Ljava/lang/Object;"
private const val GIV = "Lcom/naver/maps/navi/mapmatching/internal/gpsSelection/GpsItemValidator;"
private const val GIV_C = "(${MMLOC}Lcom/naver/maps/navi/mapmatching/internal/gpsSelection/GpsItemValidator\$MotionEvidence;)Z"

// Code that 6.13 rewrote: the old form must match in these versions, the new form in V613 (both are optional,
// so a version that has neither form is reported as "skip" rather than failing; check the log on a new version).
internal val UP_TO_612 = setOf("6.12.2.4", "6.11.2.2", "6.10.0.16")
internal val V613 = setOf("6.13.1.2")

internal val HAND_SITES: List<Site> = listOf(
    // N1: LocationRequest.setInterval(1000) in FusedLocationSource.<init>(Context) (method renamed by R8 per version)
    Site(
        cls = "Lcom/naver/map/core/common/location/FusedLocationSource;", note = "N1 setInterval", desc = "(Landroid/content/Context;)V", count = 1,
        anchor = listOf("const-wide/16 *, 0x3e8", "invoke-virtual {*}, Lcom/google/android/gms/location/LocationRequest;->*(J)Lcom/google/android/gms/location/LocationRequest;"),
        ops = listOf(Op("R", 0, "const-wide/16 {A0}, 0x7d")), labels = emptyMap(),
    ),
    // N1: LocationManager.requestLocationUpdates(provider, 1000, ...) in SystemLocationSource
    Site(
        cls = "Lcom/naver/map/core/common/location/SystemLocationSource;", note = "N1 minTime", desc = null, count = 1,
        anchor = listOf("const-wide/16 *, 0x3e8", "invoke-virtual/range {*}, Landroid/location/LocationManager;->requestLocationUpdates(Ljava/lang/String;JFLandroid/location/LocationListener;)V"),
        ops = listOf(Op("R", 0, "const-wide/16 {A0}, 0x7d")), labels = emptyMap(),
    ),
    // guide-B3: driving track (NaviStore <list>.add) at 1 Hz; the method holding it changed between versions and
    // the field is renamed by R8 (e1 in 6.11, g1 in 6.12)
    Site(
        cls = "Lcom/naver/map/core/navigation/NaviStore;", note = "B3 track", desc = null, count = 1,
        anchor = listOf(
            "if-eqz *, L",
            "iget-object *, *, Lcom/naver/map/core/navigation/NaviStore;->*:Ljava/util/List;",
            "invoke-virtual {*}, Lcom/naver/maps/navi/v2/shared/api/model/GuidePoint;->getLocation()Lcom/naver/maps/geometry/LatLng;",
            "move-result-object *",
            "invoke-interface {*}, Ljava/util/List;->add(Ljava/lang/Object;)Z",
        ),
        ops = listOf(Op("I", 1, "invoke-static {}, $RG->gateTrack()Z\nmove-result {A1}\nif-eqz {A1}, :rg_track")),
        labels = mapOf("rg_track" to ("T" to "0")),
    ),
    // MergeRoadChecker (new in 6.11): adjacent merge-road tracking, released after 2 misses / 5 skipped runs
    Site(
        cls = MRC, note = "M9 merge miss", desc = null, count = 1, optional = true, requiredIn = setOf("6.11.2.2"),
        anchor = listOf("add-int/lit8 v0, v0, 0x1", "iput v0, p0, $MRC->b:I", "const/4 v1, 0x2"),   // if-lt v0, v1 follows a const-string
        ops = listOf(Op("R", 0, "invoke-static {v0}, $RG->inc(I)I\nmove-result v0"), Op("R", 2, "const/16 v1, 0x7d0")),
        labels = emptyMap(),
    ),
    Site(
        cls = MRC, note = "M9 merge skip", desc = null, count = 1, optional = true, requiredIn = setOf("6.11.2.2"),
        anchor = listOf("add-int/lit8 v0, v0, 0x1", "iput v0, p0, $MRC->c:I", "const/4 v1, 0x5", "if-lt v0, v1, L"),
        ops = listOf(Op("R", 0, "invoke-static {v0}, $RG->inc(I)I\nmove-result v0"), Op("R", 2, "const/16 v1, 0x1388")),
        labels = emptyMap(),
    ),
    // R3 (6.13): the 1 s Handler runnable became a coroutine loop runTimer { delay(1000); tick() } -> poll every 50 ms
    Site(
        cls = RMR, note = "R3 poll", desc = SUSPEND, count = 1, optional = true, requiredIn = V613,
        anchor = listOf("const-wide/16 *, 0x3e8", "invoke-static {*}, Lkotlinx/coroutines/DelayKt;->*(JLkotlin/coroutines/Continuation;)Ljava/lang/Object;"),
        ops = listOf(Op("R", 0, "const-wide/16 {A0}, 0x32")),
        labels = emptyMap(),
    ),
    // R1 (6.13): tick() matches the latest snapshot (MapMatchingRunnerBase.i()) -> run it only for a new fix (RateGate);
    // a skipped poll returns Unit like tick() does when there is no guide point
    Site(
        cls = RMR, note = "R1 tick", desc = SUSPEND, count = 1, optional = true, requiredIn = V613,
        anchor = listOf(
            "invoke-virtual {p0}, Lcom/naver/maps/navi/mapmatching/MapMatchingRunnerBase;->*()Lcom/naver/maps/navi/v2/shared/api/mapmatching/model/MMGuidePoint;",
            "move-result-object *",
            "if-nez *, L",
        ),
        ops = listOf(
            Op(
                "I", 0,
                "invoke-virtual {p0}, Lcom/naver/maps/navi/mapmatching/MapMatchingRunnerBase;->a()Lcom/naver/maps/navi/mapmatching/LocationSnapshot;\n" +
                    "move-result-object {A1}\n" +
                    "invoke-static {{A1}}, $RG->shouldRun(Lcom/naver/maps/navi/mapmatching/LocationSnapshot;)Z\n" +
                    "move-result {A1}\n" +
                    "if-eqz {A1}, :rg_tick",
            ),
        ),
        labels = mapOf("rg_tick" to ("K" to "3")),
    ),
    // F1 (6.13): MobileStopFilter + AvnStopFilter -> StopFilter. The mobile 10-sample deque (filled on every run) is
    // StopFilter.j(…)'s last add -> 1 Hz gate as before. The AVN deques (AvnFrame) and the 5-sample distance-gated
    // deque are left alone, as in 6.12.
    Site(
        cls = "Lcom/naver/maps/navi/mapmatching/internal/locationBank/component/stopFilter/StopFilter;", note = "F1 stop buffer",
        desc = "(${MMLOC}Lcom/naver/maps/navi/mapmatching/internal/model/location/SelectedLocation;ZZ)V", count = 1,
        optional = true, requiredIn = V613,
        anchor = listOf(
            "iget-object *, p0, Lcom/naver/maps/navi/mapmatching/internal/locationBank/component/stopFilter/StopFilter;->*:Lkotlin/collections/ArrayDeque;",
            "const/16 *, 0xa",
            "invoke-static {*}, Lcom/naver/maps/navi/mapmatching/internal/locationBank/component/stopFilter/extensions/ArrayDequeExtensionsKt;->*(Lkotlin/collections/ArrayDeque;I${MMLOC})V",
        ),
        ops = listOf(Op("CF", 0, "invoke-static {}, $RG->gateStopBuf()Z\nmove-result {A1}\nif-eqz {A1}, :rg_nobuf")),
        labels = mapOf("rg_nobuf" to ("NEXT" to "return-void")),
    ),
    // guide-A2 (6.13): t(List) now compares its own counter (up to 6.12 it compared the w() counter and its own was
    // dead) -> that counter becomes ms too: += w, initial value ms(o()). Matching the dead counter in older
    // versions is harmless.
    Site(
        cls = TER, note = "A2 detail count", desc = "(Ljava/util/List;)Z", count = 1, optional = true, requiredIn = V613,
        anchor = listOf("add-int/2addr *, *", "iput *, p0, $TER->*:I"),
        ops = listOf(Op("R", 0, "invoke-static {{A0}}, $RG->inc(I)I\nmove-result {A0}")),
        labels = emptyMap(),
    ),
    Site(
        cls = TER, note = "A2 detail init", desc = null, count = 1, optional = true, requiredIn = V613,
        anchor = listOf("invoke-virtual {p0}, $TER->o()I", "move-result *", "iput *, p0, $TER->*:I"),
        ops = listOf(Op("I", 2, "invoke-static {{A1}}, $RG->ms(I)I\nmove-result {A1}")),
        labels = emptyMap(),
    ),
    // G7 (6.13, new GpsItemValidator): coordinate "frozen" = moved < 1.0 m since the previous fix while speed >= 10 km/h,
    // 3 runs in a row. 1 m per 1 s step: at 10 Hz every fix under 36 km/h moves < 1 m -> false COORDINATE_FROZEN
    // after 0.3 s. -> distance 1.0 * w/1000 m, counter += w, limit 3000 ms (same as the original at 1 Hz).
    Site(
        cls = GIV, note = "G7 frozen dist", desc = GIV_C, count = 1, optional = true, requiredIn = V613,
        anchor = listOf("const-wide/high16 v2, 0x3ff0000000000000", "cmpg-double p2, v0, v2"),
        ops = listOf(Op("I", 1, "invoke-static {v2, v3}, $RG->scale(D)D\nmove-result-wide v2")),
        labels = emptyMap(),
    ),
    Site(
        cls = GIV, note = "G7 frozen count", desc = GIV_C, count = 1, optional = true, requiredIn = V613,
        anchor = listOf("iget *, p0, $GIV->*:I", "add-int/2addr *, *"),
        ops = listOf(Op("R", 1, "invoke-static {{A1}}, $RG->inc(I)I\nmove-result {A1}")),
        labels = emptyMap(),
    ),
    Site(
        cls = GIV, note = "G7 frozen limit", desc = GIV_C, count = 1, optional = true, requiredIn = V613,
        anchor = listOf("const/4 *, 0x3", "if-lt *, *, L"),
        ops = listOf(Op("R", 0, "const/16 {A0}, 0xbb8")),
        labels = emptyMap(),
    ),
)

@Suppress("unused")
val naverHighRateGnssPatch = patch(
    name = "NAVER Map high-rate GNSS",
    description = "Runs map matching on every new GNSS fix (max 20 Hz) with time-weighted counters " +
        "and requests location updates every 125 ms.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_NAVER_MAP)
    extendWith("extensions/naver.mpe")
    execute {
        bytecodeContext.applySites(NAVER_SITES + HAND_SITES) { println("NAVER high-rate GNSS: $it") }
    }
}
