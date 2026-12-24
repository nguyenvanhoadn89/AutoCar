package vn.autocar.headunit

import android.content.Context
import com.nhaceq.app.time.ClockTrustManager
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.conscrypt.Conscrypt
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

data class Place(val name: String, val detail: String, val at: LatLon)

/** Tin các CA của hệ thống, cộng thêm CA mới đi kèm app vì kho CA của Android 6 đã cũ. */
class ExtendedTrust(extra: List<X509Certificate>) : X509TrustManager {
    private val system = manager(null)
    private val bundled = only(extra)

    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) =
        try { bundled.checkServerTrusted(chain, authType) } catch (e: CertificateException) { system.checkServerTrusted(chain, authType) }
    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = system.checkClientTrusted(chain, authType)
    override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers + bundled.acceptedIssuers

    companion object {
        fun from(c: Context): ExtendedTrust {
            val f = CertificateFactory.getInstance("X.509")
            return ExtendedTrust(c.assets.list("certs")!!.map { n -> c.assets.open("certs/$n").use { f.generateCertificate(it) as X509Certificate } })
        }

        /** Chỉ tin các CA này. */
        fun only(cas: List<X509Certificate>) = manager(KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            cas.forEachIndexed { i, c -> setCertificateEntry("ca$i", c) }
        })

        private fun manager(ks: KeyStore?) = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            .apply { init(ks) }.trustManagers.filterIsInstance<X509TrustManager>().first()
    }
}

/** Thêm CA mới cho osmdroid và ảnh bìa YouTube, vốn tải bằng HttpsURLConnection của hệ thống. Gọi trước khi tạo bản đồ. */
fun trustNewCas(context: Context) = HttpsURLConnection.setDefaultSSLSocketFactory(trust(context).socketFactory())

/** Kèm CA mới, và vẫn kết nối được khi giờ của đầu xe bị sai (hay gặp khi ắc quy bị ngắt). */
private fun trust(context: Context) = ClockTrustManager.around(ExtendedTrust.from(context))

private fun systemTls(trust: X509TrustManager) = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }

/** HTTPS chạy được với máy chủ đời mới trên Android 6. */
fun secureClient(context: Context): OkHttpClient {
    val trust = trust(context)
    var ssl = systemTls(trust)
    // Không nạp được thư viện TLS 1.3 thì vẫn còn TLS 1.2 của hệ thống (chỉ mất phần tìm đường).
    attempt("TLS 1.3") { ssl = SSLContext.getInstance("TLS", Conscrypt.newProvider()).apply { init(null, arrayOf(trust), null) } }
    return client(ssl, trust)
}

fun client(ssl: SSLContext, trust: X509TrustManager): OkHttpClient = OkHttpClient.Builder().sslSocketFactory(ssl.socketFactory, trust)
    .connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()

interface MapSource {
    fun search(text: String, near: LatLon?): List<Place>
    /** null nếu không có đường ô tô. [heading]: hướng xe đang chạy, để tuyến đi tiếp phía trước thay vì bắt quay đầu. */
    fun route(from: LatLon, to: LatLon, heading: Float? = null): Route?
    /** Tên đường tại chỗ xe đứng; [heading] là hướng xe chạy, null khi đứng yên. null nếu không có tên. */
    fun road(at: LatLon, heading: Float?): String?
}

/** Tìm địa điểm (Nominatim) và tìm đường (OSRM) trên dữ liệu OpenStreetMap. Các hàm chặn luồng gọi. */
class MapService(private val http: OkHttpClient) : MapSource {
    override fun search(text: String, near: LatLon?): List<Place> {
        val url = "https://nominatim.openstreetmap.org/search".toHttpUrl().newBuilder()
            .addQueryParameter("format", "jsonv2").addQueryParameter("limit", "10")
            .addQueryParameter("accept-language", "vi").addQueryParameter("q", text)
        // Ưu tiên (không giới hạn) kết quả trong khoảng 100 km quanh xe.
        if (near != null) url.addQueryParameter("viewbox", listOf(near.lon - 1, near.lat + 1, near.lon + 1, near.lat - 1).joinToString(",") { "%.3f".format(Locale.US, it) })
        return parsePlaces(get(url.build().toString()))
    }

