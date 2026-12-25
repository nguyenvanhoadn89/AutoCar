package vn.autocar.headunit

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.location.Location
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.Parcelable
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.media3.session.MediaSessionService
import com.nhaceq.app.NowPlaying
import com.nhaceq.app.PlayerService
import com.nhaceq.app.Track
import com.nhaceq.app.TrackStore
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/** Chạy trên framework Android 6.0.1 thật (Robolectric). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [23], qualifiers = "w1024dp-h600dp-land-mdpi")
class Android6Test {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun waitFor(what: String, ok: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000
        while (System.nanoTime() < end) { idle(); if (ok()) return; Thread.sleep(10) }
        fail("Hết giờ chờ: $what")
    }

    // --- Dẫn đường ---
    private val straight = Route(listOf(LatLon(21.0, 105.0), LatLon(21.02, 105.0)), listOf(Step(0.0, "Xuất phát"), Step(2224.0, "Đến nơi")), 200.0)
    private val goal = Place("Đích", "", LatLon(21.02, 105.0))
    private fun at(lat: Double, lon: Double, sec: Long) = Location("gps").apply { latitude = lat; longitude = lon; time = sec * 1000; accuracy = 5f; speed = 12f; bearing = 0f }

    private class FakeMaps(val answer: () -> Route?) : MapSource {
        val routes = AtomicInteger()
        override fun road(at: LatLon, heading: Float?): String? = null
        override fun search(text: String, near: LatLon?) = listOf(Place(text, "", LatLon(21.0, 105.0)))
        @Volatile var heading: Float? = null
        override fun route(from: LatLon, to: LatLon, heading: Float?): Route? { this.heading = heading; routes.incrementAndGet(); return answer() }
    }
    private fun navigator(maps: MapSource) = Navigator(app, Handler(Looper.getMainLooper()), maps) {}

    @Test fun guidesToDestinationAndStops() {
        val nav = navigator(FakeMaps { straight })
        nav.select(goal)
        assertEquals("Đang chờ tín hiệu GPS để tìm đường", nav.message)
        nav.onLocation(at(21.0, 105.0, 0)) // có GPS thì tự tìm đường
        waitFor("tuyến đường") { nav.route != null }
        nav.startGuiding()
        nav.onLocation(at(21.01, 105.0, 60))
        assertEquals(1112.0, nav.progress!!.toNext, 20.0)
        nav.onLocation(at(21.0199, 105.0, 120))
        assertFalse(nav.guiding)
        assertEquals("Đã đến Đích", nav.message)
        assertEquals("Đích", nav.recents().single().name)
    }

    @Test fun reroutesOnlyAfterSeveralFixesOffRoute() {
        val maps = FakeMaps { straight }
        val nav = navigator(maps)
        nav.onLocation(at(21.0, 105.0, 0)); nav.select(goal)
        waitFor("tuyến đường") { nav.route != null }
        nav.startGuiding()
        nav.onLocation(at(21.005, 105.005, 20)) // một điểm nhiễu
        nav.onLocation(at(21.005, 105.0, 21))
        nav.onLocation(at(21.005, 105.005, 22)); nav.onLocation(at(21.005, 105.005, 23))
        assertEquals(1, maps.routes.get())
        nav.onLocation(at(21.005, 105.005, 24))
        waitFor("tìm lại đường") { maps.routes.get() == 2 && !nav.busy }
        assertTrue(nav.guiding)
    }

    /** Lệch đường: xin tuyến theo hướng xe đang chạy, không xin chồng khi mạng chậm, không đọc chỉ dẫn cũ. */
    @Test fun reroutesForwardEvenOnSlowNetwork() {
        val gate = java.util.concurrent.Semaphore(1)
        val fresh = Route(listOf(LatLon(21.005, 105.0006), LatLon(21.005, 105.02), LatLon(21.02, 105.0)), listOf(Step(0.0, "Xuất phát"), Step(2000.0, "Rẽ trái vào đường mới")), 300.0)
        var next: Route? = straight
        val maps = FakeMaps { gate.acquire(); next ?: throw IOException() }
        val nav = navigator(maps)
        nav.onLocation(at(21.0, 105.0, 0)); nav.select(goal)
        waitFor("tuyến đường") { nav.route != null }
        nav.startGuiding(); next = null
        // Rẽ phải vào đường ngang: mới cách tuyến 25 m nhưng hướng đã khác hẳn
        fun east(i: Int) = at(21.005, 105.00025 + i * 0.0001, 20L + i).apply { bearing = 90f }
        for (i in 0..2) nav.onLocation(east(i))
        assertTrue(nav.lost); assertEquals("Đang tìm đường mới…", nav.instruction)
        for (i in 3..30) nav.onLocation(east(i)) // mạng chậm hơn 10 giây
        waitFor("đã xin tuyến mới") { maps.routes.get() == 2 }
        assertEquals("không xin chồng", 2, maps.routes.get()); assertEquals(90f, maps.heading)
        gate.release(); waitFor("lần này mất mạng") { !nav.busy }
        assertTrue(nav.instruction!!, nav.instruction!!.contains("Internet")) // không quay lại chỉ dẫn cũ
        next = fresh; gate.release()
        nav.onLocation(east(40)); waitFor("tuyến mới") { nav.route === fresh }
        assertFalse(nav.lost); assertTrue(nav.guiding); assertEquals("Rẽ trái vào đường mới", nav.instruction)
        assertEquals(90.0, nav.progress!!.bearing, 2.0)
    }

    @Test fun reroutesWhenDrivingTheWrongWay() {
        val maps = FakeMaps { straight }
        val nav = navigator(maps)
        nav.onLocation(at(21.01, 105.0, 0)); nav.select(goal)
        waitFor("tuyến đường") { nav.route != null }
        nav.startGuiding()
        for (i in 0..4) nav.onLocation(at(21.01 - i * 0.0001, 105.0, 20L + i).apply { bearing = 180f })
        assertEquals(1, maps.routes.get())
        nav.onLocation(at(21.009, 105.0, 26).apply { bearing = 180f })
        waitFor("tìm lại đường") { maps.routes.get() == 2 }
        assertEquals(180f, maps.heading)
    }

    @Test fun canHandNavigationToGoogleMaps() {
        app.core.start()
        val c = Robolectric.buildActivity(MainActivity::class.java).setup(); val a = c.get()
        app.core.nav.navApp = NavApp.GOOGLE
        app.core.nav.select(goal); a.open(R.id.page_map); idle()
        a.findViewById<View>(R.id.trip_go).performClick()
        val sent = shadowOf(a).nextStartedActivity
        assertEquals("com.google.android.apps.maps", sent.`package`); assertEquals("google.navigation:q=21.02,105.0&mode=d", sent.dataString)
        assertNull(app.core.nav.destination)
        c.pause().stop().destroy()
    }

    @Test fun handsNavigationToNavitelWithCoordinates() {
        app.core.start()
        val c = Robolectric.buildActivity(MainActivity::class.java).setup(); val a = c.get()
        shadowOf(a.packageManager).installPackage(android.content.pm.PackageInfo().apply { packageName = "com.navitel" })
        app.core.nav.navApp = NavApp.NAVITEL
        app.core.nav.select(goal); a.open(R.id.page_map); idle()
        a.findViewById<View>(R.id.trip_go).performClick()
        val sent = shadowOf(a).nextStartedActivity
        assertEquals("com.navitel", sent.`package`); assertEquals("google.navigation:ll=21.02,105.0", sent.dataString)
        assertNull("mở app ngoài rồi thì thôi dẫn trong app", app.core.nav.destination)
        c.pause().stop().destroy()
    }

    @Test fun playButtonOffersSourcesWhenNothingPlaying() {
        app.core.start()
        val c = Robolectric.buildActivity(MainActivity::class.java).setup(); val a = c.get(); idle()
        a.findViewById<View>(R.id.home_play).performClick(); idle()
        val popup = org.robolectric.shadows.ShadowPopupMenu.getLatestPopupMenu()
        assertNotNull("bấm Play khi chưa phát gì thì hiện chọn nguồn", popup)
        assertEquals("ba nguồn: thẻ nhớ, YouTube, Bluetooth", 3, popup.menu.size())
        c.pause().stop().destroy()
    }

    @Test fun reportsNetworkFailureAndNoRoute() {
        val offline = navigator(FakeMaps { throw IOException() })
        offline.onLocation(at(21.0, 105.0, 0)); offline.select(goal)
        waitFor("báo lỗi mạng") { offline.message != null }
        assertTrue(offline.message!!.contains("Internet"))
        val none = navigator(FakeMaps { null })
        none.onLocation(at(21.0, 105.0, 0)); none.select(goal)
        waitFor("báo không có đường") { none.message != null }
        assertEquals("Không có đường ô tô tới đây", none.message)
    }

    /** Chưa chọn điểm đến: hiện tên đường đang đi, không hỏi máy chủ dồn dập. */
    @Test fun namesTheRoadWhileDrivingFreely() {
        val asked = java.util.Collections.synchronizedList(ArrayList<Float?>())
        var answer: () -> String? = { "Đường Bạch Đằng" }
        val nav = navigator(object : MapSource {
            override fun search(text: String, near: LatLon?) = emptyList<Place>()
            override fun route(from: LatLon, to: LatLon, heading: Float?) = straight
            override fun road(at: LatLon, heading: Float?): String? { asked += heading; return answer() }
        })
        fun settle() { Thread.sleep(150); idle() }
        nav.onLocation(at(21.0, 105.0, 1)); waitFor("tên đường") { nav.road == "Đường Bạch Đằng" }
        nav.onLocation(at(21.0001, 105.0, 20)); settle(); assertEquals("mới đi 11 m", 1, asked.size)
        nav.onLocation(at(21.002, 105.0, 22)); waitFor("đi xa thì hỏi lại") { asked.size == 2 }; settle()
        nav.onLocation(at(21.004, 105.0, 25)); settle(); assertEquals("chưa đủ 10 giây", 2, asked.size)
        answer = { "Đường Lê Duẩn" }
        nav.onLocation(at(21.0023, 105.0, 40).apply { bearing = 90f }); waitFor("vừa rẽ") { nav.road == "Đường Lê Duẩn" }
        assertEquals(90f, asked.last())
        answer = { throw IOException("mất mạng") }
        nav.onLocation(at(21.0033, 105.0, 60)); settle(); assertEquals("Đường Lê Duẩn", nav.road)
        nav.onLocation(at(21.02, 105.0, 80)); waitFor("đi xa mà mất mạng thì bỏ tên cũ") { nav.road == null }
        val before = asked.size
        nav.select(goal); nav.onLocation(at(21.03, 105.0, 120)); settle(); assertEquals("đã có điểm đến", before, asked.size)
    }

    @Test fun cancelDiscardsLateRoute() {
        val gate = java.util.concurrent.CountDownLatch(1)
        val nav = navigator(FakeMaps { gate.await(); straight })
        nav.onLocation(at(21.0, 105.0, 0)); nav.select(goal)
        nav.stop(); gate.countDown()
        Thread.sleep(200); idle()
        assertNull(nav.route); assertNull(nav.destination)
    }

    // --- Giao diện và Bluetooth ---
    private fun MainActivity.text(id: Int) = findViewById<TextView>(id).text.toString()
    private fun MainActivity.shown(id: Int) = findViewById<View>(id).isShown

    private fun callIntent(state: Int, number: String): Intent {
        val c = Class.forName("android.bluetooth.BluetoothHeadsetClientCall")
        val device = android.bluetooth.BluetoothAdapter.getDefaultAdapter().getRemoteDevice("00:11:22:33:44:55")
        val ctor = c.declaredConstructors.single { it.parameterTypes.size > 1 }.apply { isAccessible = true }
        // (device, id, state, number, multiParty, outgoing)
        val args = ctor.parameterTypes.mapIndexed { i, t -> when {
            t == String::class.java -> number
            t == Boolean::class.javaPrimitiveType -> false
            t == Int::class.javaPrimitiveType -> if (i == 1) 1 else state
            else -> device
        } }.toTypedArray()
        return Intent(PhoneLink.HFP_CALL).putExtra("${PhoneLink.HFP_NS}.extra.CALL", ctor.newInstance(*args) as Parcelable)
    }

    @Test fun screenShowsMusicCallsAndCar() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.READ_CONTACTS)
        app.core.start()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        idle()
        for (p in listOf(R.id.page_map, R.id.page_music, R.id.page_phone, R.id.page_eq, R.id.page_settings, R.id.page_home)) {
            a.open(p); idle(); assertTrue(a.shown(p))
        }
        // Android 6 gốc chỉ báo đang phát hay dừng, không có tên bài.
        app.sendBroadcast(Intent(PhoneLink.SINK_PLAYING).putExtra(android.bluetooth.BluetoothProfile.EXTRA_STATE, 10)); idle()
        assertEquals("Đang phát từ điện thoại", a.text(R.id.home_title))
        app.sendBroadcast(Intent(PhoneLink.SINK_PLAYING).putExtra(android.bluetooth.BluetoothProfile.EXTRA_STATE, 11)); idle()
        assertFalse(app.core.phone.media!!.playing)

        app.sendBroadcast(Intent(PhoneLink.TRACK_EVENT)
            .putExtra("${PhoneLink.AVRCP_NS}.extra.METADATA", MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Diễm xưa")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Khánh Ly").putLong(MediaMetadata.METADATA_KEY_DURATION, 200_000).build())
            .putExtra("${PhoneLink.AVRCP_NS}.extra.PLAYBACK", PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 5_000, 1f).build()))
        idle()
        assertEquals("Diễm xưa", a.text(R.id.home_title)); assertEquals("Khánh Ly", a.text(R.id.artist))
        assertTrue(app.core.phone.media!!.playing)

        app.sendBroadcast(callIntent(4, "0901234567")); idle()
        assertTrue(a.shown(R.id.call)); assertTrue(a.shown(R.id.call_answer)); assertEquals("0901234567", a.text(R.id.call_name))
        app.sendBroadcast(callIntent(0, "0901234567")); idle()
        assertFalse(a.shown(R.id.call_answer)); assertEquals("Kết thúc", a.text(R.id.call_end))
        app.sendBroadcast(callIntent(7, "0901234567")); idle()
        assertFalse(a.shown(R.id.call))

        app.core.nav.onLocation(at(21.0278, 105.8342, 1).apply { elapsedRealtimeNanos = android.os.SystemClock.elapsedRealtimeNanos() }); idle()
        assertEquals("43", a.text(R.id.speed))
        org.robolectric.util.ReflectionHelpers.setField(app.core.nav, "road", "Đường Bạch Đằng")
        app.core.nav.onLocation(app.core.nav.location!!); idle()
        assertEquals("Đường Bạch Đằng", a.text(R.id.nav_title)); assertTrue(a.text(R.id.nav_text).contains("Chạm để chọn điểm đến"))
        a.open(R.id.page_map); idle()
        val map = a.findViewById<org.osmdroid.views.MapView>(R.id.map)
        assertEquals(21.0278, map.mapCenter.latitude, 0.001)
        assertTrue(map.overlays.any { it is org.osmdroid.views.overlay.Marker })
        app.core.nav.select(goal); idle() // chọn điểm đến sau khi đã có xe: xe vẫn phải nằm trên cùng
        val markers = map.overlays.filterIsInstance<org.osmdroid.views.overlay.Marker>()
        assertEquals(2, markers.size); assertEquals(21.0278, markers.last().position.latitude, 0.0001)
    }

    /** Tệp WAV im lặng 10 phút: tệp không có thật làm trình phát báo lỗi và dừng vào lúc không đoán trước được. */
    private fun silence(name: String) = java.io.File(app.cacheDir, name).apply {
        val size = 8_000 * 2 * 600
        val head = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        head.put("RIFF".toByteArray()).putInt(36 + size).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(8_000).putInt(16_000).putShort(2).putShort(16).put("data".toByteArray()).putInt(size)
        java.io.RandomAccessFile(this, "rw").use { it.write(head.array()); it.setLength(44L + size) }
    }

    /** Tab YouTube dùng Material và Media3 trong Activity thường, trên Android 6. */
    @Test fun youtubeTabPlaysAndYieldsToCalls() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.READ_CONTACTS)
        val service = Robolectric.buildService(PlayerService::class.java).create()
        shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(app, PlayerService::class.java),
            service.get().onBind(Intent(MediaSessionService.SERVICE_INTERFACE)))
        TrackStore.get(app).addRecent(Track("id1", "Bài một", "Ca sĩ", "", 100))
        app.core.start()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        a.open(R.id.page_youtube); idle()
        assertTrue(a.shown(R.id.page_youtube))
        val row = a.findViewById<ViewGroup>(com.nhaceq.app.R.id.yt_rows).getChildAt(3).findViewById<ViewGroup>(com.nhaceq.app.R.id.yt_row_list)
        waitFor("bài YouTube bắt đầu phát") { row.getChildAt(0)?.performClick(); NowPlaying.isPlaying() }
        waitFor("Trang chính hiện bài YouTube") { a.text(R.id.home_title) == "Bài một" }
        assertEquals("Từ YouTube", a.text(R.id.source)); assertEquals("Ca sĩ", a.text(R.id.home_artist))

        app.sendBroadcast(callIntent(4, "0901234567")); idle()
        assertTrue(a.shown(R.id.call)); assertFalse(NowPlaying.isPlaying())
        app.sendBroadcast(callIntent(7, "0901234567")); idle()
        assertTrue(NowPlaying.isPlaying()) // gọi xong phát tiếp
        a.findViewById<View>(R.id.home_play).performClick(); idle()
        assertFalse(NowPlaying.isPlaying())

        // Nhạc trong ổ đĩa phát bằng cùng trình phát, chọn theo thư mục
        val songs = listOf("một", "hai").mapIndexed { i, name -> Track(silence("bolero$i.wav").toURI().toString().replace("file:/", "file:///"), name, "", "", 600) }
        a.open(R.id.page_music); idle()
        app.core.music.folders = listOf(MusicFolder("/storage/usb/Bolero", "Bolero", "usb", songs))
        app.core.music.listener!!.invoke(); idle()
        val list = a.findViewById<android.widget.ListView>(R.id.lib_list)
        list.performItemClick(null, 0, 0); assertEquals("Bolero", a.text(R.id.lib_title))
        list.performItemClick(null, 1, 1)
        waitFor("Trang chính hiện bài trong ổ đĩa") { a.text(R.id.home_title) == "hai" }
        assertEquals("Từ ổ đĩa", a.text(R.id.source))
        assertEquals(listOf("Bài một"), TrackStore.get(app).recent().map { it.title }) // không lẫn vào danh sách của tab YouTube
        a.onBackPressed(); assertEquals("Nhạc trong ổ đĩa", a.text(R.id.lib_title)); assertTrue(a.shown(R.id.page_music))
        app.sendBroadcast(callIntent(4, "0901234567")); idle(); assertFalse(NowPlaying.isPlaying())
        app.sendBroadcast(callIntent(7, "0901234567")); idle(); assertTrue(NowPlaying.isPlaying())
        // App Bluetooth gốc của xe nhận cuộc gọi: chỉ thấy chế độ âm thanh đổi
        val audio = app.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
        fun mode(m: Int) { audio.mode = m; shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(3)) }
        mode(android.media.AudioManager.MODE_IN_CALL); assertFalse(NowPlaying.isPlaying())
        mode(android.media.AudioManager.MODE_NORMAL); assertTrue(NowPlaying.isPlaying())

        // Khóa màn hình điện thoại: tiếng "tách" mở kênh nhạc vài giây, không được coi là điện thoại phát nhạc
        fun stream(on: Boolean) { app.sendBroadcast(Intent(PhoneLink.SINK_PLAYING).putExtra(android.bluetooth.BluetoothProfile.EXTRA_STATE, if (on) 10 else 11)); idle() }
        fun onPhone() = app.core.phone.media?.playing == true
        stream(true); assertFalse(onPhone()); assertTrue(NowPlaying.isPlaying()); assertTrue(app.core.player)
        stream(false); assertFalse(onPhone())
        // Điện thoại báo rõ là đang phát thì mới chuyển
        val event = Intent(PhoneLink.TS_EVENT).putExtra("${PhoneLink.TS_NS}.extra.EVENTID", 1.toByte())
        stream(true); app.sendBroadcast(Intent(event).putExtra("${PhoneLink.TS_NS}.extra.PARAM", 2L)); idle(); assertFalse(onPhone())
        app.sendBroadcast(Intent(event).putExtra("${PhoneLink.TS_NS}.extra.PARAM", 1L)); idle(); assertTrue(onPhone())
        stream(false); stream(true); assertFalse("lần xác nhận trước không dùng lại", onPhone())
        NowPlaying.pause(); idle(); assertTrue("dừng nhạc trong app thì nghe điện thoại", onPhone())
        stream(false)

        // Điện thoại phát nhạc thì Trang chính quay về nhạc của điện thoại
        app.sendBroadcast(Intent(PhoneLink.SINK_PLAYING).putExtra(android.bluetooth.BluetoothProfile.EXTRA_STATE, 10)); idle()
        assertEquals("Đang phát từ điện thoại", a.text(R.id.home_title))
        service.destroy()
    }

    /** Nhạc Bluetooth: gọi xong mà điện thoại không tự phát lại thì app ra lệnh phát. */
    @Test fun phoneMusicResumesAfterCall() {
        shadowOf(app).grantPermissions(Manifest.permission.READ_CONTACTS)
        app.core.start(); idle()
        val audio = shadowOf(app.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager)
        fun playing(on: Boolean) { app.sendBroadcast(Intent(PhoneLink.SINK_PLAYING).putExtra(android.bluetooth.BluetoothProfile.EXTRA_STATE, if (on) 10 else 11)); idle() }
        fun call(state: Int) { app.sendBroadcast(callIntent(state, "0901234567")); idle() }
        fun later() = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(4))
        fun plays() = audio.dispatchedMediaKeyEvents.count { it.keyCode == android.view.KeyEvent.KEYCODE_MEDIA_PLAY && it.action == android.view.KeyEvent.ACTION_DOWN }

        playing(true); playing(false); call(4); call(7); later() // điện thoại tự dừng nhạc ngay trước khi báo cuộc gọi
        assertEquals(1, plays())
        playing(true); call(4); playing(false); call(7); playing(true); later()
        assertEquals("điện thoại đã tự phát lại", 1, plays())
        playing(false); later(); later(); call(4); call(7); later()
        assertEquals("trước cuộc gọi không nghe nhạc", 1, plays())
    }

    /** EQ và cài đặt chỉ có một nơi; nút trong phần YouTube mở đúng trang đó rồi quay lại được. */
    @Test fun eqAndSettingsAreShared() {
        app.core.start()
        val c = Robolectric.buildActivity(MainActivity::class.java).setup(); val a = c.get()
        a.open(R.id.page_map); idle()
        c.newIntent(Intent().putExtra(com.nhaceq.app.AppScreens.EXTRA, com.nhaceq.app.AppScreens.EQ)); idle()
        assertTrue(a.shown(R.id.page_eq))
        val store = com.nhaceq.app.eq.EqStore.get(app)
        a.findViewById<ViewGroup>(R.id.presets).getChildAt(1).performClick()
        assertEquals(7f, store.config().gain(0), 0f)
        val eq = a.findViewById<EqView>(R.id.eq_view); eq.layout(0, 0, 500, 300)
        eq.dispatchTouchEvent(android.view.MotionEvent.obtain(0, 0, android.view.MotionEvent.ACTION_DOWN, 25f, 0f, 0))
        assertEquals(12f, store.config().gain(0), 0f)
        a.findViewById<View>(R.id.eq_on).performClick(); assertFalse(store.config().enabled)
        a.findViewById<View>(R.id.eq_on).performClick()
        a.findViewById<View>(R.id.eq_reset).performClick(); assertEquals(0f, store.config().gain(0), 0f)
        a.onBackPressed(); assertTrue(a.shown(R.id.page_map))
        c.newIntent(Intent().putExtra(com.nhaceq.app.AppScreens.EXTRA, com.nhaceq.app.AppScreens.SETTINGS)); idle()
        assertTrue(a.shown(R.id.page_settings)); assertTrue(a.findViewById<View>(com.nhaceq.app.R.id.qualities).isShown)
    }

    /** EQ phẳng không được gắn gì vào đường tiếng của nhạc Bluetooth. */
    @Test fun flatEqLeavesBluetoothAudioAlone() {
        app.core.start(); idle()
        fun effect() = org.robolectric.util.ReflectionHelpers.getField<Any?>(app.core.eq, "eq")
        val store = com.nhaceq.app.eq.EqStore.get(app)
        app.core.eq.config = com.nhaceq.app.eq.EqConfig.flat(); assertNull(effect())
        app.core.eq.config = store.config().withBass(6f); assertNull("mặc định không đụng tới nhạc Bluetooth", effect())
        app.core.systemEq = true; assertTrue(effect() != null || app.core.eq.error != null)
        app.core.eq.config = com.nhaceq.app.eq.EqConfig.flat(); assertNull(effect())
        assertFalse("mặc định nghe gọi qua loa xe", app.core.phoneMic)
        app.sendBroadcast(Intent(PhoneLink.SINK_PLAYING).putExtra(android.bluetooth.BluetoothProfile.EXTRA_STATE, 10)); idle()
        assertTrue(com.nhaceq.app.Diag.lines().last().endsWith("nhạc: phát"))
    }

    /** Đầu xe TS dừng nhạc điện thoại sau 3 giây nếu không được báo chuyển sang chế độ nhạc Bluetooth. */
    @Test fun tellsTsCarToPlayBluetoothMusic() {
        shadowOf(app.packageManager).installPackage(android.content.pm.PackageInfo().apply { packageName = TsCar.PACKAGE })
        val core = app.core
        core.start(); idle()
        fun asked() = shadowOf(app).broadcastIntents.count { it.action == TsCar.ACQUIRE && it.`package` == TsCar.PACKAGE }
        fun status(s: Int) { app.sendBroadcast(Intent(PhoneLink.TS_STATUS).putExtra("${PhoneLink.TS_NS}.extra.PLAY_STATUS", s.toByte()).putExtra("${PhoneLink.TS_NS}.extra.SONG_LENGTH", 200_000).putExtra("${PhoneLink.TS_NS}.extra.SONG_POSITION", 5_000)); idle() }
        val sink = Intent(PhoneLink.SINK_PLAYING).putExtra(android.bluetooth.BluetoothProfile.EXTRA_STATE, 10)
        assertEquals(0, asked())
        app.sendBroadcast(sink); idle(); assertEquals(1, asked())
        status(1); assertEquals("đang phát thì không báo lại", 1, asked())
        status(2); assertFalse(core.phone.media!!.playing)
        status(1); assertEquals(2, asked())
        assertEquals(200_000L, core.phone.media!!.durationMs)

        val ns = "${PhoneLink.TS_NS}.extra"
        app.sendBroadcast(Intent(PhoneLink.TS_TRACK).putExtra("$ns.COUNT", 2.toByte()).putExtra("$ns.ATTRIBUTE_ID_0", 1).putExtra("$ns.VALUE_0", "Diễm Xưa")
            .putExtra("$ns.ATTRIBUTE_ID_1", 2).putExtra("$ns.VALUE_1", "Khánh Ly")); idle()
        val c = Robolectric.buildActivity(MainActivity::class.java).setup(); val a = c.get(); idle()
        assertEquals("Diễm Xưa", a.text(R.id.home_title)); assertEquals("Khánh Ly", a.text(R.id.home_artist))
        fun volumes() = shadowOf(app).broadcastIntents.count { it.action == TsCar.VOLUME_DOWN }
        repeat(3) { a.findViewById<View>(R.id.set_volume_down).performClick() }
        assertEquals("ngoài cuộc gọi không được đụng mức nhạc", 0, volumes()); assertTrue(a.text(R.id.set_volume_level).contains("giảm 3 nấc"))
        app.sendBroadcast(callIntent(4, "0901")); idle()
        assertEquals(CallState.RINGING, core.phone.call.state)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2)); assertEquals(3, volumes()); assertEquals(0, core.pendingCallVolume)
        assertTrue("cuộc gọi hiện trên AutoCar", a.shown(R.id.call))
        assertEquals(android.media.AudioManager.STREAM_VOICE_CALL, a.volumeControlStream)
        a.findViewById<View>(R.id.call_volume_down).performClick(); assertEquals(TsCar.VOLUME_DOWN, shadowOf(app).broadcastIntents.last().action)
        a.findViewById<View>(R.id.call_volume_up).performClick(); assertEquals(TsCar.VOLUME_UP, shadowOf(app).broadcastIntents.last().action)
        assertFalse("không đọc được bảng tham số thì không có nút mic", a.shown(R.id.call_mic_row))
        app.sendBroadcast(callIntent(7, "0901")); idle(); assertFalse(a.shown(R.id.call)); assertEquals(android.media.AudioManager.STREAM_MUSIC, a.volumeControlStream)
        a.findViewById<View>(R.id.tab_phone).performClick(); idle(); assertTrue(a.shown(R.id.page_phone))
        c.pause().stop().destroy()
    }

    @Test fun micTestTellsGoodWeakAndSilent() {
        fun tone(peak: Int) = ShortArray(1600) { if (it % 40 < 20) peak.toShort() else (-peak).toShort() }
        class Fake(val peak: Int, val error: Boolean = false) : MicTest.Audio {
            var recorded = 0; var played = 0
            override fun record(onBlock: (ShortArray) -> Boolean) { if (error) throw IOException("bận"); do recorded++ while (onBlock(tone(if (recorded <= 3) 20_000 else peak))) }
            override fun play(sound: List<ShortArray>, go: () -> Boolean) { played = sound.size }
        }
        fun result(f: Fake): MicTest.State { var last: MicTest.State? = null; MicTest(f, 1) { last = it }.start(); waitFor("kết quả thử mic") { last?.done == true }; return last!! }
        val good = Fake(5000); assertTrue(result(good).text.startsWith("✓")); assertEquals(10, good.recorded); assertEquals(10, good.played)
        val weak = Fake(200); assertTrue(result(weak).text.startsWith("!")); assertEquals(10, weak.played)
        val silent = Fake(0); assertTrue("tiếng bụp lúc mở mic không được tính", result(silent).text.startsWith("✗")); assertEquals(0, silent.played)
        assertTrue(result(Fake(0, true)).text.contains("bận"))
    }

    @Test fun plateFromSettingsIsOnTheCar() {
        app.core.start()
        val c = Robolectric.buildActivity(MainActivity::class.java).setup(); val a = c.get()
        assertEquals("", a.findViewById<DriveView>(R.id.drive).plate)
        a.open(R.id.page_settings); idle()
        a.findViewById<TextView>(R.id.set_plate).text = "51k-123.45 "
        assertEquals("51K-123.45", a.findViewById<DriveView>(R.id.drive).plate)
        c.pause().stop().destroy()
        val again = Robolectric.buildActivity(MainActivity::class.java).setup() // mở lại vẫn còn
        assertEquals("51K-123.45", again.get().findViewById<DriveView>(R.id.drive).plate)
        again.pause().stop().destroy()
    }

    @Test fun micRowIsAlwaysInSettings() {
        app.core.start()
        val c = Robolectric.buildActivity(MainActivity::class.java).setup(); val a = c.get()
        a.open(R.id.page_settings); idle()
        assertTrue(a.shown(R.id.set_mic_row)); assertTrue(a.shown(R.id.set_mic_test)); assertTrue(a.text(R.id.set_mic_note).contains("không cho app chỉnh"))
        a.findViewById<View>(R.id.set_mic_test).performClick()
        assertEquals(listOf(Manifest.permission.RECORD_AUDIO), shadowOf(a).lastRequestedPermission.requestedPermissions.toList())
        c.pause().stop().destroy()
    }

    @Test fun micGainOnlyTouchesItsOwnValue() {
        val prefs = app.getSharedPreferences("mic", 0)
        class Fake(var data: ByteArray?, val accept: Boolean = true) : MicGain.Table {
            var writes = 0
            override fun read() = data?.clone()
            override fun write(data: ByteArray): Boolean { writes++; if (accept) this.data = data.clone(); return true }
        }
        fun table() = ByteArray(MicGain.SIZE) { (it % 7 + 1).toByte() }.also { it[MicGain.AT] = 2; it[MicGain.AT + 1] = 0 }
        val good = Fake(table()); val m = MicGain(prefs, good)
        m.restore(); assertEquals(2, m.level); assertEquals("chưa chỉnh thì không ghi", 0, good.writes)
        assertTrue(m.set(5)); assertEquals(5, m.level)
        assertArrayEquals(table().also { it[MicGain.AT] = 5 }, good.data)
        assertTrue(m.set(99)); assertEquals(MicGain.MAX, m.level)
        good.data = table(); m.restore(); assertEquals("hãng đặt lại thì khôi phục", MicGain.MAX, m.level)
        val refuse = Fake(table(), accept = false); assertFalse(MicGain(prefs, refuse).set(9))
        for (bad in listOf(null, ByteArray(MicGain.SIZE), table().also { it[MicGain.AT] = 77 })) {
            val f = Fake(bad); val b = MicGain(prefs, f); b.restore()
            assertNull(b.level); assertFalse(b.set(9)); assertEquals(0, f.writes)
        }
    }

    @Test fun nightStartsAt18() {
        fun at(h: Int, m: Int) = app.core.night(java.util.Calendar.getInstance().apply { set(2026, 5, 21, h, m, 0) }.timeInMillis)
        assertTrue(at(5, 59)); assertFalse(at(6, 0)); assertFalse(at(17, 59)); assertTrue(at(18, 0))
    }

    @Test fun dayIsLightNightIsDarkAndButtonSwitches() {
        app.core.dayNight = DayNight.DAY
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        fun bg() = c.get().getColor(R.color.bg)
        assertEquals(0xFFF4F6FA.toInt(), bg()); assertEquals("Ban ngày", c.get().findViewById<View>(R.id.night).contentDescription?.toString())
        app.core.dayNight = DayNight.NIGHT
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2)) // nhịp mỗi giây phát hiện và đổi màu
        assertEquals(0xFF0F1317.toInt(), bg()); assertEquals("Ban đêm", c.get().findViewById<View>(R.id.night).contentDescription?.toString())
        c.get().findViewById<View>(R.id.night).performClick(); idle()
        assertEquals(DayNight.AUTO, app.core.dayNight); assertEquals("Tự động", c.get().findViewById<View>(R.id.night).contentDescription?.toString())
        val before = app.core.night()
        c.get().findViewById<View>(R.id.night).performClick(); idle()
        assertEquals(!before, app.core.night())
        assertEquals((if (before) 0xFFF4F6FA else 0xFF0F1317).toInt(), bg())
    }

    @Test fun updateIsOfferedRetriedAndInstalled() {
        val a = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        var answer: () -> Release? = { throw java.io.IOException("mất mạng") }
        val installed = java.util.concurrent.CountDownLatch(1)
        val fake = object : Updater(app, okhttp3.OkHttpClient()) {
            override fun check() = answer()
            override fun download(release: Release, progress: (Int) -> Unit) = java.io.File("x")
            override fun verify(apk: java.io.File) {}
            override fun installWithRoot(apk: java.io.File) = false
            override fun installWithSystem(apk: java.io.File) = installed.countDown()
        }
        val u = UpdatePrompt(a, { fake }) {}
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofHours(7))
        u.checkInBackground(); u.checkNow() // bấm lúc đang tự kiểm tra vẫn phải báo kết quả
        waitFor("báo lỗi mạng") { org.robolectric.shadows.ShadowToast.getTextOfLatestToast()?.startsWith("Không kiểm tra được") == true }
        answer = { Release("9.9", "ghi chú", "", 1, "") }
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMinutes(3))
        u.checkInBackground() // có mạng lại thì tự thử lại
        waitFor("hỏi cập nhật") { u.status == "Có bản mới 9.9" }
        val dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestDialog() as android.app.AlertDialog
        assertTrue(dialog.isShowing); assertEquals("Cập nhật", u.button)
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick(); idle()
        assertTrue(installed.await(10, java.util.concurrent.TimeUnit.SECONDS))
        waitFor("đóng hộp thoại") { !u.installing }
    }

    @org.robolectric.annotation.Config(qualifiers = "w640dp-h360dp-land-xhdpi")
    @Test fun controlsFitSmallScreen() = assertControlsFit()
    @org.robolectric.annotation.Config(qualifiers = "w683dp-h400dp-land-hdpi")
    @Test fun controlsFit683x400() = assertControlsFit()
    @org.robolectric.annotation.Config(qualifiers = "w800dp-h480dp-land-mdpi")
    @Test fun controlsFit800x480() = assertControlsFit()
    @org.robolectric.annotation.Config(qualifiers = "w1024dp-h600dp-land-mdpi")
    @Test fun controlsFit1024x600() = assertControlsFit()
    /** YouTube chặn lấy luồng: trình phát nằm trong ô ảnh bìa, không mở toàn màn hình; trang khác thu hẹp để không bị che. */
    @Test fun officialPlayerStaysInsideTheHomePage() {
        val service = Robolectric.buildService(PlayerService::class.java).create()
        shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(app, PlayerService::class.java),
            service.get().onBind(Intent(MediaSessionService.SERVICE_INTERFACE)))
        val screen = Robolectric.buildActivity(MainActivity::class.java).setup(); val a = screen.get(); idle()
        while (shadowOf(a).nextStartedActivity != null) Unit
        a.openEmbed(); idle()
        assertNull(shadowOf(a).nextStartedActivity)
        val frame = a.findViewById<View>(R.id.embed); val art = a.findViewById<View>(R.id.home_art_box)
        assertEquals(View.VISIBLE, frame.visibility)
        val f = IntArray(2); val b = IntArray(2)
        waitFor("đặt trùng ô ảnh bìa") { frame.getLocationInWindow(f); art.getLocationInWindow(b); f.contentEquals(b) && frame.width == art.width && frame.height == art.height && art.width > 0 }
        a.open(R.id.page_map); idle()
        val pages = a.findViewById<View>(R.id.pages)
        waitFor("trang bản đồ thu hẹp") { frame.left >= pages.right && frame.right <= a.findViewById<View>(R.id.root).width }
        assertTrue(NowPlaying.isPlaying())
        screen.pause().stop().destroy(); idle()
        assertFalse(NowPlaying.isPlaying()) // đóng màn hình là dọn trình phát
        service.destroy()
    }

    /** Các nút lùi, phát, tiến không đè lên nhau và nằm trọn trong khung ở mọi cỡ màn hình. */
    private fun assertControlsFit() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); idle()
        for ((page, ids) in listOf(R.id.page_home to listOf(R.id.home_prev, R.id.home_play, R.id.home_next), R.id.page_music to listOf(R.id.prev, R.id.play, R.id.next))) {
            a.open(page)
            val dm = a.resources.displayMetrics
            val root = a.findViewById<View>(R.id.root)
            root.measure(View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, dm.widthPixels, dm.heightPixels)
            val v = ids.map { a.findViewById<View>(it) }
            val row = v[0].parent as View; val card = row.parent as View
            assertTrue("nút bị bóp hẹp", v.all { it.width == it.layoutParams.width && it.height == it.layoutParams.height })
            assertTrue("nút đè nhau", v[0].right <= v[1].left && v[1].right <= v[2].left)
            assertTrue("nút tràn ngang", v[0].left >= 0 && v[2].right <= row.width)
            assertTrue("nút tràn dọc", v.all { it.bottom <= row.height } && row.bottom <= card.height - card.paddingBottom)
        }
    }

    @Test fun crashScreenShowsReport() {
        val a = Robolectric.buildActivity(CrashActivity::class.java, Intent().putExtra(Crash.EXTRA, "chi tiết lỗi")).setup().get()
        val found = ArrayList<View>()
        a.window.decorView.findViewsWithText(found, "chi tiết lỗi", View.FIND_VIEWS_WITH_TEXT)
        assertEquals(1, found.size)
    }
}