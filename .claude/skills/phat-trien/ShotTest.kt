package vn.autocar.headunit

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.location.Location
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.media3.session.MediaSessionService
import com.nhaceq.app.PlayerService
import com.nhaceq.app.YoutubePage
import com.nhaceq.app.R as Y
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Vẽ các màn hình ra build/shot-*.png (nền bản đồ trống vì không tải ảnh). Vẽ thật cần SDK 28+, Android 6 không vẽ được. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1024dp-h600dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
abstract class Shots(private val size: String = "") {
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun shot(a: Activity, name: String) {
        idle()
        val v = a.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File("build/shot-$size${(a.applicationContext as CarApp).core.dayNight.name.lowercase()}-$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun at(lat: Double, lon: Double, b: Float) = Location("gps").apply {
        latitude = lat; longitude = lon; speed = 12f; bearing = b; accuracy = 5f; time = 1_000; elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
    }

    /** Tab YouTube với dữ liệu và ảnh thật, cần mạng. */

    private fun settle(seconds: Int, ok: () -> Boolean = { false }) {
        val end = System.nanoTime() + seconds * 1_000_000_000L
        while (System.nanoTime() < end && !ok()) { idle(); Thread.sleep(50) }
    }

    protected fun youtube(mode: DayNight) {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.READ_CONTACTS)
        app.core.dayNight = mode
        app.core.start()
        YoutubePage.setNight(mode == DayNight.NIGHT)
        val service = Robolectric.buildService(PlayerService::class.java).create()
        shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(app, PlayerService::class.java),
            service.get().onBind(Intent(MediaSessionService.SERVICE_INTERFACE)))
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        a.open(R.id.page_youtube)
        fun <T : View> y(id: Int): T = a.findViewById(id)
        fun row(i: Int) = y<ViewGroup>(Y.id.yt_rows).getChildAt(i).findViewById<ViewGroup>(Y.id.yt_row_list)
        settle(40) { row(0).childCount > 3 && row(1).childCount > 3 }
        settle(5)
        shot(a, "yt-home")
        row(1).getChildAt(0).performClick(); settle(6)
        shot(a, "yt-playing")
        y<ScrollView>(Y.id.yt_home).scrollTo(0, 2_000); settle(1); shot(a, "yt-home-2")
        y<ViewGroup>(Y.id.yt_rows).getChildAt(1).findViewById<View>(Y.id.yt_row_all).performClick(); settle(3); shot(a, "yt-all")
        y<View>(Y.id.yt_search).performClick(); y<TextView>(Y.id.yt_input).text = "bolero"; y<View>(Y.id.yt_go).performClick()
        settle(20) { y<ViewGroup>(Y.id.yt_list).childCount > 3 }; settle(3); shot(a, "yt-search")
        a.open(R.id.page_home); shot(a, "yt-main")
        // Mở bằng tên lớp vì AppCompat không nằm trên classpath biên dịch của :app
        for ((n, c) in listOf("player" to "Player", "video" to "Video", "login" to "Login")) {
            val type = Class.forName("com.nhaceq.app.${c}Activity").asSubclass(Activity::class.java)
            val s = Robolectric.buildActivity(type).setup().get(); settle(3); shot(s, "yt-$n")
        }
        service.destroy()
    }


    protected fun shots(mode: DayNight) {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.READ_CONTACTS)
        app.core.dayNight = mode
        app.core.start()
        val nav = app.core.nav
        val route = Route(listOf(LatLon(21.0278, 105.8342), LatLon(21.0278, 105.8420), LatLon(21.0340, 105.8420), LatLon(21.0340, 105.8500)),
            listOf(Step(0.0, "Xuất phát"), Step(810.0, "Rẽ trái vào Phố Tràng Thi", -90), Step(1500.0, "Rẽ phải vào Phố Hàng Gai", 90), Step(2330.0, "Đến nơi")), 420.0)
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        nav.onLocation(at(21.0278, 105.8342, 90f))
        app.sendBroadcast(Intent(PhoneLink.TRACK_EVENT)
            .putExtra("${PhoneLink.AVRCP_NS}.extra.METADATA", MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Diễm xưa")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Khánh Ly").putLong(MediaMetadata.METADATA_KEY_DURATION, 247_000).build())
            .putExtra("${PhoneLink.AVRCP_NS}.extra.PLAYBACK", PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 65_000, 1f).build()))
        shot(a, "home")
        a.open(R.id.page_map); shot(a, "map")
        fun set(n: String, v: Any?) = Navigator::class.java.getDeclaredField(n).apply { isAccessible = true }.set(nav, v)
        set("destination", Place("Hồ Hoàn Kiếm", "Phường Hoàn Kiếm, Hà Nội", LatLon(21.0340, 105.8500))); set("route", route); set("progress", route.progress(LatLon(21.0278, 105.8342)))
        nav.onLocation(at(21.0278, 105.8342, 90f)); shot(a, "route")
        nav.startGuiding(); nav.onLocation(at(21.0278, 105.8400, 90f)); shot(a, "guiding")
        a.open(R.id.page_home); nav.onLocation(at(21.0278, 105.8415, 90f)); shot(a, "home-drive")
        for ((n, p) in listOf("music" to R.id.page_music, "phone" to R.id.page_phone, "eq" to R.id.page_eq, "settings" to R.id.page_settings)) { a.open(p); shot(a, n) }
        idle(); a.findViewById<android.view.View>(R.id.call).visibility = 0; shot(a, "call"); a.findViewById<android.view.View>(R.id.call).visibility = 8
        app.core.eq.config = app.core.eq.config.withGains(com.nhaceq.app.eq.EqPresets.gains(4)); a.open(R.id.page_eq); shot(a, "eq")
        app.core.music.folders = listOf("Bolero", "Nhạc trẻ", "Remix", "Thiếu nhi").mapIndexed { i, n -> MusicFolder("/storage/usb/$n", n, "Ổ USB › Nhạc", List(12 + i) { com.nhaceq.app.Track("file:///$n/$it", "Bài hát số ${it + 1}", "Ca sĩ $n", "", 200L + it) }) }
        a.open(R.id.page_music); shot(a, "music"); app.core.music.opened = "/storage/usb/Bolero"; a.open(R.id.page_music); shot(a, "music-folder")
        a.open(R.id.page_settings); a.findViewById<ScrollView>(R.id.page_settings).run { idle(); scrollTo(0, 420) }; shot(a, "settings-2")
    }
}

// Mỗi lớp một tiến trình, vì trình phát và danh sách YouTube sống theo tiến trình
class DayShotTest : Shots() { @Test fun shot() = shots(DayNight.DAY) }
class NightShotTest : Shots() { @Test fun shot() = shots(DayNight.NIGHT) }
class YoutubeDayShotTest : Shots() { @Test fun shot() = youtube(DayNight.DAY) }
class YoutubeNightShotTest : Shots() { @Test fun shot() = youtube(DayNight.NIGHT) }
/** Đầu xe nhỏ: 1024x600 điểm ảnh nhưng mật độ 240 dpi */
@Config(qualifiers = "w683dp-h400dp-land-hdpi")
class SmallShotTest : Shots("small-") { @Test fun shot() = shots(DayNight.DAY) }
