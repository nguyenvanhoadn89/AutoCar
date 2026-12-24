package vn.autocar.headunit

import android.location.Location
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowSystemClock
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Đi tiếp chuyến dở, nơi đã lưu, hạ nhạc khi đọc và thời tiết. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [23], qualifiers = "w1024dp-h600dp-land-mdpi")
class TripTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun waitFor(what: String, ok: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000
        while (System.nanoTime() < end) { idle(); if (ok()) return; Thread.sleep(10) }
        fail("Hết giờ chờ: $what")
    }
    private val line = Route(listOf(LatLon(21.0, 105.0), LatLon(21.02, 105.0)), listOf(Step(0.0, "Xuất phát"), Step(2224.0, "Đến nơi")), 200.0)
    private val goal = Place("Chợ Hàn", "Đà Nẵng", LatLon(21.02, 105.0))
    private fun at(lat: Double, lon: Double = 105.0) = Location("gps").apply { latitude = lat; longitude = lon; time = 1_000; accuracy = 5f }
    private fun navigator() = Navigator(app, Handler(Looper.getMainLooper()), object : MapSource {
        override fun search(text: String, near: LatLon?) = emptyList<Place>()
        override fun route(from: LatLon, to: LatLon, heading: Float?) = line
        override fun road(at: LatLon, heading: Float?): String? = null
    }) {}
    private fun drive() = navigator().apply { onLocation(at(21.0)); select(goal); waitFor("tuyến") { route != null }; startGuiding() }

    @Test fun offersToContinueAfterRestart() {
        assertNull(navigator().pending)
        drive()
        val next = navigator() // nổ máy lại
        assertEquals(goal, next.pending); assertNull(next.destination)
        next.onLocation(at(21.005)); assertEquals(goal, next.pending)
        next.resumeTrip()
        waitFor("tự dẫn đường") { next.guiding }
        assertEquals("Chợ Hàn", next.destination!!.name); assertNull(next.pending)
        next.stop(); assertNull("đã dừng thì thôi", navigator().pending)
    }

    @Test fun forgetsTheTripWhenItNoLongerMatters() {
        drive(); navigator().run { dropTrip(); assertNull(pending) }; assertNull(navigator().pending)
        drive(); navigator().run { onLocation(at(21.0199)); assertNull("đã ở sát điểm đến", pending) }
        drive(); navigator().run { onLocation(at(21.0)); ShadowSystemClock.advanceBy(11, TimeUnit.MINUTES); onLocation(at(21.001)); assertNull("không chọn thì thôi hỏi", pending) }
        drive(); app.getSharedPreferences("nav", 0).edit().putLong("trip_at", System.currentTimeMillis() - 13 * 3_600_000L).commit()
        assertNull("chuyến của hôm trước", navigator().pending)
    }

    @Test fun remembersPlaces() {
        val nav = navigator()
        nav.setShortcut(Navigator.HOME, goal)
        val home = navigator().shortcut(Navigator.HOME)!!
        assertEquals("Nhà", home.name); assertEquals("Chợ Hàn, Đà Nẵng", home.detail); assertEquals(goal.at, home.at)
        assertNull(nav.shortcut(Navigator.WORK))
        nav.pin(goal); nav.pin(goal.copy(name = "Chợ")); nav.pin(Place("Quán", "", LatLon(21.1, 105.0)))
        assertEquals(listOf("Quán", "Chợ"), navigator().pins.map { it.name })
        nav.unpin(nav.pins[0]); nav.setShortcut(Navigator.HOME, null)
        assertEquals(1, navigator().pins.size); assertNull(navigator().shortcut(Navigator.HOME))
    }

    @Test fun lowersMusicOnlyWhileSpeaking() {
        val nav = navigator(); val heard = ArrayList<Boolean>(); nav.duck = { heard += it }
        nav.speech.onStart("nav0"); idle(); assertEquals(listOf(true), heard)
        nav.speech.onDone("câu cũ bị chen ngang"); idle(); assertEquals(1, heard.size)
        nav.speech.onDone("nav0"); idle(); assertEquals(listOf(true, false), heard)
        nav.speech.onStart("nav0"); idle(); shadowOf(Looper.getMainLooper()).idleFor(16, TimeUnit.SECONDS)
        assertEquals("bộ đọc không báo xong vẫn phải trả tiếng", listOf(true, false, true, false), heard)
    }

    @Test fun readsAndRefreshesWeather() {
        val json = """{"current":{"temperature_2m":26.9,"weather_code":3},"hourly":{"precipitation_probability":[38,33,null,17]}}"""
        assertEquals(Weather(27, "Nhiều mây", 38), Weather.parse(json))
        assertThrows(IOException::class.java) { Weather.parse("<html>") }
        assertEquals("không gửi vị trí chính xác", LatLon(16.1, 108.2), WeatherWatch.near(16.0678, 108.2208))
        val asked = AtomicInteger(); var ok = false
        val w = WeatherWatch(Handler(Looper.getMainLooper()), { asked.incrementAndGet(); if (ok) Weather.parse(json) else throw IOException() }) {}
        fun fix(lat: Double = 16.0) { w.onLocation(at(lat)); Thread.sleep(50); idle() }
        ShadowSystemClock.advanceBy(1, TimeUnit.MINUTES)
        fix(); fix(); assertEquals("lỗi thì chờ rồi mới hỏi lại", 1, asked.get()); assertNull(w.now)
        ok = true; ShadowSystemClock.advanceBy(3, TimeUnit.MINUTES); w.onLocation(at(16.0)); waitFor("thời tiết") { w.now != null }
        ShadowSystemClock.advanceBy(10, TimeUnit.MINUTES); fix(); assertEquals(2, asked.get())
        w.onLocation(at(16.5)); waitFor("sang vùng khác") { asked.get() == 3 }; idle()
        ShadowSystemClock.advanceBy(3, TimeUnit.HOURS); assertNull("quá cũ thì không hiện", w.now)
    }

    @Test fun mapShowsSavedPlacesAndHomeAsksToContinue() {
        shadowOf(app).grantPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.READ_CONTACTS)
        drive(); navigator().setShortcut(Navigator.HOME, goal)
        app.core.start()
        org.robolectric.util.ReflectionHelpers.setField(app.core.weather, "latest", Weather(29, "Có mây", 60))
        org.robolectric.util.ReflectionHelpers.setField(app.core.weather, "loadedAt", SystemClock.elapsedRealtime())
        val c = Robolectric.buildActivity(MainActivity::class.java).setup(); val a = c.get(); idle()
        fun text(id: Int) = a.findViewById<TextView>(id).text.toString()
        assertEquals("Đi tiếp tới Chợ Hàn?", text(R.id.nav_title))
        assertEquals("29°", text(R.id.weather_temp)); assertEquals("Có mây\nMưa 60%", text(R.id.weather_text))
        a.findViewById<View>(R.id.home_nav).performClick(); idle()
        val ask = ShadowAlertDialog.getLatestAlertDialog(); assertTrue(ask.isShowing)
        ask.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).performClick(); idle()
        assertNull(app.core.nav.pending); assertEquals("Đi đâu?", text(R.id.nav_title))
        a.open(R.id.page_map); idle()
        val row = a.findViewById<LinearLayout>(R.id.places_row)
        assertEquals(listOf("Nhà", "Đặt Cơ quan"), (0 until row.childCount).map { (row.getChildAt(it) as TextView).text.toString() })
        for (i in 0..9) app.core.nav.pin(Place("Nơi đã ghim số $i", "", LatLon(20.0 + i, 105.0))); idle()
        fun area(id: Int) = android.graphics.Rect().also { a.findViewById<View>(id).getGlobalVisibleRect(it) }
        assertTrue("không che nút phóng to", area(R.id.places).right <= area(R.id.zoom_in).left)
        row.getChildAt(0).performClick(); idle()
        assertEquals("Nhà", app.core.nav.destination!!.name)
        assertFalse(a.findViewById<View>(R.id.places).isShown); assertTrue(a.findViewById<View>(R.id.trip_save).isShown)
        a.findViewById<Switchy>(R.id.set_weather).isChecked = false; idle()
        assertFalse(app.core.showWeather); assertEquals(View.GONE, a.findViewById<View>(R.id.weather).visibility)
        c.pause().stop().destroy()
    }
}
private typealias Switchy = android.widget.Switch
