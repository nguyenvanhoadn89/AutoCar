package vn.autocar.headunit

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [23], application = android.app.Application::class)
class LogicTest {
    private val osrm = """{"code":"Ok","routes":[{"distance":2000,"duration":200,
        "geometry":{"coordinates":[[105.0,21.0],[105.0,21.009],[105.0096,21.009]]},
        "legs":[{"steps":[
          {"distance":1000,"name":"Phố A","maneuver":{"type":"depart"}},
          {"distance":1000,"name":"Phố B","maneuver":{"type":"turn","modifier":"right"}},
          {"distance":0,"name":"","maneuver":{"type":"arrive"}}]}]}]}"""

    @Test fun routeProgressPointsToNextTurn() {
        val r = Route.fromOsrm(osrm)!!
        assertEquals(2000.0, r.length, 20.0)
        val start = r.progress(LatLon(21.0045, 105.0))
        assertEquals("Rẽ phải vào Phố B", start.next!!.text)
        assertEquals(500.0, start.toNext, 15.0)
        assertEquals(0.0, start.offRoute, 1.0)
        val after = r.progress(LatLon(21.009, 105.0048), start.along)
        assertEquals("Đến nơi", after.next!!.text)
        assertEquals(500.0, after.remaining, 15.0)
        assertEquals(50.0, after.remainingSec, 2.0)
        assertTrue(r.progress(LatLon(21.0, 105.0096)).offRoute > 900)
    }

    @Test fun outAndBackRouteDoesNotJumpToReturnLeg() {
        val r = Route(listOf(LatLon(21.0, 105.0), LatLon(21.05, 105.0), LatLon(21.0, 105.0)), emptyList(), 100.0)
        assertEquals(r.length - 1112, r.progress(LatLon(21.01, 105.0), 10_000.0).along, 30.0)
    }

    @Test fun roadAheadBendsWhereTheRouteTurns() {
        val r = Route.fromOsrm(osrm)!!
        assertEquals(90, r.steps[1].angle)
        val p = r.ahead(r.length / 2 - 60, 60, 3f) // còn 60 m tới chỗ rẽ phải
        fun x(i: Int) = p[i * 2]
        fun y(i: Int) = p[i * 2 + 1]
        assertEquals(0f, x(Route.BEHIND), 0.1f); assertEquals(0f, y(Route.BEHIND), 0.1f)
        assertEquals(0f, x(12), 0.5f); assertEquals(30f, y(12), 1f)
        assertTrue("phải rẽ sang phải", x(59) > 90); assertEquals(60f, y(59), 5f)
        // Cuối tuyến: đường kéo thẳng ra, không dồn vào một điểm.
        val end = r.ahead(r.length, 30, 3f)
        assertEquals(27f * 3, end[29 * 2 + 1], 2f)
    }

    @Test fun tellsWhetherPhoneMusicPassesTheEq() {
        assertEquals(EqPath.PHONE, EqPath.of(phonePlaying = true, soundActive = true))
        assertEquals(EqPath.BYPASS, EqPath.of(phonePlaying = true, soundActive = false))
        assertEquals(EqPath.SOUND, EqPath.of(phonePlaying = false, soundActive = true))
        assertEquals(EqPath.SILENT, EqPath.of(phonePlaying = false, soundActive = false))
    }

    /** Test chạy trên Java mới nên không lộ lỗi này: trên Android 6, sắp xếp CopyOnWriteArrayList (map.overlays) làm app văng. */
    @Test fun neverSortsMapOverlays() {
        val bad = java.io.File("src/main/kotlin").walk().filter { it.extension == "kt" }
            .flatMap { f -> f.readLines().filter { Regex("overlays\\.(sort|reverse|shuffle|replaceAll)").containsMatchIn(it) } }.toList()
        assertEquals(emptyList<String>(), bad)
    }

    @Test fun startupSurvivesBrokenHardware() {
        attempt("thiếu thư viện") { throw UnsatisfiedLinkError("conscrypt_jni") }
        attempt("thiếu lớp") { throw NoClassDefFoundError("x") }
        attempt("dịch vụ hỏng") { throw SecurityException("x") }
    }

    @Test fun crashReportStartsWithRootCause() {
        com.nhaceq.app.Diag.note("trình phát lỗi 403")
        val lines = Crash.report(RuntimeException("ngoài", IllegalStateException("gốc"))).lines()
        assertTrue(lines.indexOfFirst { it.endsWith("trình phát lỗi 403") } in 3 until lines.indexOf("java.lang.RuntimeException: ngoài"))
        assertTrue(lines[0].startsWith("AutoCar ")); assertEquals("java.lang.IllegalStateException: gốc", lines[2])
    }

