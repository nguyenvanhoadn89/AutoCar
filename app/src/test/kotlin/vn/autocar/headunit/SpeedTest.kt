package vn.autocar.headunit

import android.location.Location
import android.os.Handler
import android.os.Looper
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [23], qualifiers = "w1024dp-h600dp-land-mdpi")
class SpeedTest {
    private val here = LatLon(16.0, 108.0)
    private fun way(name: String, kind: String, limit: Int?, vararg p: Pair<Double, Double>, oneway: Boolean = false, lanes: Int? = null) =
        Way(name, kind, limit, limit, oneway, lanes, p.map { LatLon(it.first, it.second) })
    /** Trục bắc nam qua điểm giữa. */
    private fun north(name: String, kind: String, limit: Int?, oneway: Boolean = false, lanes: Int? = null, lon: Double = 108.0) =
        way(name, kind, limit, 15.99 to lon, 16.01 to lon, oneway = oneway, lanes = lanes)
    private val cross = way("Đường ngang", "residential", 30, 16.0 to 107.99, 16.0 to 108.01)
    private val houses = (1..8).map { way("Kiệt $it", "residential", null, 16.0 + it * 0.0002 to 108.0005, 16.0 + it * 0.0002 to 108.001) }

    @Test fun readsOpenStreetMap() {
        val m = RoadMap.parse(here, """{"elements":[
            {"type":"way","tags":{"highway":"primary","name":"A","maxspeed":"60","maxspeed:backward":"50 km/h","lanes":"2"},"geometry":[{"lat":15.99,"lon":108.0},{"lat":16.01,"lon":108.0}]},
            {"type":"way","tags":{"highway":"tertiary","maxspeed":"signals","oneway":"-1"},"geometry":[{"lat":1,"lon":2},{"lat":3,"lon":4}]},
            {"type":"node"}]}""")
        assertEquals(2, m.ways.size)
        assertEquals(Limit(60, true), m.at(here, 0f)!!.limit)
        assertEquals("chiều ngược lại", Limit(50, true), m.at(here, 180f)!!.limit)
        assertNull(m.ways[1].forward); assertEquals(3.0, m.ways[1].points[0].lat, 0.0)
        assertThrows(IOException::class.java) { RoadMap.parse(here, "<html>") }
        assertTrue(RoadMap.query(here).contains("(around:1000,16.00000,108.00000)"))
    }

    @Test fun crossingAndOppositeRoadsAreIgnored() {
        val m = RoadMap(here, listOf(cross, north("Lên", "primary", 60, true, 2), way("Xuống", "primary", 70, 16.01 to 107.99995, 15.99 to 107.99995, oneway = true, lanes = 2)))
        assertEquals("Lên", m.at(here, 5f)!!.way.name)
        assertEquals("Xuống", m.at(here, 180f)!!.way.name)
        assertEquals("Đường ngang", m.at(here, 92f)!!.way.name)
        assertNull("xa mọi con đường", m.at(LatLon(16.005, 108.005), 0f))
    }

    @Test fun guessesByLawWhenTheMapHasNoSign() {
        fun guess(w: Way, town: Boolean) = RoadMap(here, listOf(w) + if (town) houses else emptyList()).at(here, 0f)!!.limit
        assertEquals(Limit(60, false), guess(north("", "primary", null, true, 2), true))
        assertEquals(Limit(50, false), guess(north("", "primary", null), true))
        assertEquals(Limit(90, false), guess(north("", "trunk", null, true), false))
        assertEquals(Limit(80, false), guess(north("", "tertiary", null), false))
        assertEquals(Limit(50, false), guess(north("", "residential", null), false))
        assertNull("cao tốc luôn có biển, không đoán", guess(north("", "motorway", null, true, 2), false))
        assertNull(guess(north("", "primary_link", null, true), true))
    }

    private fun fix(sec: Long, kmh: Int, lat: Double = 16.0, lon: Double = 108.0) = Location("gps").apply {
        latitude = lat; longitude = lon; time = sec * 1000; accuracy = 5f; speed = kmh / 3.6f; bearing = 0f
    }
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    /** Chờ tải nền xong hẳn, máy bận tới đâu cũng đúng. */
    private fun settle(g: SpeedGuard) {
        val end = System.nanoTime() + 10_000_000_000
        while (org.robolectric.util.ReflectionHelpers.getField<Boolean>(g, "busy")) { assertTrue("tải quá lâu", System.nanoTime() < end); Thread.sleep(5); idle() }
    }

