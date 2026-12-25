package vn.autocar.headunit

import android.content.Context
import android.location.Location
import android.os.Handler
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.IOException
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs

/** Nơi xử lý dẫn đường. [pkg]: gói Android của app ngoài, rỗng nếu dùng bản đồ trong app. */
enum class NavApp(val pkg: String) { IN_APP(""), GOOGLE("com.google.android.apps.maps"), NAVITEL("com.navitel") }

/** Điểm đến, tuyến đường và hướng dẫn. Chỉ dùng trên luồng chính; mạng chạy ở luồng nền. */
class Navigator(private val context: Context, private val main: Handler, private val maps: MapSource, private val changed: () -> Unit) {
    private val io = Executors.newSingleThreadExecutor()
    private val prefs = context.getSharedPreferences("nav", Context.MODE_PRIVATE)

    var location: Location? = null; private set
    var destination: Place? = null; private set
    var route: Route? = null; private set
    var progress: Progress? = null; private set
    var guiding = false; private set
    var busy = false; private set
    var message: String? = null; private set
    var voice: Boolean get() = prefs.getBoolean("voice", true); set(v) = prefs.edit().putBoolean("voice", v).apply()

    /** App dùng để dẫn đường khi bấm Dẫn đường. */
    var navApp: NavApp
        get() = NavApp.values().getOrElse(prefs.getInt("nav_app", -1)) { defaultNavApp }
        set(v) = prefs.edit().putInt("nav_app", v.ordinal).apply()
    /** Chưa chọn: cài Navitel thì mặc định Navitel (bản đồ Việt Nam ngoại tuyến), giữ lựa chọn Google Maps cũ nếu có. */
    private val defaultNavApp: NavApp get() = when {
        prefs.getBoolean("google", false) -> NavApp.GOOGLE
        navitelPackage() != null -> NavApp.NAVITEL
        else -> NavApp.IN_APP
    }
    /** Tên gói Navitel đã cài: bản chuẩn com.navitel hoặc bản khác tên (gói nào chứa "navitel"); null nếu chưa cài. */
    fun navitelPackage(): String? {
        if (installed("com.navitel")) return "com.navitel"
        return try {
            context.packageManager.getInstalledPackages(0).map { it.packageName }
                .firstOrNull { it.contains("navitel", ignoreCase = true) }
        } catch (e: Exception) { null }
    }
    /** Dẫn đường bằng app ngoài (Google Maps hoặc Navitel) thay cho bản đồ trong app. */
    val external: Boolean get() = navApp != NavApp.IN_APP
    val useGoogle: Boolean get() = navApp == NavApp.GOOGLE
    private fun installed(pkg: String) = try { context.packageManager.getPackageInfo(pkg, 0); true } catch (e: android.content.pm.PackageManager.NameNotFoundException) { false }
    /** Xe đã rời tuyến và chưa có tuyến mới: chỉ dẫn cũ không còn đúng. */
    var lost = false; private set

    private var request = 0
    private var wrongWay = 0
    private var offCount = 0
    private var routedAt = 0L
    private var spokenStep: Step? = null
    private var spokenLevel = 0

    private val here: LatLon? get() = location?.let { LatLon(it.latitude, it.longitude) }

    /** Tên đường xe đang chạy, chỉ cập nhật khi chưa chọn điểm đến. */
    var road: String? = null; private set
    private val roadIo = Executors.newSingleThreadExecutor() // riêng, để không bắt việc tìm đường phải chờ
    private var roadBusy = false
    private var roadAskedAt = 0L
    private var roadAt: LatLon? = null
    private var roadHeading: Float? = null

    /** Hỏi lại khi đã đi một đoạn hoặc vừa rẽ, thưa nhất có thể để không làm phiền máy chủ miễn phí. */
    private fun findRoad(l: Location) {
        val now = l.time
        val at = here!!
        if (roadBusy || roadAskedAt != 0L && abs(now - roadAskedAt) < 10_000) return
        val moved = roadAt?.distanceTo(at) ?: Double.MAX_VALUE
        val heading = heading(l)
        val turned = heading != null && roadHeading.let { it == null || apart(heading, it) > 40 }
        if (moved < 60 && !(turned && moved > 15)) return
        roadBusy = true; roadAskedAt = now
        roadIo.execute {
            val r = try { Result.success(maps.road(at, heading)) } catch (e: Exception) { Result.failure(e) }
            main.post {
                roadBusy = false
                r.onSuccess { road = it; roadAt = at; roadHeading = heading }
                    .onFailure { if (moved > 500) road = null } // mất mạng: tên cũ chỉ còn đúng ở gần đó
                changed()
            }
        }
    }

