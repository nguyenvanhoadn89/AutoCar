package vn.autocar.headunit

import okhttp3.Dns
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.net.URL
import java.net.UnknownHostException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext

/** Gọi máy chủ thật (-Plive), CHỈ tin các CA kèm trong app để chắc rằng kho CA cũ của Android 6 không ảnh hưởng. */
class LiveTest {
    private fun http(protocol: String) = ExtendedTrust.only(File("src/main/assets/certs").listFiles()!!.map { f ->
        f.inputStream().use { CertificateFactory.getInstance("X.509").generateCertificate(it) as X509Certificate }
    }).let { trust -> client(SSLContext.getInstance(protocol).apply { init(null, arrayOf(trust), null) }, trust).newBuilder().dns(DNS).build() }

    /** DNS của máy phát triển hay không tìm thấy openstreetmap.org: khi đó hỏi Google DNS. Chỉ dùng trong test, app không đặt DNS riêng. */
    private val DNS = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> = try { Dns.SYSTEM.lookup(hostname) } catch (e: UnknownHostException) {
            val reply = URL("https://8.8.8.8/resolve?type=A&name=$hostname").readText()
            Regex("\"data\":\\s*\"([0-9.]+)\"").findAll(reply).map { InetAddress.getByName(it.groupValues[1]) }.toList()
                .ifEmpty { throw e }.also { println("DNS của máy không thấy $hostname, đã hỏi Google DNS") }
        }
    }

    @Before fun onlyWhenAsked() = assumeTrue(System.getProperty("live") == "true")

    @Test fun searchesAndRoutesInHanoi() {
        val maps = MapService(http("TLSv1.3"))
        val lake = maps.search("Hồ Hoàn Kiếm", LatLon(21.03, 105.83)).first()
        assertTrue(lake.at.distanceTo(LatLon(21.0288, 105.8525)) < 1_000)
        val route = maps.route(LatLon(21.0378, 105.8342), lake.at)!!
        assertTrue(route.length in 1_500.0..8_000.0)
        assertEquals("Đến nơi", route.steps.last().text)
        println("${Route.formatDistance(route.length)}: " + route.steps.joinToString(" > ") { it.text })
    }

    /** Cùng điểm đến ở phía tây, xe đang chạy hướng đông: tuyến phải bắt đầu theo hướng xe. */
    @Test fun routeStartsInTheDirectionOfTravel() {
        val maps = MapService(http("TLSv1.3"))
        val from = LatLon(16.0600, 108.2100); val to = LatLon(16.0500, 108.2000) // đường Nguyễn Văn Linh, xa ngã tư
        for (heading in listOf(90f, 270f)) {
            val r = maps.route(from, to, heading)!!
            val start = r.progress(r.points.first()).bearing
            println("hướng xe $heading, tuyến bắt đầu $start, dài ${r.length.toInt()} m")
            assertTrue(kotlin.math.abs((start - heading + 540).mod(360.0) - 180) < 75)
        }
    }

    @Test fun readsWeatherInDaNang() {
        val w = MapService(http("TLSv1.3")).weather(LatLon(16.1, 108.2))
        println("thời tiết: $w")
        assertTrue(w.temp in 5..45 && w.sky.isNotEmpty() && w.rain in 0..100)
    }

    @Test fun namesRoadsInVietnam() {
        val maps = MapService(http("TLSv1.3"))
        val names = listOf(LatLon(16.0680, 108.2230) to null, LatLon(16.0680, 108.2230) to 90f, LatLon(21.0245, 105.8412) to null).map { (at, heading) -> maps.road(at, heading) }
        println("tên đường: $names")
        val osrm = Request.Builder().url("https://router.project-osrm.org/nearest/v1/driving/108.2230,16.0680?number=1&bearings=90,40").build()
        println("tên đường OSRM: " + http("TLSv1.3").newCall(osrm).execute().use { "${it.code} ${MapService.parseRoad(it.body!!.string())}" })
        assertFalse("không lấy cầu đi bộ", names.last()!!.contains("đi bộ"))
        assertTrue(names.all { !it.isNullOrBlank() })
    }

    /** osmdroid tải ảnh bằng TLS 1.2 của Android 6. */
    @Test fun loadsMapTileOverTls12() {
        val r = Request.Builder().url("https://tile.openstreetmap.org/12/3252/1803.png").header("User-Agent", MapService.USER_AGENT).build()
        http("TLSv1.2").newCall(r).execute().use { assertEquals(200, it.code); assertEquals("image/png", it.header("Content-Type")) }
    }

    /** Đi đúng đường của tính năng cập nhật: hỏi bản mới nhất, tải APK, đối chiếu SHA-256. */
    @Test fun downloadsTheLatestRelease() {
        val dir = java.nio.file.Files.createTempDirectory("update").toFile()
        val updater = Updater(object : android.content.ContextWrapper(null) { override fun getCacheDir() = dir }, http("TLSv1.3"))
        val r = updater.latest()!!
        // GitHub có thể đang giới hạn IP này, khi đó app dùng đường dự phòng
        val page = updater.latestFromPage()!!
        assertEquals(r.version, page.version); assertEquals(r.url, page.url)
        assertTrue(r.sha256.length == 64 || r.size == 0L)
        var last = 0
        val apk = updater.download(r) { last = it }
        assertTrue(apk.length() > 5_000_000 && (r.size == 0L || r.size == apk.length())); assertEquals(100, last)
        dir.deleteRecursively()
    }
}