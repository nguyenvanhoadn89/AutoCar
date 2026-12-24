package vn.autocar.headunit

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos

/** Một con đường quanh xe để vẽ ở Trang chính, [half]: nửa bề rộng (mét). */
class Side(val points: List<LatLon>, val half: Float)

/** Đường xe sắp đi qua và các đường giao với nó, lấy từ hình dạng thật trên bản đồ. */
class Ahead(val route: Route, val along: Double, val sides: List<Side>)

/** Dựng ngã ba, ngã tư, vòng xuyến phía trước từ các đường đã tải cho phần giới hạn tốc độ. */
class RoadNet(private val ways: List<Way>) {
    /** Đi khỏi một nút theo đường [way], từ điểm [i] sang điểm [i] + [step]. */
    private class Edge(val way: Way, val i: Int, val step: Int) { val to get() = way.points[i + step] }

    // Các đường nối nhau dùng chung đúng một toạ độ
    private val edges = HashMap<LatLon, MutableList<Edge>>().also { all ->
        for (w in ways) for (i in w.points.indices) {
            val list = all.getOrPut(w.points[i]) { ArrayList(2) }
            if (i + 1 < w.points.size) list += Edge(w, i, 1)
            if (i > 0 && !w.oneway) list += Edge(w, i, -1)
        }
    }

