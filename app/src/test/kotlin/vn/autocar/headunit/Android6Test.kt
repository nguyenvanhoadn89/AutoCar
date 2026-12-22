package vn.autocar.headunit

import android.Manifest
import android.content.Intent
import android.location.Location
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.Parcelable
import android.view.View
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/** Chạy trên framework Android 6.0.1 thật (Robolectric). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [23], qualifiers = "w1024dp-h600dp-land-mdpi")
class Android6Test {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun waitFor(what: String, ok: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000
        while (System.nanoTime() < end) { idle(); if (ok()) return; Thread.sleep(10) }
        fail("Hết giờ chờ: $what")
    }

    // --- Dẫn đường ---
    private val straight = Route(listOf(LatLon(21.0, 105.0), LatLon(21.02, 105.0)), listOf(Step(0.0, "Xuất phát"), Step(2224.0, "Đến nơi")), 200.0)
    private val goal = Place("Đích", "", LatLon(21.02, 105.0))
    private fun at(lat: Double, lon: Double, sec: Long) = Location("gps").apply { latitude = lat; longitude = lon; time = sec * 1000; accuracy = 5f; speed = 12f; bearing = 0f }

    private class FakeMaps(val answer: () -> Route?) : MapSource {
        val routes = AtomicInteger()
        override fun search(text: String, near: LatLon?) = listOf(Place(text, "", LatLon(21.0, 105.0)))
        override fun route(from: LatLon, to: LatLon): Route? { routes.incrementAndGet(); return answer() }
    }
    private fun navigator(maps: MapSource) = Navigator(app, Handler(Looper.getMainLooper()), maps) {}

    @Test fun guidesToDestinationAndStops() {
        val nav = navigator(FakeMaps { straight })
        nav.select(goal)
        assertEquals("Đang chờ tín hiệu GPS để tìm đường", nav.message)
        nav.onLocation(at(21.0, 105.0, 0)) // có GPS thì tự tìm đường
        waitFor("tuyến đường") { nav.route != null }
        nav.startGuiding()
        nav.onLocation(at(21.01, 105.0, 60))
        assertEquals(1112.0, nav.progress!!.toNext, 20.0)
        nav.onLocation(at(21.0199, 105.0, 120))
        assertFalse(nav.guiding)
        assertEquals("Đã đến Đích", nav.message)
        assertEquals("Đích", nav.recents().single().name)
    }

    @Test fun reroutesOnlyAfterSeveralFixesOffRoute() {
        val maps = FakeMaps { straight }
        val nav = navigator(maps)
        nav.onLocation(at(21.0, 105.0, 0)); nav.select(goal)
        waitFor("tuyến đường") { nav.route != null }
        nav.startGuiding()
        nav.onLocation(at(21.005, 105.005, 20)) // một điểm nhiễu
        nav.onLocation(at(21.005, 105.0, 21))
        nav.onLocation(at(21.005, 105.005, 22)); nav.onLocation(at(21.005, 105.005, 23))
        assertEquals(1, maps.routes.get())
        nav.onLocation(at(21.005, 105.005, 24))
        waitFor("tìm lại đường") { maps.routes.get() == 2 && !nav.busy }
        assertTrue(nav.guiding)
    }

    @Test fun reportsNetworkFailureAndNoRoute() {
        val offline = navigator(FakeMaps { throw IOException() })
        offline.onLocation(at(21.0, 105.0, 0)); offline.select(goal)
        waitFor("báo lỗi mạng") { offline.message != null }
        assertTrue(offline.message!!.contains("Internet"))
        val none = navigator(FakeMaps { null })
        none.onLocation(at(21.0, 105.0, 0)); none.select(goal)
        waitFor("báo không có đường") { none.message != null }
        assertEquals("Không có đường ô tô tới đây", none.message)
    }

    @Test fun cancelDiscardsLateRoute() {
        val gate = java.util.concurrent.CountDownLatch(1)
        val nav = navigator(FakeMaps { gate.await(); straight })
        nav.onLocation(at(21.0, 105.0, 0)); nav.select(goal)
        nav.stop(); gate.countDown()
        Thread.sleep(200); idle()
        assertNull(nav.route); assertNull(nav.destination)
    }

    // --- Giao diện và Bluetooth ---
    private fun MainActivity.text(id: Int) = findViewById<TextView>(id).text.toString()
    private fun MainActivity.shown(id: Int) = findViewById<View>(id).isShown

    private fun callIntent(state: Int, number: String): Intent {
        val c = Class.forName("android.bluetooth.BluetoothHeadsetClientCall")
        val device = android.bluetooth.BluetoothAdapter.getDefaultAdapter().getRemoteDevice("00:11:22:33:44:55")
        val ctor = c.declaredConstructors.single { it.parameterTypes.size > 1 }.apply { isAccessible = true }
        // (device, id, state, number, multiParty, outgoing)
        val args = ctor.parameterTypes.mapIndexed { i, t -> when {
            t == String::class.java -> number
            t == Boolean::class.javaPrimitiveType -> false
            t == Int::class.javaPrimitiveType -> if (i == 1) 1 else state
            else -> device
        } }.toTypedArray()
        return Intent(PhoneLink.HFP_CALL).putExtra("${PhoneLink.HFP_NS}.extra.CALL", ctor.newInstance(*args) as Parcelable)
    }

    @Test fun screenShowsMusicCallsAndCar() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.READ_CONTACTS)
        app.core.start()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        idle()
        for (p in listOf(R.id.page_map, R.id.page_music, R.id.page_phone, R.id.page_eq, R.id.page_settings, R.id.page_home)) {
            a.open(p); idle(); assertTrue(a.shown(p))
        }
        // Android 6 gốc chỉ báo đang phát hay dừng, không có tên bài.
        app.sendBroadcast(Intent(PhoneLink.SINK_PLAYING).putExtra(android.bluetooth.BluetoothProfile.EXTRA_STATE, 10)); idle()
        assertEquals("Đang phát từ điện thoại", a.text(R.id.home_title))
        app.sendBroadcast(Intent(PhoneLink.SINK_PLAYING).putExtra(android.bluetooth.BluetoothProfile.EXTRA_STATE, 11)); idle()
        assertFalse(app.core.phone.media!!.playing)

        app.sendBroadcast(Intent(PhoneLink.TRACK_EVENT)
            .putExtra("${PhoneLink.AVRCP_NS}.extra.METADATA", MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Diễm xưa")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Khánh Ly").putLong(MediaMetadata.METADATA_KEY_DURATION, 200_000).build())
            .putExtra("${PhoneLink.AVRCP_NS}.extra.PLAYBACK", PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 5_000, 1f).build()))
        idle()
        assertEquals("Diễm xưa", a.text(R.id.home_title)); assertEquals("Khánh Ly", a.text(R.id.artist))
        assertTrue(app.core.phone.media!!.playing)

        app.sendBroadcast(callIntent(4, "0901234567")); idle()
        assertTrue(a.shown(R.id.call)); assertTrue(a.shown(R.id.call_answer)); assertEquals("0901234567", a.text(R.id.call_name))
        app.sendBroadcast(callIntent(0, "0901234567")); idle()
        assertFalse(a.shown(R.id.call_answer)); assertEquals("Kết thúc", a.text(R.id.call_end))
        app.sendBroadcast(callIntent(7, "0901234567")); idle()
        assertFalse(a.shown(R.id.call))

        app.core.nav.onLocation(at(21.0278, 105.8342, 1).apply { elapsedRealtimeNanos = android.os.SystemClock.elapsedRealtimeNanos() }); idle()
        assertEquals("43", a.text(R.id.speed))
        a.open(R.id.page_map); idle()
        val map = a.findViewById<org.osmdroid.views.MapView>(R.id.map)
        assertEquals(21.0278, map.mapCenter.latitude, 0.001)
        assertTrue(map.overlays.any { it is org.osmdroid.views.overlay.Marker })
    }

    @Test fun nightStartsAt18() {
        fun at(h: Int, m: Int) = app.core.night(java.util.Calendar.getInstance().apply { set(2026, 5, 21, h, m, 0) }.timeInMillis)
        assertTrue(at(5, 59)); assertFalse(at(6, 0)); assertFalse(at(17, 59)); assertTrue(at(18, 0))
    }

    @Test fun dayIsLightNightIsDarkAndButtonSwitches() {
        app.core.dayNight = DayNight.DAY
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        fun bg() = c.get().getColor(R.color.bg)
        assertEquals(0xFFEDF1F4.toInt(), bg()); assertEquals("Ban ngày", c.get().text(R.id.night))
        app.core.dayNight = DayNight.NIGHT
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2)) // nhịp mỗi giây phát hiện và đổi màu
        assertEquals(0xFF0F1317.toInt(), bg()); assertEquals("Ban đêm", c.get().text(R.id.night))
        c.get().findViewById<View>(R.id.night).performClick(); idle()
        assertEquals(DayNight.AUTO, app.core.dayNight); assertEquals("Tự động", c.get().text(R.id.night))
        val before = app.core.night()
        c.get().findViewById<View>(R.id.night).performClick(); idle()
        assertEquals(!before, app.core.night())
        assertEquals((if (before) 0xFFEDF1F4 else 0xFF0F1317).toInt(), bg())
    }
}