    /** Chuyến đi dở khi tắt máy, chờ người dùng chọn đi tiếp hay không. */
    var pending: Place? = savedTrip(); private set
    private var pendingSince = 0L
    private var guideWhenReady = false

    private fun savedTrip(): Place? {
        val json = prefs.getString("trip", null) ?: return null
        return if (abs(System.currentTimeMillis() - prefs.getLong("trip_at", 0)) < TRIP_KEPT) parse(json).firstOrNull() else null
    }

    fun resumeTrip() { val to = pending ?: return; select(to); guideWhenReady = true }
    fun dropTrip() { pending = null; prefs.edit().remove("trip").apply(); changed() }

    /** Đã tới nơi, hoặc chạy một lúc mà không chọn: thôi hỏi để trả chỗ cho tên đường. */
    private fun expireTrip() {
        val to = pending ?: return
        val now = SystemClock.elapsedRealtime()
        if (pendingSince == 0L) pendingSince = now
        if (now - pendingSince > ASK_FOR || here!!.distanceTo(to.at) < 300) dropTrip()
    }

    fun onLocation(l: Location) {
        val first = location == null
        location = l
        expireTrip()
        val r = route
        val to = destination
        if (r != null && to != null && guiding) {
            val p = r.progress(here!!, progress?.along)
            progress = p
            if (p.remaining < 30 && p.offRoute < 50) {
                speak("Đã đến nơi"); stop(); message = "Đã đến ${to.name}"
            } else {
                val turned = heading(l)?.let { apart(it, p.bearing.toFloat()) } ?: 0f
                val away = p.offRoute > 35 + l.accuracy.coerceAtMost(40f) / 2 || p.offRoute > 20 && turned > 60
                offCount = if (away) offCount + 1 else 0
                wrongWay = if (turned > 130) wrongWay + 1 else 0 // vẫn trên đường đó nhưng chạy ngược lại
                if (offCount >= 3 || wrongWay >= 6) {
                    if (!lost) { lost = true; speak("Đang tìm đường mới") }
                    // Đang chờ kết quả thì không xin thêm: xin lại sẽ bỏ mất tuyến sắp về.
                    if (!busy && abs(l.time - routedAt) > 8_000) findRoute()
                } else if (offCount == 0 && wrongWay == 0) { lost = false; announce(p) }
            }
        } else if (first && to != null && r == null) findRoute() // vừa có GPS sau khi chọn điểm đến
        if (destination == null) findRoad(l)
        changed()
    }

    /** Hướng xe; GPS chỉ báo đúng khi xe đang chạy. */
    private fun heading(l: Location) = if (l.hasBearing() && l.speed > 3) l.bearing else null
    private fun apart(a: Float, b: Float) = abs((a - b + 540).mod(360f) - 180)

    /** Chỉ dẫn đang hiện; null nếu không dẫn đường. */
    val instruction: String? get() = when {
        !guiding -> null
        lost && busy -> "Đang tìm đường mới…"
        lost -> "Đã đi lệch, chưa tải được đường mới. Kiểm tra Internet"
        else -> progress?.next?.text ?: ""
    }

    /** Nhắc hai lần cho mỗi chỗ rẽ: từ xa và ngay trước khi rẽ, theo tốc độ xe. */
    private fun announce(p: Progress) {
        val step = p.next ?: return
        if (step !== spokenStep) { spokenStep = step; spokenLevel = 0 }
        val speed = (location?.speed ?: 0f).toDouble()
        val level = when { p.toNext < maxOf(40.0, speed * 5) -> 2; p.toNext < maxOf(250.0, speed * 20) -> 1; else -> 0 }
        if (level <= spokenLevel) return
        spokenLevel = level
        speak(if (level == 2) step.text else "Sau ${Route.formatDistance(p.toNext).replace(" m", " mét").replace(" km", " ki lô mét")}, ${step.text}")
    }

    fun search(text: String, done: (List<Place>?) -> Unit) {
        val near = here
        background({ maps.search(text, near) }) { r -> done(r.getOrNull()) }
    }

    fun select(p: Place) {
        destination = p; route = null; progress = null; guiding = false; lost = false; guideWhenReady = false
        pending = null; prefs.edit().remove("trip").apply()
        saveRecent(p)
        findRoute()
    }

    fun startGuiding() {
        val r = route ?: return
        guiding = true; offCount = 0; wrongWay = 0; lost = false; spokenStep = null
        progress = here?.let { r.progress(it) }
        progress?.let { announce(it) }
        destination?.let { prefs.edit().putString("trip", json(listOf(it))).putLong("trip_at", System.currentTimeMillis()).apply() }
        changed()
    }

    fun stop() {
        request++
        destination = null; route = null; progress = null; guiding = false; busy = false; message = null; lost = false; guideWhenReady = false
        prefs.edit().remove("trip").apply()
        changed()
    }