    @Test fun tunnelByLostGps() {
        val t = TunnelDetector()
        assertFalse(t.inside(100_000)) // chưa từng có GPS
        for (s in 1..10L) t.onFix(s * 1000, 15f)
        assertFalse(t.inside(13_000)); assertTrue(t.inside(14_500))
        t.restart(); assertTrue("đổi màu tạo lại màn hình, không được quên đang ở trong hầm", t.inside(15_000))
        t.onFix(40_000, 15f); assertTrue(t.inside(40_100)) // một điểm GPS lẻ chưa phải ra hầm
        t.onFix(41_000, 15f); t.onFix(42_000, 15f); assertFalse(t.inside(42_100))
        t.restart(); assertFalse("vừa quay lại từ app khác", t.inside(90_000))
        t.onFix(100_000, 0f); assertFalse("đỗ xe mất GPS", t.inside(200_000))
    }

    @Test fun tunnelByLightSensor() {
        val stuck = TunnelDetector(); stuck.onLight(1_000, 0f); assertFalse(stuck.inside(60_000)) // cảm biến hỏng
        val t = TunnelDetector()
        t.onLight(1_000, 5_000f); t.onLight(10_000, 10f)
        assertFalse(t.inside(11_000)); t.onLight(11_500, 4_000f); assertFalse(t.inside(20_000)) // bóng cầu vượt
        t.onLight(30_000, 10f); assertTrue(t.inside(32_500))
        t.onLight(33_000, 90f); assertTrue(t.inside(40_000)) // đèn trong hầm
        t.onLight(50_000, 3_000f); assertFalse(t.inside(52_500))
    }

    @Test fun missingRouteIsNull() = assertNull(Route.fromOsrm("""{"code":"NoRoute"}"""))

    @Test fun formatsForVietnameseDrivers() {
        assertEquals("350 m", Route.formatDistance(351.0))
        assertEquals("1,2 km", Route.formatDistance(1_240.0))
        assertEquals("1,0 km", Route.formatDistance(998.0))
        assertEquals("12 km", Route.formatDistance(12_100.0))
        assertEquals("1 giờ 5 phút", Route.formatDuration(3_900.0))
    }

    @Test fun parsesSearchResults() {
        val p = MapService.parsePlaces("""[{"name":"Hồ Gươm","display_name":"Hồ Gươm, Hoàn Kiếm, Hà Nội","lat":"21.02","lon":"105.85"},
            {"name":"","display_name":"1, Tràng Tiền","lat":"21.0","lon":"105.0"}]""")
        assertEquals(Place("Hồ Gươm", "Hoàn Kiếm, Hà Nội", LatLon(21.02, 105.85)), p[0])
        assertEquals(Place("1", "Tràng Tiền", LatLon(21.0, 105.0)), p[1])
        assertThrows(java.io.IOException::class.java) { MapService.parsePlaces("<html>") }
    }

    @Test fun parsesRoadNames() {
        assertEquals("Đường Bạch Đằng", MapService.parseRoad("""{"code":"Ok","waypoints":[{"name":"Đường Bạch Đằng","distance":4.2}]}"""))
        assertNull(MapService.parseRoad("""{"code":"Ok","waypoints":[{"name":"","distance":4.2}]}"""))
        assertNull("bãi đỗ xa đường", MapService.parseRoad("""{"code":"Ok","waypoints":[{"name":"Đường X","distance":180}]}"""))
        assertEquals("Đường Y", MapService.parseAddress("""{"address":{"road":"Đường Y","city":"Đà Nẵng"}}"""))
        assertNull(MapService.parseAddress("""{"error":"Unable to geocode"}"""))
        assertThrows(java.io.IOException::class.java) { MapService.parseRoad("<html>") }
    }

    @Test fun picksNewerReleaseWithApk() {
        assertTrue(Release.isNewer("1.10", "1.9")); assertFalse(Release.isNewer("1.0", "1.0")); assertTrue(Release.isNewer("1.0.1", "1.0"))
        val r = Release.parse("""{"tag_name":"v1.2","body":null,"assets":[{"name":"a.txt"},{"name":"AutoCar-1.2.apk","size":9,"digest":"sha256:ab","browser_download_url":"https://x"}]}""")!!
        assertEquals(listOf("1.2", "", "ab"), listOf(r.version, r.notes, r.sha256))
        assertNull(Release.parse("""{"tag_name":"v1","assets":[]}"""))
    }

    /** EQ 10 băng quy về đầu xe chỉ có 5 băng tần. */
    @Test fun eqCurveFitsHeadUnitBands() {
        val flat = com.nhaceq.app.eq.EqConfig.flat()
        val c = flat.withGains(floatArrayOf(6f, 6f, 0f, 0f, 0f, 0f, 4f, 0f, 0f, -3f))
        assertEquals(6f, EqCurve.gainAt(c, 20.0, false), 0f)
        assertEquals(-3f, EqCurve.gainAt(c, 20_000.0, false), 0f)
        assertEquals(2f, EqCurve.gainAt(c, 1_414.2, false), 0.01f)
        assertEquals(4f, EqCurve.gainAt(flat.withPreamp(4f), 1_000.0, false), 0f)
        assertEquals(5f, EqCurve.gainAt(flat.withTreble(5f), 14_000.0, false), 0f); assertEquals(0f, EqCurve.gainAt(flat.withTreble(5f), 910.0, false), 0f)
        assertEquals(6f, EqCurve.gainAt(flat.withBass(6f), 60.0, true), 0f); assertEquals(0f, EqCurve.gainAt(flat.withBass(6f), 60.0, false), 0f)
    }

