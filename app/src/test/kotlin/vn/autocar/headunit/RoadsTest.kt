package vn.autocar.headunit

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [23])
class RoadsTest {
    companion object {
        /** Điểm cách gốc [x] mét về đông, [y] mét về bắc. */
        fun at(x: Double, y: Double) = LatLon(16.0 + y / 111_195, 108.0 + x / (111_195 * cos(Math.toRadians(16.0))))
        fun way(name: String, vararg p: LatLon, kind: String = "secondary", oneway: Boolean = false, round: Boolean = false, layer: Int = 0) =
            Way(name, kind, null, null, oneway, null, p.toList(), round, layer)
        val cross = listOf(way("Nam", at(0.0, -200.0), at(0.0, 0.0), at(0.0, 60.0)), way("Bắc", at(0.0, 60.0), at(0.0, 400.0)),
            way("Ngang", at(-300.0, 60.0), at(0.0, 60.0), at(300.0, 60.0)))
        /** Vòng xuyến bán kính 20 m, tâm cách 80 m, bốn nhánh; chạy ngược chiều kim đồng hồ như ở Việt Nam. */
        val round: List<Way> = run {
            val ring = (0 until 16).map { i -> (-PI / 2 + i * PI / 8).let { at(20 * cos(it), 80 + 20 * sin(it)) } }
            listOf(way("", *(ring + ring[0]).toTypedArray(), oneway = true, round = true),
                way("Nam", at(0.0, -200.0), ring[0]), way("Đông", ring[4], at(300.0, 80.0)), way("Bắc", ring[8], at(0.0, 400.0)), way("Tây", ring[12], at(-300.0, 80.0)))
        }
    }
    private fun List<Way>.go(from: LatLon = at(0.0, 0.0), heading: Float? = 0f, way: Way = first { it.name == "Nam" }) = RoadNet(this).ahead(from, heading, way)!!

    @Test fun goesStraightThroughACrossroads() {
        val a = cross.go()
        assertTrue(a.route.length > 300)
        assertTrue("đi thẳng", a.route.points.all { it.distanceTo(LatLon(it.lat, 108.0)) < 1 })
        assertEquals(3, a.sides.size)
        assertEquals("vị trí xe trên đường dự đoán", 0.0, at(0.0, 0.0).distanceTo(a.route.points.first()) - a.along, 0.5)
    }

    @Test fun drivesTheOtherWayWhenHeadingSouth() {
        val a = cross.go(heading = 180f)
        assertTrue(a.route.points.last().lat < 16.0)
        val line = a.route.ahead(a.along, 20, 3f)
        assertTrue("phía trước xe", line[39] > 20)
    }

    @Test fun turnsWithTheRoadAtATeeJunctionEnd() {
        val tee = listOf(way("Nam", at(0.0, -200.0), at(0.0, 60.0)), way("Ngang", at(-300.0, 60.0), at(0.0, 60.0), at(300.0, 60.0)))
        val end = tee.go().route.points.last()
        assertTrue("hết đường thì phải rẽ", end.distanceTo(at(0.0, 60.0)) > 200)
    }

    @Test fun leavesARoundaboutOnTheOppositeSide() {
        val a = round.go()
        val p = a.route.points
        assertTrue("ra nhánh phía bắc", p.last().distanceTo(LatLon(p.last().lat, 108.0)) < 1 && p.last().lat > at(0.0, 150.0).lat)
        assertTrue("vòng bên phải, đúng chiều", p.any { it.distanceTo(at(20.0, 80.0)) < 1 })
        assertTrue(p.none { it.distanceTo(at(-20.0, 80.0)) < 1 })
    }

    @Test fun bridgesAreNotJunctions() {
        val net = RoadNet(cross + way("Cầu vượt", at(-300.0, 30.0), at(300.0, 30.0), layer = 1) + way("Xa", at(-300.0, 900.0), at(300.0, 900.0)))
        assertEquals(3, net.near(at(0.0, 0.0), cross[0]).size)
    }

    @Test fun clipsToWhatTheDriverSees() {
        val pieces = RoadNet.clip(floatArrayOf(0f, -50f, 0f, 50f, 0f, 500f), -100f, 0f, 100f, 100f)
        assertEquals(1, pieces.size)
        assertArrayEquals(floatArrayOf(0f, 0f, 0f, 50f, 0f, 100f), pieces[0], 0.01f)
        assertTrue(RoadNet.clip(floatArrayOf(-200f, 5f, -150f, 50f), -100f, 0f, 100f, 100f).isEmpty())
        assertEquals("ra rồi vào lại thành hai khúc", 2, RoadNet.clip(floatArrayOf(0f, 10f, 200f, 10f, 200f, 20f, 0f, 20f), -100f, 0f, 100f, 100f).size)
    }

    @Test fun readsRoundaboutsAndBridges() {
        val m = RoadMap.parse(at(0.0, 0.0), """{"elements":[{"type":"way","tags":{"highway":"primary","junction":"roundabout","layer":"1"},"geometry":[{"lat":16,"lon":108},{"lat":16.001,"lon":108}]}]}""")
        assertTrue(m.ways[0].round && m.ways[0].oneway); assertEquals(1, m.ways[0].layer)
    }
}
