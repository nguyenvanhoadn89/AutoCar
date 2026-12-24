package vn.autocar.headunit

import android.location.Location
import android.os.Handler
import com.nhaceq.app.Diag
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Giới hạn tốc độ. [known]: lấy từ biển báo có trên bản đồ; false là ước tính theo luật, có thể sai. */
data class Limit(val kmh: Int, val known: Boolean)

/** Một đoạn đường ô tô của OpenStreetMap. [forward], [backward]: tốc độ theo chiều vẽ và chiều ngược lại. */
class Way(val name: String, val kind: String, val forward: Int?, val backward: Int?, val oneway: Boolean, val lanes: Int?, val points: List<LatLon>,
    /** Vòng xuyến. */ val round: Boolean = false,
    /** Tầng: cầu vượt trên 0, hầm dưới 0. */ val layer: Int = 0)

/** Các đường quanh một điểm, tra được ngay trên máy mà không phải hỏi mạng mỗi giây. */
class RoadMap(val center: LatLon, val ways: List<Way>) {
    val net = RoadNet(ways)
    class Hit(val way: Way, val limit: Limit?)

    /** Đường xe đang chạy. Có [heading] thì bỏ đường cắt ngang; [last] được ưu tiên để không nhảy sang đường song song. */
    fun at(p: LatLon, heading: Float?, last: Way? = null): Hit? {
        val mLat = 111_195.0
        val mLon = mLat * cos(Math.toRadians(p.lat))
        var best: Way? = null; var bestScore = Double.MAX_VALUE; var against = false
        for (w in ways) for (i in 1 until w.points.size) {
            val ax = (w.points[i - 1].lon - p.lon) * mLon; val ay = (w.points[i - 1].lat - p.lat) * mLat
            val dx = (w.points[i].lon - p.lon) * mLon - ax; val dy = (w.points[i].lat - p.lat) * mLat - ay
            val len2 = dx * dx + dy * dy
            if (len2 == 0.0) continue
            val t = (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
            val away = hypot(ax + t * dx, ay + t * dy)
            if (away > FAR) continue
            val turn = if (heading == null) 0.0 else abs((Math.toDegrees(atan2(dx, dy)) - heading + 540).mod(360.0) - 180)
            val reverse = turn > 90
            val angle = if (reverse && !w.oneway) 180 - turn else turn
            if (angle > 40) continue
            val score = away + angle / 5 - if (last != null && (w === last || w.name.isNotEmpty() && w.name == last.name && w.kind == last.kind)) 8 else 0
            if (score < bestScore) { bestScore = score; best = w; against = reverse }
        }
        val w = best ?: return null
        val sign = if (against) w.backward else w.forward
        return Hit(w, if (sign != null) Limit(sign, true) else guess(w, p))
    }

    /**
     * Thông tư 38/2024/TT-BGTVT, xe con, khi không có biển: đường đôi hoặc một chiều từ hai làn là 60 trong khu đông dân cư và
     * 90 bên ngoài; đường còn lại là 50 và 80. Khu đông dân cư do biển quy định, ở đây chỉ đoán theo mật độ đường nhà dân.
     * Cao tốc và đường nhánh luôn theo biển nên không đoán.
     */
    private fun guess(w: Way, p: LatLon): Limit? {
        if (w.kind == "motorway" || w.kind.endsWith("_link")) return null
        if (w.kind == "residential" || w.kind == "living_street") return Limit(50, false)
        val wide = w.oneway && (w.lanes ?: if (w.kind in MAJOR) 2 else 1) >= 2
        val town = ways.count { it.kind == "residential" && it.points.any { q -> abs(q.lat - p.lat) < 0.003 && q.distanceTo(p) < 300 } } >= 6
        return Limit(if (town) { if (wide) 60 else 50 } else { if (wide) 90 else 80 }, false)
    }

    companion object {
        const val RADIUS = 1_000
        private const val FAR = 30.0
        private val MAJOR = setOf("trunk", "primary", "secondary")

        fun query(c: LatLon) = "[out:json][timeout:15];way[highway~\"^(motorway|trunk|primary|secondary|tertiary|unclassified|residential|living_street)(_link)?$\"]" +
            "(around:$RADIUS,${"%.5f,%.5f".format(java.util.Locale.US, c.lat, c.lon)});out tags geom;"

        fun parse(center: LatLon, json: String): RoadMap = try {
            val a = JSONObject(json).getJSONArray("elements")
            RoadMap(center, (0 until a.length()).mapNotNull { i ->
                val o = a.getJSONObject(i)
                val g = o.optJSONArray("geometry") ?: return@mapNotNull null
                val tags = o.optJSONObject("tags") ?: return@mapNotNull null
                val points = (0 until g.length()).mapNotNull { g.optJSONObject(it) }.map { LatLon(it.getDouble("lat"), it.getDouble("lon")) }
                val both = kmh(tags.optString("maxspeed"))
                val oneway = tags.optString("oneway")
                Way(tags.optString("name"), tags.optString("highway"), kmh(tags.optString("maxspeed:forward")) ?: both, kmh(tags.optString("maxspeed:backward")) ?: both,
                    oneway == "yes" || oneway == "-1" || tags.optString("junction").let { it == "roundabout" || it == "circular" } || tags.optString("highway") == "motorway",
                    tags.optString("lanes").toIntOrNull(), if (oneway == "-1") points.asReversed() else points,
                    tags.optString("junction").let { it == "roundabout" || it == "circular" }, tags.optString("layer").toIntOrNull() ?: 0)
            })
        } catch (e: JSONException) { throw IOException("Máy chủ trả dữ liệu sai", e) }

        private fun kmh(s: String) = s.removeSuffix("km/h").trim().toIntOrNull()?.takeIf { it in 5..130 }
    }
}

/** Theo dõi giới hạn của đường đang đi và báo khi xe chạy quá. Chỉ dùng trên luồng chính; mạng chạy ở luồng nền. */
class SpeedGuard(private val main: Handler, private val load: (LatLon) -> RoadMap, private val warn: (Limit) -> Unit) {
    private val io = Executors.newSingleThreadExecutor()
    private var map: RoadMap? = null
    private var busy = false
    private var retryAt = 0L
    private var way: Way? = null
    private var pending: Limit? = null
    private var pendingCount = 0
    private var overCount = 0
    private var warnedAt = 0L