    @Test fun warnsOnlyForRealSignsAndNotTooOften() {
        val warned = ArrayList<Limit>()
        var loads = 0
        var roads = listOf(north("A", "primary", 60))
        val g = SpeedGuard(Handler(Looper.getMainLooper()), { loads++; RoadMap(it, roads) }) { warned += it }
        g.onLocation(fix(1, 50)); settle(g)
        g.onLocation(fix(2, 60)); assertEquals(Limit(60, true), g.limit); assertFalse(g.over)
        g.onLocation(fix(3, 62)); assertTrue("đổi màu ngay", g.over)
        g.onLocation(fix(4, 62)); assertTrue("2 km/h chưa kêu", warned.isEmpty())
        g.onLocation(fix(5, 70)); assertTrue("một lần có thể là nhiễu", warned.isEmpty())
        for (s in 6L..15) g.onLocation(fix(s, 70)); assertEquals(1, warned.size)
        for (s in 16L..27) g.onLocation(fix(s, 70)); assertEquals("nhắc lại sau 20 giây", 2, warned.size)
        g.onLocation(fix(28, 55)); assertFalse(g.over)
        for (s in 29L..30) g.onLocation(fix(s, 70)); assertEquals("vừa vượt lại thì báo ngay", 3, warned.size)
        assertEquals("đứng một vùng chỉ tải một lần", 1, loads)

        roads = listOf(north("B", "residential", null))
        g.onLocation(fix(60, 40, 16.009)); settle(g); assertEquals("ra gần mép vùng thì tải tiếp", 2, loads)
        for (s in 61L..70) g.onLocation(fix(s, 90, 16.009))
        assertEquals(Limit(50, false), g.limit); assertTrue(g.over); assertEquals("ước tính thì không kêu", 3, warned.size)
    }

    @Test fun offlineShowsNothingAndRetriesLater() {
        var loads = 0
        val g = SpeedGuard(Handler(Looper.getMainLooper()), { loads++; throw IOException("mất mạng") }) { fail() }
        for (s in 1L..20) { g.onLocation(fix(s, 100)); if (s < 3) settle(g) }
        assertNull(g.limit); assertFalse(g.over); assertEquals(1, loads)
        g.onLocation(fix(35, 100)); settle(g); assertEquals(2, loads)
    }

    @Test fun homeShowsTheSignNextToTheSpeed() {
        val app = RuntimeEnvironment.getApplication()
        val c = Robolectric.buildActivity(MainActivity::class.java).setup(); val a = c.get(); idle()
        val sign = a.findViewById<TextView>(R.id.limit); val speed = a.findViewById<TextView>(R.id.speed)
        assertEquals(View.GONE, sign.visibility)
        fun drive(limit: Limit, over: Boolean) {
            org.robolectric.util.ReflectionHelpers.setField(app.core.speed, "limit", limit); org.robolectric.util.ReflectionHelpers.setField(app.core.speed, "over", over)
            app.core.nav.onLocation(fix(1, 66).apply { elapsedRealtimeNanos = android.os.SystemClock.elapsedRealtimeNanos() }); idle()
        }
        drive(Limit(60, true), true)
        assertEquals(View.VISIBLE, sign.visibility); assertEquals("60", sign.text.toString())
        assertTrue("cả cụm đổi đỏ", a.findViewById<View>(R.id.speed_box).isActivated); assertEquals(android.graphics.Color.WHITE, speed.currentTextColor)
        drive(Limit(80, false), false)
        assertEquals("≈80", sign.text.toString()); assertFalse(a.findViewById<View>(R.id.speed_box).isActivated)
        drive(Limit(80, false), true)
        assertFalse("ước tính thì không báo đỏ cả cụm", a.findViewById<View>(R.id.speed_box).isActivated); assertNotEquals(android.graphics.Color.WHITE, speed.currentTextColor)
        c.pause().stop().destroy()
    }
}
