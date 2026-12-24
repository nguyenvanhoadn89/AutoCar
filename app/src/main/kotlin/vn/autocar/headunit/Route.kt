package vn.autocar.headunit

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class LatLon(val lat: Double, val lon: Double) {
    fun distanceTo(b: LatLon): Double {
        val dLat = Math.toRadians(b.lat - lat)
        val dLon = Math.toRadians(b.lon - lon)
        val h = sin(dLat / 2).let { it * it } + cos(Math.toRadians(lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).let { it * it }
        return 2 * 6_371_000.0 * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }
}

/**
 * [along]: quãng đường từ điểm xuất phát tới chỗ rẽ, theo hình học tuyến đường.
 * [angle]: hướng mũi tên, 0 = đi thẳng, dương = sang phải.
 */
data class Step(val along: Double, val text: String, val angle: Int = 0)

data class Progress(
    val along: Double, val offRoute: Double, val remaining: Double, val remainingSec: Double,
    val next: Step?, val toNext: Double,
    /** Hướng của tuyến tại chỗ xe, độ theo chiều kim đồng hồ từ hướng bắc. */
    val bearing: Double = 0.0,
)

class Route(val points: List<LatLon>, val steps: List<Step>, val durationSec: Double) {
    private val cumulative = DoubleArray(points.size).also {
        for (i in 1 until points.size) it[i] = it[i - 1] + points[i - 1].distanceTo(points[i])
    }
    val length: Double get() = cumulative.last()

    /**
     * Chiếu vị trí lên tuyến. [lastAlong] giúp ưu tiên đoạn ngay phía trước,
     * tránh nhảy nhầm khi tuyến tự cắt hoặc đi về trên cùng một con đường.
     */
    fun progress(at: LatLon, lastAlong: Double? = null): Progress {
        var best = if (lastAlong != null) project(at, lastAlong - 100, lastAlong + 2_000) else null
        if (best == null || best.second > 60) {
            val global = project(at, 0.0, length)!!
            if (best == null || global.second < best.second) best = global
        }
        val along = best.first
        val remaining = (length - along).coerceAtLeast(0.0)
        val next = steps.firstOrNull { it.along > along + 5 } ?: steps.lastOrNull()
        return Progress(along, best.second, remaining, if (length > 0) durationSec * remaining / length else 0.0,
            next, ((next?.along ?: length) - along).coerceAtLeast(0.0), bearingAt(along))
    }

    private fun bearingAt(along: Double): Double {
        val a = pointAt((along - 5).coerceAtMost(length - 10)); val b = pointAt((along + 5).coerceAtLeast(10.0))
        return Math.toDegrees(atan2((b.lon - a.lon) * cos(Math.toRadians(a.lat)), b.lat - a.lat))
    }

    private fun pointAt(along: Double): LatLon {
        val s = along.coerceIn(0.0, length)
        val i = cumulative.binarySearch(s).let { if (it >= 0) it else -it - 1 }.coerceIn(1, points.size - 1)
        val seg = cumulative[i] - cumulative[i - 1]
        val t = if (seg == 0.0) 0.0 else (s - cumulative[i - 1]) / seg
        val a = points[i - 1]; val b = points[i]
        return LatLon(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t)
    }

    /**
     * Hình dạng đường quanh xe để vẽ phối cảnh: các cặp (sang phải, về trước) tính bằng mét, mỗi [step] mét một điểm,
     * bắt đầu từ [BEHIND] điểm sau xe. Góc cua được bo tròn; quá hai đầu tuyến thì kéo thẳng ra.
     */
    fun ahead(along: Double, count: Int, step: Float): FloatArray = view(along, count, step).line

    /** Hệ toạ độ của người lái: gốc ở xe, trục đứng theo hướng đường. [place] đặt một điểm bất kỳ của bản đồ vào đó. */
    class View(val line: FloatArray, private val origin: LatLon, private val x0: Double, private val y0: Double, private val dx: Double, private val dy: Double) {
        private val mLon = 111_195.0 * cos(Math.toRadians(origin.lat))
        fun place(p: LatLon, out: FloatArray, i: Int) {
            val px = (p.lon - origin.lon) * mLon - x0; val py = (p.lat - origin.lat) * 111_195.0 - y0
            out[i * 2] = (px * dy - py * dx).toFloat(); out[i * 2 + 1] = (px * dx + py * dy).toFloat()
        }
    }

    fun view(along: Double, count: Int, step: Float): View {
        val origin = pointAt(along)
        val mLat = 111_195.0
        val mLon = mLat * cos(Math.toRadians(origin.lat))
        val pad = 4
        val n = count + 2 * pad
        val x = DoubleArray(n); val y = DoubleArray(n)
        for (i in 0 until n) {
            val s = along + (i - pad - BEHIND) * step
            val p = pointAt(s)
            x[i] = (p.lon - origin.lon) * mLon; y[i] = (p.lat - origin.lat) * mLat
            val over = if (s < 0) s else if (s > length) s - length else 0.0
            if (over != 0.0) {
                val a = pointAt(if (s < 0) 0.0 else length - 1); val b = pointAt(if (s < 0) 1.0 else length)
                x[i] += (b.lon - a.lon) * mLon * over; y[i] += (b.lat - a.lat) * mLat * over
            }
        }
        fun smooth(v: DoubleArray, i: Int) = (i..i + 2 * pad).sumOf { v[it] } / (2 * pad + 1)
        val sx = DoubleArray(count) { smooth(x, it) }; val sy = DoubleArray(count) { smooth(y, it) }
        // Xoay để hướng của đường ngay tại xe là hướng lên trên.
        val dx = sx[BEHIND + 1] - sx[BEHIND]; val dy = sy[BEHIND + 1] - sy[BEHIND]
        val len = sqrt(dx * dx + dy * dy).coerceAtLeast(0.01)
        val out = FloatArray(count * 2)
        for (i in 0 until count) {
            val px = sx[i] - sx[BEHIND]; val py = sy[i] - sy[BEHIND]
            out[i * 2] = ((px * dy - py * dx) / len).toFloat(); out[i * 2 + 1] = ((px * dx + py * dy) / len).toFloat()
        }
        return View(out, origin, sx[BEHIND], sy[BEHIND], dx / len, dy / len)
    }

    /** (quãng đường dọc tuyến, khoảng cách tới tuyến) */
    private fun project(p: LatLon, from: Double, to: Double): Pair<Double, Double>? {
        val mLat = 111_195.0
        val mLon = mLat * cos(Math.toRadians(p.lat))
        var bestAlong = 0.0
        var bestDist = Double.MAX_VALUE
        for (i in 1 until points.size) {
            if (cumulative[i] < from || cumulative[i - 1] > to) continue
            val ax = (points[i - 1].lon - p.lon) * mLon; val ay = (points[i - 1].lat - p.lat) * mLat
            val dx = (points[i].lon - p.lon) * mLon - ax; val dy = (points[i].lat - p.lat) * mLat - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
            val x = ax + t * dx; val y = ay + t * dy
            val d = sqrt(x * x + y * y)
            if (d < bestDist) { bestDist = d; bestAlong = cumulative[i - 1] + t * (cumulative[i] - cumulative[i - 1]) }
        }
        return if (bestDist == Double.MAX_VALUE) null else bestAlong to bestDist
    }

    companion object {
        /** Số điểm sau xe trong [ahead]. */
        const val BEHIND = 2

        /** Đọc kết quả OSRM (geometries=geojson, steps=true). Null nếu không có tuyến. */
        fun fromOsrm(json: String): Route? {
            val root = JSONObject(json)
            if (root.optString("code") != "Ok") return null
            val route = root.optJSONArray("routes")?.optJSONObject(0) ?: return null
            val coords = route.getJSONObject("geometry").getJSONArray("coordinates")
            val points = (0 until coords.length()).map { i -> coords.getJSONArray(i).let { LatLon(it.getDouble(1), it.getDouble(0)) } }
            if (points.size < 2) return null
            val polyline = Route(points, emptyList(), 0.0).length
            val total = route.optDouble("distance", polyline)
            val scale = if (total > 0) polyline / total else 1.0

            val steps = ArrayList<Step>()
            var along = 0.0
            val legs = route.optJSONArray("legs") ?: JSONArray()
            for (l in 0 until legs.length()) {
                val list = legs.getJSONObject(l).optJSONArray("steps") ?: continue
                for (s in 0 until list.length()) {
                    val step = list.getJSONObject(s)
                    steps += Step(along * scale, instruction(step), angle(step))
                    along += step.optDouble("distance", 0.0)
                }
            }
            return Route(points, steps, route.optDouble("duration", 0.0))
        }

        private fun angle(step: JSONObject) = when (step.optJSONObject("maneuver")?.optString("modifier")) {
            "left" -> -90
            "right" -> 90
            "slight left" -> -45
            "slight right" -> 45
            "sharp left" -> -135
            "sharp right" -> 135
            "uturn" -> 180
            else -> 0
        }

        private fun instruction(step: JSONObject): String {
            val m = step.optJSONObject("maneuver") ?: JSONObject()
            val road = step.optString("name").ifBlank { step.optString("ref") }
            val onto = if (road.isBlank()) "" else " vào $road"
            val turn = when (m.optString("modifier")) {
                "left" -> "Rẽ trái"
                "right" -> "Rẽ phải"
                "slight left" -> "Chếch trái"
                "slight right" -> "Chếch phải"
                "sharp left" -> "Rẽ gắt trái"
                "sharp right" -> "Rẽ gắt phải"
                "uturn" -> "Quay đầu"
                else -> "Đi thẳng"
            }
            return when (m.optString("type")) {
                "depart" -> "Xuất phát" + if (road.isBlank()) "" else " trên $road"
                "arrive" -> "Đến nơi"
                "roundabout", "rotary" -> {
                    val exit = m.optInt("exit", 0)
                    (if (exit > 0) "Vòng xuyến, ra lối thứ $exit" else "Đi vào vòng xuyến") + onto
                }
                "merge" -> "Nhập làn$onto"
                "on ramp" -> "Vào đường dẫn$onto"
                "off ramp" -> "Ra khỏi đường chính$onto"
                else -> turn + onto
            }
        }

        fun formatDistance(m: Double): String = when {
            m < 995 -> "${(m / 10).roundToInt() * 10} m"
            m < 9_950 -> String.format(Locale.forLanguageTag("vi"), "%.1f km", m / 1000)
            else -> "${(m / 1000).roundToInt()} km"
        }

        fun formatDuration(sec: Double): String {
            val min = (sec / 60).roundToInt().coerceAtLeast(1)
            return if (min < 60) "$min phút" else "${min / 60} giờ ${min % 60} phút"
        }
    }
}