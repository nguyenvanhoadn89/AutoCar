package vn.autocar.headunit

import android.location.Location
import android.os.Handler
import android.os.SystemClock
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** Thời tiết quanh xe. [rain]: khả năng mưa cao nhất trong vài giờ tới, phần trăm. */
data class Weather(val temp: Int, val sky: String, val rain: Int) {
    val wet get() = sky.startsWith("Mưa") || sky.startsWith("Dông")

    companion object {
        fun parse(json: String): Weather = try {
            val o = JSONObject(json)
            val now = o.getJSONObject("current")
            val rain = o.optJSONObject("hourly")?.optJSONArray("precipitation_probability")
            Weather(now.getDouble("temperature_2m").roundToInt(), sky(now.getInt("weather_code")), (0 until (rain?.length() ?: 0)).maxOfOrNull { rain!!.optInt(it) } ?: 0)
        } catch (e: JSONException) { throw IOException("Máy chủ trả dữ liệu sai", e) }

        /** Mã thời tiết WMO. */
        private fun sky(code: Int) = when (code) {
            0 -> "Trời quang"
            1 -> "Ít mây"
            2 -> "Có mây"
            3 -> "Nhiều mây"
            45, 48 -> "Sương mù"
            in 51..57 -> "Mưa phùn"
            61, 66 -> "Mưa nhỏ"
            63 -> "Mưa vừa"
            65, 67 -> "Mưa to"
            in 71..77, 85, 86 -> "Có tuyết"
            80, 81 -> "Mưa rào"
            82 -> "Mưa rào to"
            in 95..99 -> "Dông"
            else -> ""
        }
    }
}

/** Hỏi thời tiết thưa thớt theo vị trí xe. Chỉ dùng trên luồng chính, [load] chạy ở luồng nền. */
class WeatherWatch(private val main: Handler, private val load: (LatLon) -> Weather, private val changed: () -> Unit) {
    private val io = Executors.newSingleThreadExecutor()
    private var latest: Weather? = null
    private var at: LatLon? = null
    private var loadedAt = 0L
    private var askedAt = 0L
    private var busy = false

    /** null khi chưa tải được hoặc đã quá cũ. */
    val now: Weather? get() = latest?.takeIf { SystemClock.elapsedRealtime() - loadedAt < STALE }

    fun onLocation(l: Location) {
        val t = SystemClock.elapsedRealtime()
        val here = near(l.latitude, l.longitude)
        val fresh = latest != null && t - loadedAt < EVERY && at!!.distanceTo(here) < 20_000
        if (busy || fresh || askedAt != 0L && t - askedAt < RETRY) return
        busy = true; askedAt = t
        io.execute {
            val r = try { load(here) } catch (e: Exception) { null }
            main.post {
                busy = false
                if (r != null) { latest = r; at = here; loadedAt = SystemClock.elapsedRealtime(); changed() }
            }
        }
    }

    companion object {
        const val EVERY = 30 * 60_000L
        const val RETRY = 2 * 60_000L
        const val STALE = 2 * 3_600_000L
        /** Làm tròn khoảng 10 km: đủ cho thời tiết, không gửi vị trí chính xác của xe. */
        fun near(lat: Double, lon: Double) = LatLon((lat * 10).roundToInt() / 10.0, (lon * 10).roundToInt() / 10.0)
    }
}
