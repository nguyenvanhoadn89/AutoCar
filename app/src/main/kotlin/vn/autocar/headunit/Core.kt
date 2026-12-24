package vn.autocar.headunit

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import com.nhaceq.app.NowPlaying
import com.nhaceq.app.Diag
import com.nhaceq.app.YoutubePage
import java.util.Calendar

class CarApp : Application() {
    /** Tạo khi cần: tiến trình báo lỗi không được đụng tới nó. */
    val core by lazy { Diag.keep(filesDir.resolve("diag.txt")); Core(this) }
    override fun onCreate() {
        super.onCreate()
        Crash.install(this)
    }
}

val Context.core: Core get() = (applicationContext as CarApp).core

/** Giữ tiến trình sống để EQ và cuộc gọi hoạt động cả khi đang mở Google Maps. */
class CarService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        @Suppress("DEPRECATION")
        val b = if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("car", "AutoCar", NotificationManager.IMPORTANCE_LOW))
            Notification.Builder(this, "car")
        } else Notification.Builder(this)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        startForeground(1, b.setSmallIcon(R.drawable.ic_notify).setContentTitle("AutoCar").setContentText("Chạm để quay lại màn hình xe").setContentIntent(open).build())
        core.start()
        return START_STICKY
    }

    companion object {
        fun start(c: Context) {
            val i = Intent(c, CarService::class.java)
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_BOOT_COMPLETED && i.action != "android.intent.action.QUICKBOOT_POWERON") return
        if (!c.core.autoStart) return
        CarService.start(c)
        c.startActivity(Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Trạng thái chung của xe. Mọi thuộc tính chỉ đọc/ghi trên luồng chính. */
class Core(val app: Application) {
    val prefs: SharedPreferences = app.getSharedPreferences("car", Context.MODE_PRIVATE)
    val tsCar = TsCar.installed(app)
    val eq = EqEngine(app) { systemEq }
    /** Áp EQ lên đầu ra chung của Android, gồm nhạc Bluetooth. Mặc định tắt vì có đầu xe bị ù khi gắn hiệu ứng vào đây. */
    var systemEq: Boolean get() = prefs.getBoolean("system_eq", false); set(v) { prefs.edit().putBoolean("system_eq", v).apply(); eq.refresh() }
    val music = MusicLibrary(app)
    val phone = PhoneLink(app, { phoneMic }, NowPlaying::isPlaying, ::changed)
    /** Chỉ đầu xe TS: vị trí của mức mic trong bảng tham số lấy từ mã của hãng này. */
    val mic: MicGain? = if (tsCar) MicGain(prefs) else null
    /** Mã TLS gốc chỉ nạp ở lần dùng mạng đầu tiên. */
    val http by lazy { secureClient(app) }
    val nav = Navigator(app, Handler(Looper.getMainLooper()), object : MapSource {
        private val service by lazy { MapService(http) }
        override fun search(text: String, near: LatLon?) = service.search(text, near)
        override fun route(from: LatLon, to: LatLon, heading: Float?) = service.route(from, to, heading)
        override fun road(at: LatLon, heading: Float?) = service.road(at, heading)
    }, ::changed)
    val speed = SpeedGuard(Handler(Looper.getMainLooper()), { MapService(http).roads(it) }, ::warnSpeed)
    /** Đo tiếng thật của nhạc Bluetooth cho cột nhạc, xem [SoundLevels]. */
    var realBars: Boolean get() = prefs.getBoolean("real_bars", false); set(v) = prefs.edit().putBoolean("real_bars", v).apply()
    var speedSound: Boolean get() = prefs.getBoolean("speed_sound", true); set(v) = prefs.edit().putBoolean("speed_sound", v).apply()
    private val listeners = LinkedHashSet<() -> Unit>()

    /** Tiếng bíp trộn vào nhạc, không dừng nhạc. Đang gọi điện thì im. */
    private fun warnSpeed(limit: Limit) {
        if (!speedSound || audio.mode != AudioManager.MODE_NORMAL) return
        attempt("Cảnh báo tốc độ") {
            val tone = ToneGenerator(AudioManager.STREAM_MUSIC, 90)
            tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 500)
            handler.postDelayed({ tone.release() }, 800)
        }
        nav.alert("Quá tốc độ, giới hạn ${limit.kmh}")
    }

    /** Biển số vẽ trên hình xe ở Trang chính; chỉ lưu trên đầu xe. Trống thì vẽ biển không chữ. */
    var plate: String get() = prefs.getString("plate", "")!!; set(v) = prefs.edit().putString("plate", v.trim().uppercase()).apply()
    var autoStart: Boolean get() = prefs.getBoolean("boot", true); set(v) = prefs.edit().putBoolean("boot", v).apply()
    var phoneMic: Boolean get() = prefs.getBoolean("phone_mic", false); set(v) { prefs.edit().putBoolean("phone_mic", v).apply(); phone.applyCallPolicy() }

    var dayNight: DayNight
        get() = DayNight.values().getOrElse(prefs.getInt("day_night", 0)) { DayNight.AUTO }
        set(v) = prefs.edit().putInt("day_night", v.ordinal).apply()
    private val tunnel = TunnelDetector()
    /** Đang cần giao diện tối. Tự động: từ 18 giờ tới 6 giờ sáng, hoặc khi xe vào hầm. */
    fun night(now: Long = System.currentTimeMillis()) = when (dayNight) {
        DayNight.DAY -> false
        DayNight.NIGHT -> true
        DayNight.AUTO -> tunnel.inside(SystemClock.elapsedRealtime()) ||
            Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.HOUR_OF_DAY) !in 6..17
    }

    private val gps = object : LocationListener {
        override fun onLocationChanged(l: Location) { tunnel.onFix(SystemClock.elapsedRealtime(), l.speed); speed.onLocation(l); nav.onLocation(l) }
        @Deprecated("Deprecated in Java") override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
        override fun onProviderEnabled(p: String) {}
        override fun onProviderDisabled(p: String) = tunnel.restart()
    }
    private val light = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) = tunnel.onLight(SystemClock.elapsedRealtime(), e.values[0])
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    }

    /** Gọi khi màn hình hiện/ẩn. Đang dẫn đường thì giữ GPS để vẫn đọc chỉ dẫn khi mở app khác. */
    fun trackLocation(on: Boolean) = attempt("GPS") { updateTracking(on) }

    private fun updateTracking(on: Boolean) {
        val lm = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        lm.removeUpdates(gps)
        tunnel.restart()
        val sensors = app.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        sensors.unregisterListener(light)
        if (on) sensors.getDefaultSensor(Sensor.TYPE_LIGHT)?.let { sensors.registerListener(light, it, SensorManager.SENSOR_DELAY_NORMAL) }
        if (!on && !nav.guiding) return
        if (app.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        // Vị trí lần trước để bản đồ mở đúng chỗ ngay khi GPS chưa bắt được sóng.
        if (nav.location == null) lm.allProviders.mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time }?.let { nav.onLocation(it) }
        if (LocationManager.GPS_PROVIDER in lm.allProviders) lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_000, 0f, gps)
    }

    private val handler = Handler(Looper.getMainLooper())
    private val audio = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    /** Android đang phát tiếng nhạc, gồm nhạc Bluetooth nếu Android là bên giải mã. */
    var soundActive = false; private set
    val eqPath get() = EqPath.of(phone.media?.playing == true, soundActive)
    private val watchSound = object : Runnable {
        override fun run() {
            val on = audio.isMusicActive
            if (on != soundActive) { soundActive = on; if (on) eq.refresh(); changed() }
            val call = audio.mode != AudioManager.MODE_NORMAL
            if (call != audioCall) { audioCall = call; phone.note("chế độ âm thanh: ${audio.mode}"); changed() }
            YoutubePage.setNight(night()) // các màn hình riêng của YouTube che MainActivity nên không tự đổi theo được
            handler.postDelayed(this, 2_000)
        }
    }

    private var started = false
    private var session: MediaSession? = null
    private var wasRinging = false

    fun start() {
        if (started) return
        started = true
        attempt("EQ") { eq.refresh() }
        attempt("Bluetooth") { phone.start() }
        attempt("Mic") { mic?.restore() }
        attempt("Giọng đọc") { nav.prepareVoice() }
        // Phím trên vô lăng gửi mã phím media tới phiên đang hoạt động; chuyển tiếp sang điện thoại.
        @Suppress("DEPRECATION")
        attempt("Phím vô lăng") { session = MediaSession(app, "AutoCar").apply {
            setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = controlPhone(MediaCommand.PLAY)
                override fun onPause() = controlPhone(MediaCommand.PAUSE)
                override fun onSkipToNext() = controlPhone(MediaCommand.NEXT)
                override fun onSkipToPrevious() = controlPhone(MediaCommand.PREV)
            })
        } }
        NowPlaying.setListener(::changed)
        changed()
        handler.post(watchSound)
    }

    fun observe(l: () -> Unit) { listeners += l; l() }
    fun unobserve(l: () -> Unit) { listeners -= l }

    /** Trang chính và trang Nhạc đang nói về trình phát trong app (YouTube, ổ đĩa) hay về nhạc của điện thoại: bên phát sau cùng. */
    var player = false; private set
    private var playerPlaying = false
    private var phonePlaying = false
    private var playerStoppedAt = -RECENT
    private var phoneStoppedAt = -RECENT
    private var inCall = false
    private var resumePlayer = false
    private var resumePhone = false
    /** Có cuộc gọi do app Bluetooth gốc của xe xử lý: chỉ biết qua chế độ âm thanh của Android. */
    private var audioCall = false

    /** Điện thoại thường tự phát lại nhạc sau cuộc gọi; chỉ ra lệnh khi nó không làm. */
    private val resumePhoneMusic = Runnable {
        resumePhone = false
        if (phone.media?.playing != true && !NowPlaying.isPlaying()) controlPhone(MediaCommand.PLAY)
    }

    private fun switchSource() {
        val now = SystemClock.elapsedRealtime()
        val busy = phone.call.state != CallState.IDLE || audioCall
        if (!busy && !inCall) phone.settle()
        val playing = NowPlaying.isPlaying()
        val onPhone = phone.media?.playing == true
        val started = playing && !playerPlaying
        if (playerPlaying && !playing) playerStoppedAt = now
        if (phonePlaying && !onPhone) phoneStoppedAt = now
        if (tsCar && onPhone && !phonePlaying) TsCar.playBluetooth(app)
        playerPlaying = playing
        phonePlaying = onPhone

        val callStarted = busy && !inCall
        val callEnded = !busy && inCall
        if (callStarted) attempt("Mic") { mic?.restore() }
        // Chờ đầu xe chuyển sang mức âm của cuộc gọi (từ lúc đổ chuông).
        if (callStarted && pendingCallVolume != 0) handler.postDelayed(applyCallVolume, 1_000)
        if (callEnded) handler.removeCallbacks(applyCallVolume)
        inCall = busy
        if (callStarted) {
            handler.removeCallbacks(resumePhoneMusic)
            // Nhạc có thể đã bị ngắt ngay trước khi biết có cuộc gọi, nên tính cả bài vừa dừng.
            if (playing || player && now - playerStoppedAt < RECENT) resumePlayer = true
            else if (phone.call.state != CallState.IDLE && (onPhone || !player && now - phoneStoppedAt < RECENT)) resumePhone = true
            // Điện thoại tự dừng nhạc của nó. Không ra lệnh dừng: có đầu xe đổi chế độ âm thanh ngay cả khi chỉ phát nhạc Bluetooth.
            if (playing) NowPlaying.pause()
        }
        if (callEnded) {
            if (resumePlayer) { resumePlayer = false; NowPlaying.play() }
            else if (resumePhone) handler.postDelayed(resumePhoneMusic, 3_000)
        }
        if (started && !busy && phone.media?.playing == true) phone.control(MediaCommand.PAUSE) // không để hai bên phát chồng nhau
        player = NowPlaying.track() != null && (NowPlaying.isPlaying() || player && phone.media?.playing != true)
        eq.playerActive = NowPlaying.isPlaying() && !NowPlaying.usesSystemEq()
    }

    private fun changed() {
        switchSource()
        val ringing = phone.call.state == CallState.RINGING
        // Đang mở app khác (ví dụ Google Maps): đưa AutoCar lên để hiện người gọi.
        if (ringing && !wasRinging && !MainActivity.visible) app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        wasRinging = ringing
        session?.run {
            val playing = phone.media?.playing == true
            setPlaybackState(PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, phone.positionMs, if (playing) 1f else 0f).build())
            // Không giành phím media khi chưa điều khiển được điện thoại, để app Bluetooth gốc của xe nhận.
            isActive = phone.canControl
        }
        listeners.toList().forEach { it() }
    }

    /** Số nấc loa cuộc gọi đã chỉnh trong Cài đặt, chờ áp dụng: ngoài cuộc gọi thì lệnh của đầu xe TS lại chỉnh mức nhạc. */
    var pendingCallVolume: Int get() = prefs.getInt("call_volume_steps", 0); private set(v) = prefs.edit().putInt("call_volume_steps", v).apply()

    private val applyCallVolume = Runnable {
        if (phone.call.state == CallState.IDLE) return@Runnable // gọi quá ngắn, để dành cho cuộc sau
        val steps = pendingCallVolume
        pendingCallVolume = 0
        repeat(kotlin.math.abs(steps)) { TsCar.volume(app, steps > 0) }
        changed()
    }

    /** Âm lượng cuộc gọi phát ra loa xe. */
    fun callVolume(up: Boolean) {
        if (tsCar) {
            if (phone.call.state != CallState.IDLE) TsCar.volume(app, up)
            else { pendingCallVolume = (pendingCallVolume + if (up) 1 else -1).coerceIn(-20, 20); changed() }
            return
        }
        val by = if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        for (stream in intArrayOf(AudioManager.STREAM_VOICE_CALL, STREAM_BLUETOOTH_SCO)) attempt("Âm lượng cuộc gọi") { audio.adjustStreamVolume(stream, by, 0) }
    }

    private var resumeAfterMic = false
    /** Tạm im tiếng để thử mic; trình phát trong app tự dừng và phát lại theo audio focus. */
    fun micTest(on: Boolean) {
        if (on) {
            @Suppress("DEPRECATION") audio.requestAudioFocus(micFocus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            resumeAfterMic = phone.media?.playing == true
            if (resumeAfterMic) phone.control(MediaCommand.PAUSE)
            if (audio.isMicrophoneMute) { phone.note("mic đang bị tắt, bật lại"); audio.isMicrophoneMute = false }
        } else {
            @Suppress("DEPRECATION") audio.abandonAudioFocus(micFocus)
            if (resumeAfterMic) { resumeAfterMic = false; controlPhone(MediaCommand.PLAY) }
        }
    }
    private val micFocus = AudioManager.OnAudioFocusChangeListener {}

    fun control(c: MediaCommand) = if (!player) controlPhone(c) else when (c) {
        MediaCommand.PLAY -> NowPlaying.play()
        MediaCommand.PAUSE -> NowPlaying.pause()
        MediaCommand.TOGGLE -> NowPlaying.toggle()
        MediaCommand.NEXT -> NowPlaying.next()
        MediaCommand.PREV -> NowPlaying.previous()
    }

    private fun controlPhone(c: MediaCommand) {
        if (tsCar && (c == MediaCommand.PLAY || c == MediaCommand.TOGGLE && phone.media?.playing != true)) TsCar.playBluetooth(app)
        // Phiên của app đang nhận phím media: gửi phím nữa sẽ quay vòng về đây.
        if (phone.control(c) || phone.canControl) return
        // Đầu xe dùng app Bluetooth riêng của hãng: gửi phím media để app đó xử lý.
        val key = when (c) {
            MediaCommand.PLAY -> KeyEvent.KEYCODE_MEDIA_PLAY
            MediaCommand.PAUSE -> KeyEvent.KEYCODE_MEDIA_PAUSE
            MediaCommand.TOGGLE -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            MediaCommand.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
            MediaCommand.PREV -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
        }
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
    }

    private companion object { const val RECENT = 5_000L
        /** Hằng số ẩn; Bluetooth của Android 6 lấy mức này làm âm lượng cuộc gọi. */
        const val STREAM_BLUETOOTH_SCO = 6 }
}
