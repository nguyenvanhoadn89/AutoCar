package vn.autocar.headunit

import android.content.Context
import android.location.Location
import android.os.Handler
import android.speech.tts.TextToSpeech
import java.io.IOException
import java.util.Locale
import java.util.concurrent.Executors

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

    private var request = 0
    private var offCount = 0
    private var routedAt = 0L
    private var spokenStep: Step? = null
    private var spokenLevel = 0

    private val here: LatLon? get() = location?.let { LatLon(it.latitude, it.longitude) }

    fun onLocation(l: Location) {
        val first = location == null
        location = l
        val r = route
        val to = destination
        if (r != null && to != null && guiding) {
            val p = r.progress(here!!, progress?.along)
            progress = p
            if (p.remaining < 30 && p.offRoute < 50) {
                speak("Đã đến nơi"); stop(); message = "Đã đến ${to.name}"
            } else {
                offCount = if (p.offRoute > 50 + l.accuracy.coerceAtMost(50f)) offCount + 1 else 0
                if (offCount >= 3 && l.time - routedAt > 10_000) { offCount = 0; findRoute() }
                else if (offCount == 0) announce(p)
            }
        } else if (first && to != null && r == null) findRoute() // vừa có GPS sau khi chọn điểm đến
        changed()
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
        destination = p; route = null; progress = null; guiding = false
        saveRecent(p)
        findRoute()
    }

    fun startGuiding() {
        val r = route ?: return
        guiding = true; offCount = 0; spokenStep = null
        progress = here?.let { r.progress(it) }
        progress?.let { announce(it) }
        changed()
    }

    fun stop() {
        request++
        destination = null; route = null; progress = null; guiding = false; busy = false; message = null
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
        background({ maps.route(from, to.at) }) { r ->
            if (id != request) return@background
            busy = false
            r.onSuccess { found ->
                if (found == null) message = "Không có đường ô tô tới đây"
                else { route = found; progress = here?.let { found.progress(it) }; spokenStep = null }
            }.onFailure { message = "Không tải được đường đi, kiểm tra Internet" }
            changed()
        }
    }

    private fun <T> background(work: () -> T, done: (Result<T>) -> Unit) {
        io.execute {
            val r = try { Result.success(work()) } catch (e: IOException) { Result.failure(e) }
            main.post { done(r) }
        }
    }

    /** Các điểm đến gần đây, mới nhất trước. */
    fun recents(): List<Place> = try { MapService.parsePlaces(prefs.getString("recent", "[]")!!) } catch (e: IOException) { emptyList() }

    private fun saveRecent(p: Place) {
        val a = org.json.JSONArray()
        (listOf(p) + recents().filter { it.at.distanceTo(p.at) > 20 }).take(15).forEach {
            a.put(org.json.JSONObject().put("name", it.name).put("display_name", "${it.name}, ${it.detail}")
                .put("lat", it.at.lat.toString()).put("lon", it.at.lon.toString()))
        }
        prefs.edit().putString("recent", a.toString()).apply()
    }

    private var tts: TextToSpeech? = null
    /** null = chưa khởi tạo xong. */
    var voiceReady: Boolean? = null; private set

    fun prepareVoice() {
        if (tts != null) return
        tts = TextToSpeech(context) { status -> main.post {
            val vi = Locale.forLanguageTag("vi-VN")
            voiceReady = status == TextToSpeech.SUCCESS && tts!!.setLanguage(vi) >= TextToSpeech.LANG_AVAILABLE
            changed()
        } }
    }

    private fun speak(text: String) { if (voice && voiceReady == true) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "nav") }
}