    var limit: Limit? = null; private set
    var over = false; private set
    /** Đường và giao lộ phía trước; null khi chưa biết xe đang ở đường nào. */
    var ahead: Ahead? = null; private set
    private var lastHeading: Float? = null

    fun onLocation(l: Location) {
        val at = LatLon(l.latitude, l.longitude)
        val heading = if (l.hasBearing() && l.speed > 3) l.bearing else null
        fetch(at, heading, l.time)

        val hit = map?.takeIf { it.center.distanceTo(at) < RoadMap.RADIUS }?.at(at, heading, way)
        if (hit != null) way = hit.way
        if (heading != null) lastHeading = heading
        ahead = if (hit == null) null else map?.net?.ahead(at, lastHeading, hit.way)
        val found = hit?.limit
        // GPS lệch vài mét hoặc đi ngang ngã tư: phải thấy hai lần liền mới đổi, mất dấu thì giữ thêm vài giây.
        if (found == limit) pendingCount = 0
        else {
            pendingCount = if (found == pending) pendingCount + 1 else 1
            pending = found
            if (limit == null || pendingCount >= if (found == null) 4 else 2) { limit = found; pendingCount = 0; overCount = 0; warnedAt = 0 }
        }

        val now = limit
        val speed = (l.speed * 3.6).roundToInt()
        over = now != null && speed > now.kmh
        overCount = if (now != null && now.known && speed >= now.kmh + MARGIN) overCount + 1 else 0
        if (overCount >= 2 && (warnedAt == 0L || abs(l.time - warnedAt) >= REPEAT)) { warnedAt = l.time; warn(now!!) }
        else if (!over) warnedAt = 0
    }

    /** Tải trước vùng phía trước xe, khoảng mỗi cây số một lần. */
    private fun fetch(at: LatLon, heading: Float?, time: Long) {
        if (busy || time < retryAt && retryAt - time < 60_000) return
        if ((map?.center?.distanceTo(at) ?: Double.MAX_VALUE) < RoadMap.RADIUS * 0.6) return
        val ahead = if (heading == null) 0.0 else 400.0
        val rad = Math.toRadians((heading ?: 0f).toDouble())
        val center = LatLon(at.lat + ahead * cos(rad) / 111_195, at.lon + ahead * kotlin.math.sin(rad) / (111_195 * cos(Math.toRadians(at.lat))))
        busy = true
        io.execute {
            val r = try { Result.success(load(center)) } catch (e: Exception) { Result.failure(e) }
            main.post {
                busy = false
                r.onSuccess { map = it; retryAt = time + 8_000 }
                    .onFailure { retryAt = time + 30_000; Diag.note("không tải được giới hạn tốc độ", it) }
            }
        }
    }

    private companion object {
        /** Quá ngần này km/h mới kêu; vượt giới hạn thì đổi màu ngay. */
        const val MARGIN = 3
        const val REPEAT = 20_000L
    }
}