    override fun route(from: LatLon, to: LatLon, heading: Float?): Route? {
        // Không có đường nào theo hướng xe, hoặc máy chủ chọn nhầm hẻm ở xa chỉ vì nó đúng hướng, thì tìm như bình thường.
        if (heading != null) find(from, to, "&bearings=${heading.toInt().mod(360)},60;")?.takeIf { it.points.first().distanceTo(from) < 60 }?.let { return it }
        return find(from, to, "")
    }

    private fun find(from: LatLon, to: LatLon, extra: String): Route? {
        val path = "%.6f,%.6f;%.6f,%.6f".format(Locale.US, from.lon, from.lat, to.lon, to.lat)
        val query = "?overview=full&geometries=geojson&steps=true$extra"
        val json = try { get("https://router.project-osrm.org/route/v1/driving/$path$query") }
        catch (e: IOException) { get("https://routing.openstreetmap.de/routed-car/route/v1/driving/$path$query") }
        return try { Route.fromOsrm(json) } catch (e: JSONException) { throw IOException("Máy chủ trả dữ liệu sai", e) }
    }

    override fun road(at: LatLon, heading: Float?): String? {
        // Hướng xe giúp không nhầm sang đường cắt ngang ở ngã tư.
        val bearing = heading?.let { "&bearings=${it.toInt().mod(360)},40" } ?: ""
        val name = try { parseRoad(get("https://router.project-osrm.org/nearest/v1/driving/%.6f,%.6f?number=1".format(Locale.US, at.lon, at.lat) + bearing)) }
        catch (e: IOException) { null }
        return name ?: parseAddress(get("https://nominatim.openstreetmap.org/reverse?format=jsonv2&zoom=16&accept-language=vi&lat=%.6f&lon=%.6f".format(Locale.US, at.lat, at.lon)))
    }

    /** Các đường quanh [center] kèm giới hạn tốc độ (Overpass). */
    fun roads(center: LatLon): RoadMap {
        fun ask(host: String) = get("https://$host/api/interpreter".toHttpUrl().newBuilder().addQueryParameter("data", RoadMap.query(center)).build().toString())
        return RoadMap.parse(center, try { ask("overpass-api.de") } catch (e: IOException) { ask("overpass.private.coffee") })
    }

    private fun get(url: String): String =
        http.newCall(Request.Builder().url(url).header("User-Agent", USER_AGENT).build()).execute().use {
            val body = it.body?.string() ?: ""
            if (it.code == 400 && ("NoRoute" in body || "NoSegment" in body)) return body // OSRM báo không có đường bằng mã 400
            if (!it.isSuccessful) throw IOException("HTTP ${it.code}")
            body
        }

    companion object {
        /** Chính sách của OpenStreetMap yêu cầu mỗi ứng dụng tự nhận diện. */
        const val USER_AGENT = "AutoCarHeadUnit/1.0"

        /** Đường ô tô gần nhất theo OSRM; xa quá thì xe đang ở bãi đỗ hoặc đường chưa có trên bản đồ. */
        fun parseRoad(json: String): String? = try {
            JSONObject(json).getJSONArray("waypoints").getJSONObject(0).takeIf { it.optDouble("distance", 0.0) < 50 }?.optString("name")?.ifBlank { null }
        } catch (e: JSONException) { throw IOException("Máy chủ trả dữ liệu sai", e) }

        fun parseAddress(json: String): String? = try {
            JSONObject(json).optJSONObject("address")?.optString("road")?.ifBlank { null }
        } catch (e: JSONException) { throw IOException("Máy chủ trả dữ liệu sai", e) }

        fun parsePlaces(json: String): List<Place> = try {
            val a = JSONArray(json)
            (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
                val full = o.optString("display_name")
                val name = o.optString("name").ifBlank { full.substringBefore(",") }
                Place(name, full.removePrefix(name).trimStart(',', ' '), LatLon(o.getString("lat").toDouble(), o.getString("lon").toDouble()))
            }
        } catch (e: JSONException) { throw IOException("Máy chủ trả dữ liệu sai", e) }
    }
}