    /**
     * Đường phía trước khi không dẫn đường: đi thẳng qua ngã tư, vào vòng xuyến thì ra ở lối đối diện.
     * [way]: đường đang chạy; [heading] null thì theo chiều vẽ của đường.
     */
    fun ahead(at: LatLon, heading: Float?, way: Way): Ahead? {
        val mLon = M * cos(Math.toRadians(at.lat))
        var seg = 0; var part = 0.0; var best = Double.MAX_VALUE
        for (i in 1 until way.points.size) {
            val a = way.points[i - 1]; val b = way.points[i]
            val ax = (a.lon - at.lon) * mLon; val ay = (a.lat - at.lat) * M
            val dx = (b.lon - a.lon) * mLon; val dy = (b.lat - a.lat) * M
            val len2 = dx * dx + dy * dy
            if (len2 == 0.0) continue
            val t = (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
            val x = ax + t * dx; val y = ay + t * dy
            if (x * x + y * y < best) { best = x * x + y * y; seg = i; part = t }
        }
        if (seg == 0) return null
        val a = way.points[seg - 1]; val b = way.points[seg]
        val step = if (!way.oneway && heading != null && turn(bearing(a, b), heading.toDouble()) > 90) -1 else 1
        val here = LatLon(a.lat + (b.lat - a.lat) * part, a.lon + (b.lon - a.lon) * part)

        val path = ArrayList<LatLon>()
        var back = if (step > 0) seg - 1 else seg; var length = 0.0; var last = here
        while (back in way.points.indices && length < BACK) { val p = way.points[back]; length += p.distanceTo(last); path += p; last = p; back -= step }
        path.reverse()
        val along = length
        if (path.isEmpty() || path.last() != here) path += here

        var edge = Edge(way, if (step > 0) seg - 1 else seg, step)
        var from = here; length = 0.0
        var entry = heading?.toDouble() ?: bearing(a, b)
        var steps = 0
        while (true) {
            val node = edge.to
            if (node != from) { path += node; length += from.distanceTo(node) }
            if (length > AHEAD || ++steps > 500) break
            val now = if (node != from) bearing(from, node) else entry
            val origin = edge.way.points[edge.i]
            val options = edges[node].orEmpty().filter { it.to != origin }
            val next = if (edge.way.round) {
                options.filter { !it.way.round }.minByOrNull { turn(reach(it), entry) }?.takeIf { turn(reach(it), entry) < 55 } ?: options.firstOrNull { it.way.round }
            } else {
                options.minByOrNull { turn(bearing(node, it.to), now) - (if (it.way === edge.way) 20 else 0) - (if (it.way.name.isNotEmpty() && it.way.name == edge.way.name) 15 else 0) }
                    ?.also { if (it.way.round) entry = now }
            } ?: break
            from = node; edge = next
        }
        if (path.size < 2) return null
        return Ahead(Route(path, emptyList(), 0.0), along, near(at, way))
    }

    /** Các đường trong tầm nhìn, cùng tầng với xe: cầu vượt và hầm không phải là giao lộ. */
    fun near(at: LatLon, way: Way?): List<Side> {
        val dLat = SIGHT / M; val dLon = dLat / cos(Math.toRadians(at.lat))
        fun side(v: Double, low: Double, high: Double) = if (v < low) -1 else if (v > high) 1 else 0
        return ways.filter { w ->
            w.layer == (way?.layer ?: 0) && (1 until w.points.size).any { i ->
                val a = w.points[i - 1]; val b = w.points[i]
                val la = side(a.lat, at.lat - dLat, at.lat + dLat); val lb = side(b.lat, at.lat - dLat, at.lat + dLat)
                val oa = side(a.lon, at.lon - dLon, at.lon + dLon); val ob = side(b.lon, at.lon - dLon, at.lon + dLon)
                !(la != 0 && la == lb || oa != 0 && oa == ob)
            }
        }.sortedBy { w -> w.points.minOf { it.distanceTo(at) } }.take(MAX_SIDES).map { Side(it.points, half(it)) }
    }

    /** Hướng của một lối ra tính trên vài chục mét đầu, vì ngay sát vòng xuyến đường thường uốn. */
    private fun reach(e: Edge): Double {
        val start = e.way.points[e.i]; var i = e.i + e.step
        while (i + e.step in e.way.points.indices && start.distanceTo(e.way.points[i]) < 30) i += e.step
        return bearing(start, e.way.points[i])
    }

    companion object {
        private const val M = 111_195.0
        private const val BACK = 30.0
        private const val AHEAD = 320.0
        /** Xa hơn thì nhỏ quá không thấy, chỉ tốn máy. */
        const val SIGHT = 130.0
        private const val MAX_SIDES = 24

        fun half(w: Way) = if (w.round) 4f else ((w.lanes ?: if (w.kind == "residential" || w.kind == "living_street") 1 else 2) * 1.6f + 0.8f).coerceIn(2.6f, 5.4f)
        private fun bearing(a: LatLon, b: LatLon) = Math.toDegrees(atan2((b.lon - a.lon) * cos(Math.toRadians(a.lat)), b.lat - a.lat))
        private fun turn(a: Double, b: Double) = abs((a - b + 540).mod(360.0) - 180)

        /** Cắt một đường gấp khúc (x, y) theo khung nhìn, trả về từng khúc còn thấy. */
        fun clip(p: FloatArray, left: Float, bottom: Float, right: Float, top: Float): List<FloatArray> {
            val out = ArrayList<FloatArray>(); var run = ArrayList<Float>()
            fun flush() { if (run.size >= 4) out += run.toFloatArray(); run = ArrayList() }
            for (i in 0 until p.size / 2 - 1) {
                val x = p[i * 2]; val y = p[i * 2 + 1]; val dx = p[i * 2 + 2] - x; val dy = p[i * 2 + 3] - y
                var t0 = 0f; var t1 = 1f
                fun edge(d: Float, room: Float) { if (d == 0f) { if (room < 0) t1 = -1f } else { val t = room / d; if (d > 0) t1 = minOf(t1, t) else t0 = maxOf(t0, t) } }
                edge(dx, right - x); edge(-dx, x - left); edge(dy, top - y); edge(-dy, y - bottom)
                if (t0 >= t1) { flush(); continue }
                if (t0 > 0 || run.isEmpty()) { flush(); run.add(x + dx * t0); run.add(y + dy * t0) }
                run.add(x + dx * t1); run.add(y + dy * t1)
                if (t1 < 1) flush()
            }
            flush()
            return out
        }
    }
}