    fun findRoute() {
        val to = destination ?: return
        val from = here
        if (from == null) { message = "Đang chờ tín hiệu GPS để tìm đường"; changed(); return }
        val id = ++request
        busy = true; message = null
        routedAt = location!!.time
        changed()
        val heading = heading(location!!)
        background({ maps.route(from, to.at, heading) }) { r ->
            if (id != request) return@background
            busy = false
            r.onSuccess { found ->
                if (found == null) message = "Không có đường ô tô tới đây"
                else { route = found; progress = here?.let { found.progress(it) }; spokenStep = null; lost = false; offCount = 0; wrongWay = 0
                    if (guideWhenReady) { guideWhenReady = false; startGuiding() } }
            }.onFailure { message = "Không tải được đường đi, kiểm tra Internet" }
            changed()
        }
    }

    private fun <T> background(work: () -> T, done: (Result<T>) -> Unit) {
        io.execute {
            val r = try { Result.success(work()) } catch (e: Exception) { Result.failure(e) }
            main.post { done(r) }
        }
    }

    /** Các điểm đến gần đây, mới nhất trước. */
    fun recents(): List<Place> = parse(prefs.getString("recent", "[]")!!)

    private fun parse(json: String) = try { MapService.parsePlaces(json) } catch (e: IOException) { emptyList() }
    private fun json(places: List<Place>): String {
        val a = org.json.JSONArray()
        places.forEach {
            a.put(org.json.JSONObject().put("name", it.name).put("display_name", "${it.name}, ${it.detail}")
                .put("lat", it.at.lat.toString()).put("lon", it.at.lon.toString()))
        }
        return a.toString()
    }

    /** Nhà, cơ quan: tên luôn là [HOME], [WORK]; địa chỉ nằm ở phần chi tiết. */
    fun shortcut(name: String): Place? = parse(prefs.getString("saved_$name", "[]")!!).firstOrNull()
    fun setShortcut(name: String, p: Place?) {
        if (p == null) prefs.edit().remove("saved_$name").apply()
        else prefs.edit().putString("saved_$name", json(listOf(Place(name, listOf(p.name, p.detail).filter { it.isNotEmpty() && it != name }.joinToString(", "), p.at)))).apply()
        changed()
    }

    val pins: List<Place> get() = parse(prefs.getString("pins", "[]")!!)
    fun pin(p: Place) = savePins(listOf(p) + pins.filter { it.at.distanceTo(p.at) > 20 })
    fun unpin(p: Place) = savePins(pins - p)
    private fun savePins(list: List<Place>) { prefs.edit().putString("pins", json(list.take(20))).apply(); changed() }

    private fun saveRecent(p: Place) {
        prefs.edit().putString("recent", json((listOf(p) + recents().filter { it.at.distanceTo(p.at) > 20 }).take(15))).apply()
    }

    private var tts: TextToSpeech? = null
    /** null = chưa khởi tạo xong. */
    var voiceReady: Boolean? = null; private set

    fun prepareVoice() {
        if (tts != null) return
        tts = TextToSpeech(context) { status -> main.post {
            val vi = Locale.forLanguageTag("vi-VN")
            voiceReady = status == TextToSpeech.SUCCESS && tts!!.setLanguage(vi) >= TextToSpeech.LANG_AVAILABLE
            tts!!.setOnUtteranceProgressListener(speech)
            changed()
        } }
    }

    /** Hạ (true) và trả lại (false) tiếng nhạc quanh mỗi câu đọc. */
    var duck: (Boolean) -> Unit = {}
    private var said = 0
    private val unduck = Runnable { duck(false) }

    /** Android gọi ở luồng khác. Câu bị câu sau chen ngang thì không trả tiếng nhạc giữa chừng. */
    internal val speech = object : UtteranceProgressListener() {
        override fun onStart(id: String) { main.post { main.removeCallbacks(unduck); duck(true); main.postDelayed(unduck, 15_000) } } // phòng khi bộ đọc không báo xong
        override fun onDone(id: String) = finished(id)
        @Deprecated("Deprecated in Java") override fun onError(id: String) = finished(id)
        override fun onError(id: String, code: Int) = finished(id)
        override fun onStop(id: String, interrupted: Boolean) = finished(id)
        private fun finished(id: String) { main.post { if (id == "nav$said") { main.removeCallbacks(unduck); duck(false) } } }
    }

    private fun speak(text: String) { if (voice && voiceReady == true) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "nav${++said}") }

    companion object {
        const val HOME = "Nhà"
        const val WORK = "Cơ quan"
        /** Để lâu hơn thì chắc không còn là chuyến đó. */
        private const val TRIP_KEPT = 12 * 3_600_000L
        private const val ASK_FOR = 10 * 60_000L
    }
}