    @Test fun musicIsGroupedByFolder() {
        val root = java.nio.file.Files.createTempDirectory("nhac").toFile()
        fun add(path: String) = java.io.File(root, path).apply { parentFile!!.mkdirs(); writeText("x") }
        for (f in listOf("Bolero/10 Mười.mp3", "Bolero/2 Hai.MP3", "Bolero/ghi chú.txt", "Remix/EDM/a.flac", "gốc.m4a", "Android/data/b.mp3", ".an/c.mp3", "App/.nomedia", "App/d.mp3")) add(f)
        val known = java.io.File(root, "Remix/EDM/a.flac").path
        val folders = MusicLibrary.group(mapOf(known to com.nhaceq.app.Track("file:///a", "Tên bài", "Ca sĩ", "", 90)), MusicLibrary.files(listOf(root)))
        assertEquals(listOf(root.name, "Bolero", "EDM"), folders.map { it.name })
        assertEquals(listOf("2 Hai", "10 Mười"), folders[1].tracks.map { it.title })
        assertTrue(folders[1].tracks.all { it.isLocal })
        assertEquals("Ca sĩ", folders[2].tracks.single().artist)
        root.deleteRecursively()
    }

    /** Các API ẩn mà PhoneLink gọi phải có đúng chữ ký trong framework Android 6.0.1. */
    @Test fun hiddenBluetoothApisExistOnAndroid6() {
        val device = Class.forName("android.bluetooth.BluetoothDevice")
        val int = Int::class.javaPrimitiveType!!
        val hfp = Class.forName("android.bluetooth.BluetoothHeadsetClient")
        hfp.getMethod("disconnectAudio"); hfp.getMethod("connectAudio")
        hfp.getMethod("acceptCall", device, int)
        hfp.getMethod("rejectCall", device)
        hfp.getMethod("terminateCall", device, int)
        hfp.getMethod("dial", device, String::class.java)
        hfp.getMethod("startVoiceRecognition", device)
        val call = Class.forName("android.bluetooth.BluetoothHeadsetClientCall")
        call.getMethod("getState"); call.getMethod("getNumber")
        val avrcp = Class.forName("android.bluetooth.BluetoothAvrcpController")
        avrcp.getMethod("sendPassThroughCmd", device, int, int)
        val profile = Class.forName("android.bluetooth.BluetoothProfile")
        fun const(c: Class<*>, n: String) = c.getField(n).get(null)
        assertEquals(PhoneLink.A2DP_SINK, const(profile, "A2DP_SINK"))
        assertEquals(PhoneLink.AVRCP, const(profile, "AVRCP_CONTROLLER"))
        assertEquals(PhoneLink.HEADSET_CLIENT, const(profile, "HEADSET_CLIENT"))
        assertEquals(PhoneLink.HFP_STATE, const(hfp, "ACTION_CONNECTION_STATE_CHANGED"))
        assertEquals(PhoneLink.HFP_AUDIO, const(hfp, "ACTION_AUDIO_STATE_CHANGED"))
        assertEquals(PhoneLink.HFP_CALL, const(hfp, "ACTION_CALL_CHANGED"))
        assertEquals(PhoneLink.HFP_EVENT, const(hfp, "ACTION_AG_EVENT"))
        assertEquals("${PhoneLink.HFP_NS}.extra.CALL", const(hfp, "EXTRA_CALL"))
        assertEquals("${PhoneLink.HFP_NS}.extra.BATTERY_LEVEL", const(hfp, "EXTRA_BATTERY_LEVEL"))
        assertEquals("${PhoneLink.HFP_NS}.extra.NETWORK_SIGNAL_STRENGTH", const(hfp, "EXTRA_NETWORK_SIGNAL_STRENGTH"))
        val sink = Class.forName("android.bluetooth.BluetoothA2dpSink")
        assertEquals(PhoneLink.SINK_STATE, const(sink, "ACTION_CONNECTION_STATE_CHANGED"))
        assertEquals(PhoneLink.SINK_PLAYING, const(sink, "ACTION_PLAYING_STATE_CHANGED"))
        assertEquals(10, const(sink, "STATE_PLAYING"))
        assertEquals(listOf(4, 5, 7), listOf("INCOMING", "WAITING", "TERMINATED").map { const(call, "CALL_STATE_$it") })
    }
}