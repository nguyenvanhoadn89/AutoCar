package vn.autocar.headunit

import okhttp3.Request
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext

/** Gọi máy chủ thật (-Plive), CHỈ tin các CA kèm trong app để chắc rằng kho CA cũ của Android 6 không ảnh hưởng. */
class LiveTest {
    private fun http(protocol: String) = ExtendedTrust.only(File("src/main/assets/certs").listFiles()!!.map { f ->
        f.inputStream().use { CertificateFactory.getInstance("X.509").generateCertificate(it) as X509Certificate }
    }).let { trust -> client(SSLContext.getInstance(protocol).apply { init(null, arrayOf(trust), null) }, trust) }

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