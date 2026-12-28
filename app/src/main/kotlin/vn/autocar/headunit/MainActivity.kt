package vn.autocar.headunit

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.os.Build
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.widget.PopupMenu
import android.app.ActivityManager
import android.app.AlertDialog
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.ContactsContract
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewOutlineProvider
import android.graphics.Outline
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.RadioGroup
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.nhaceq.app.AppScreens
import com.nhaceq.app.ClockCheck
import com.nhaceq.app.Diag
import com.nhaceq.app.EmbedPlayer
import com.nhaceq.app.NowPlaying
import com.nhaceq.app.TrackStore
import com.nhaceq.app.root.RootShell
import com.nhaceq.app.PlaybackSettings
import com.nhaceq.app.SettingsPanel
import com.nhaceq.app.Track
import com.nhaceq.app.YoutubePage
import com.nhaceq.app.eq.EqConfig
import com.nhaceq.app.eq.EqPresets
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@SuppressLint("SetTextI18n")
class MainActivity : Activity(), EmbedPlayer.Host {
    private lateinit var car: Core
    private lateinit var map: MapScreen
    private val updates by lazy { UpdatePrompt(this) { renderUpdate() } }
    private val clockCheck by lazy { ClockCheck(this) }
    /** Tạo ở lần đầu mở tab để không làm chậm lúc khởi động. */
    private var youtube: YoutubePage? = null
    private var settings: SettingsPanel? = null
    private lateinit var music: MusicScreen
    private val levels = SoundLevels()
    private var resumed = false
    private var started = false
    /** Trang cần quay về khi EQ hoặc cài đặt được mở từ phần YouTube. */
    private var returnTo = 0
    private val handler = Handler(Looper.getMainLooper())
    private val audio by lazy { getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    private val tabs = listOf(R.id.tab_home to R.id.page_home, R.id.tab_map to R.id.page_map, R.id.tab_music to R.id.page_music,
        R.id.tab_youtube to R.id.page_youtube,
        R.id.tab_phone to R.id.page_phone, R.id.tab_eq to R.id.page_eq, R.id.tab_settings to R.id.page_settings)
    private var hiddenCall = false
    private var number = ""
    private var page = 0
    private var night = false

    private fun <T : View> v(id: Int): T = findViewById(id)
    private fun text(id: Int, s: String) { val t = v<TextView>(id); if (t.text.toString() != s) t.text = s }
    private fun click(id: Int, run: () -> Unit) = v<View>(id).setOnClickListener { run() }
    private fun show(id: Int, on: Boolean) { v<View>(id).visibility = if (on) View.VISIBLE else View.GONE }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    /** Chọn bộ màu values (ban ngày) hoặc values-night trước khi nạp giao diện. */
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        night = base.core.night()
        applyOverrideConfiguration(Configuration().apply {
            fontScale = base.resources.configuration.fontScale
            uiMode = if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        car = core
        CarService.start(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        volumeControlStream = AudioManager.STREAM_MUSIC
        MapScreen.configure(this)
        attempt("Chứng chỉ") { trustNewCas(this) } // trước khi bản đồ tải ảnh đầu tiên
        setContentView(R.layout.main)
        map = MapScreen(this, car.nav)
        map.setNight(night)
        savedInstanceState?.run { number = getString("number", ""); hiddenCall = getBoolean("hidden_call"); text(R.id.number, number) }
        for (id in intArrayOf(R.id.home_art_box, R.id.art_box)) v<View>(id).run {
            clipToOutline = true
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> if (embed != null) placeEmbed() }
        }
        music = MusicScreen(this, car.music)
        roundCorners(v(R.id.home_nav), 0)    // khung vẽ xe thành thẻ bo 4 góc
        roundCorners(v(R.id.home_panel), 0)  // thanh thông tin/nhạc thành thẻ bo 4 góc
        roundCorners(v(R.id.rail), 1)        // thanh nav bo hai góc phải theo thẻ
        tabs.forEach { (tab, page) -> click(tab) { open(page) } }
        setupMedia(); setupPhone(); setupMic(); setupEq(); setupSettings()
        open(savedInstanceState?.getInt("page") ?: R.id.page_home)
        if (savedInstanceState == null) openFrom(intent)
        val missing = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.READ_CONTACTS).filterNot { granted(it) }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1)
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); openFrom(intent) }

    /** Nút EQ và Cài đặt trong phần YouTube mở trang chung ở đây. */
    private fun openFrom(intent: Intent) {
        val target = when (intent.getStringExtra(AppScreens.EXTRA)) {
            AppScreens.EQ -> R.id.page_eq
            AppScreens.SETTINGS -> R.id.page_settings
            else -> return
        }
        val from = page
        open(target)
        if (from != target) returnTo = from
        if (target == R.id.page_settings) v<ScrollView>(target).run { post { smoothScrollTo(0, v<View>(R.id.set_youtube).top) } }
    }

    fun open(target: Int) {
        page = target
        returnTo = 0
        tabs.forEach { (t, p) -> v<View>(t).isSelected = p == target; show(p, p == target) }
        if (target == R.id.page_eq || target == R.id.page_music) syncVolume()
        if (target == R.id.page_phone) loadContacts()
        if (target == R.id.page_youtube) openYoutube()
        if (target == R.id.page_music) music.open()
        if (target == R.id.page_settings) (settings ?: SettingsPanel(this, v(R.id.set_youtube)).also { settings = it }).refresh()
        placeEmbed(); renderArt()
        currentFocus?.let { (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(it.windowToken, 0) }
    }

    private fun openYoutube() {
        youtube?.let { it.refresh(); return }
        YoutubePage.setNight(night)
        youtube = YoutubePage(this, v(R.id.page_youtube)).also { if (started) it.start() }
    }

    override fun onSaveInstanceState(o: Bundle) { super.onSaveInstanceState(o); o.putInt("page", page); o.putString("number", number); o.putBoolean("hidden_call", hiddenCall) }

    override fun onStart() {
        super.onStart()
        visible = true
        map.onResume()
        car.observe(refresh)
        car.trackLocation(true)
        handler.post(tick)
        started = true
        youtube?.start()
        settings?.refresh() // vừa đăng nhập Google hoặc chọn thư mục xong
        music.start()
        embed?.start()
        if (resumeEmbed) { resumeEmbed = false; openEmbed() }
        clockCheck.start()
    }

    override fun onResume() { super.onResume(); resumed = true; renderArt() }

    override fun onPause() { resumed = false; renderArt(); super.onPause() }

    override fun onStop() {
        visible = false
        micTest?.stop()
        map.onPause()
        car.unobserve(refresh)
        car.trackLocation(false)
        handler.removeCallbacks(tick)
        started = false
        youtube?.stop()
        music.stop()
        resumeEmbed = isChangingConfigurations && embed?.isPlaying == true
        embed?.stop()
        clockCheck.stop()
        super.onStop()
    }

    override fun onDestroy() { updates.stop(); embed?.close(); embed = null; super.onDestroy() }

    override fun onRequestPermissionsResult(r: Int, p: Array<out String>, g: IntArray) {
        if (r == REQUEST_MIC) { if (granted(Manifest.permission.RECORD_AUDIO)) testMic() else toast("Cần quyền ghi âm để thử mic"); return }
        if (r == REQUEST_BARS) { if (!granted(Manifest.permission.RECORD_AUDIO)) { v<Switch>(R.id.set_bars).isChecked = false; toast("Android cần quyền ghi âm để đo tiếng nhạc") }; return }
        car.trackLocation(true); youtube?.onRequestPermissionsResult(r, g); music.onPermission(r) }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) = SettingsPanel.onActivityResult(this, request, result, data)

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (page == R.id.page_map && map.closeSearch()) return
        if (page == R.id.page_youtube && youtube?.back() == true) return
        if (page == R.id.page_music && music.back()) return
        if (returnTo != 0) { open(returnTo); return }
        if (page != R.id.page_home) open(R.id.page_home) else moveTaskToBack(true)
    }

    // --- Trình phát chính thức của YouTube, khi YouTube chặn lấy luồng trên mạng này ---
    private var embed: EmbedPlayer? = null

    override fun openEmbed() {
        if (embed != null || !started) return
        embed = EmbedPlayer(this, v(R.id.embed)) { embed = null; placeEmbed() }
        placeEmbed()
    }

    /** Trang chính và trang Nhạc: ngay tại ô ảnh bìa. Trang khác: cột bên phải, thu hẹp trang để không che gì. */
    private fun placeEmbed() {
        val frame = v<View>(R.id.embed)
        val art = when (page) { R.id.page_home -> R.id.home_art_box; R.id.page_music -> R.id.art_box; else -> 0 }
        val on = embed != null && (art != 0 || NowPlaying.isPlaying())
        show(R.id.embed, on)
        // Trình phát đã tự hiện tên bài: nhường chỗ cho hình
        for (id in intArrayOf(R.id.home_title, R.id.home_artist)) show(id, embed == null)
        val width = resources.getDimensionPixelSize(R.dimen.embed_width)
        val pages = v<View>(R.id.pages)
        val margin = if (on && art == 0) width else 0
        (pages.layoutParams as ViewGroup.MarginLayoutParams).run { if (rightMargin != margin) { rightMargin = margin; pages.layoutParams = this } }
        if (!on) return
        val root = v<View>(R.id.root)
        val box = Rect(root.width - width, 0, root.width, width * 9 / 16).apply { offset(0, (root.height - height()) / 2) }
        if (art != 0) v<View>(art).let { it.getDrawingRect(box); (root as ViewGroup).offsetDescendantRectToMyCoords(it, box) }
        (frame.layoutParams as FrameLayout.LayoutParams).run {
            if (leftMargin == box.left && topMargin == box.top && this.width == box.width() && height == box.height()) return
            leftMargin = box.left; topMargin = box.top; this.width = box.width(); height = box.height()
            frame.post { frame.layoutParams = this }
        }
    }

    // --- Cập nhật định kỳ: đồng hồ, tốc độ, tiến độ bài hát ---
    private val vi = Locale.forLanguageTag("vi")
    private val clock = SimpleDateFormat("HH:mm", vi)
    private val date = SimpleDateFormat("EEEE, d/M", vi)
    private val tick = object : Runnable {
        override fun run() {
            val now = Date(car.trueTimeMillis())
            text(R.id.clock, clock.format(now))
            text(R.id.date, date.format(now).replaceFirstChar { it.uppercase() })
            speed(); progress()
            updates.checkInBackground()
            if (car.night() != night && !updates.installing) { recreate(); return }
            handler.postDelayed(this, 1_000)
        }
    }

    private fun gpsFresh() = car.nav.location?.let { SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < 5_000_000_000 } == true
    /** m/s; 0 khi mất GPS hoặc đứng yên (GPS nhiễu vài km/h). */
    private fun currentSpeed() = car.nav.location?.speed?.takeIf { gpsFresh() && it * 3.6 >= 2.5 } ?: 0f
    private fun speed() = text(R.id.speed, if (gpsFresh()) "${(currentSpeed() * 3.6).roundToInt()}" else "--")

    private val refresh: () -> Unit = {
        val p = car.phone
        val m = p.media
        val yt = if (car.player) NowPlaying.track() else null
        val playing = if (yt != null) NowPlaying.isPlaying() else m?.playing == true
        val title = yt?.title ?: m?.title?.ifEmpty { null } ?: if (playing) "Đang phát từ điện thoại" else "Chưa phát nhạc"
        val artist = if (yt != null) yt.artist else m?.artist ?: ""
        text(R.id.title, title); text(R.id.home_title, title)
        text(R.id.artist, artist); text(R.id.home_artist, artist)
        for (id in intArrayOf(R.id.art, R.id.home_art)) showArt(v(id), yt)
        music.onPlayerChanged()
        youtube?.renderPlayButton()
        placeEmbed(); renderArt()
        text(R.id.source, if (yt != null) { if (yt.isLocal) "Từ ổ đĩa" else "Từ YouTube" } else p.name?.let { "Từ $it" } ?: "Kết nối Bluetooth với điện thoại để nghe nhạc")
        val icon = if (playing) R.drawable.ic_pause else R.drawable.ic_play
        v<ImageView>(R.id.play).setImageResource(icon); v<ImageView>(R.id.home_play).setImageResource(icon)
        speed(); progress()

        val nav = car.nav
        val step = nav.progress?.takeIf { nav.guiding }
        text(R.id.nav_title, step?.let { if (nav.lost) "Đi lệch đường" else Route.formatDistance(it.toNext) } ?: nav.destination?.name ?: nav.pending?.let { "Đi tiếp tới ${it.name}?" } ?: nav.road ?: "Đi đâu?")
        text(R.id.nav_text, nav.instruction ?: if (nav.destination != null) "Chạm để xem đường đi và bắt đầu" else if (nav.pending != null) "Chạm để chọn" else if (nav.road != null) "Chạm để chọn điểm đến" else "Chạm để tìm địa điểm")
        v<TextView>(R.id.nav_title).textSize = if (step != null) 36f else 26f
        v<ImageView>(R.id.nav_icon).run {
            setImageResource(if (step != null) R.drawable.ic_turn else if (nav.destination != null || nav.pending != null) R.drawable.pin else R.drawable.ic_search)
            rotation = (step?.next?.angle?.takeIf { !nav.lost } ?: 0).toFloat()
        }
        show(R.id.eta, step != null)
        val weather = if (car.showWeather) car.weather.now else null
        show(R.id.weather, step == null && weather != null)
        if (weather != null) {
            text(R.id.weather_temp, "${weather.temp}°")
            text(R.id.weather_text, listOf(weather.sky, if (weather.rain >= 30 && !weather.wet) "Mưa ${weather.rain}%" else "").filter { it.isNotEmpty() }.joinToString("\n"))
        }
        if (step != null) {
            text(R.id.eta_time, clock.format(Date(car.trueTimeMillis() + (step.remainingSec * 1000).toLong())))
            text(R.id.eta_info, "${Route.formatDuration(step.remainingSec)}\n${Route.formatDistance(step.remaining)}")
        }
        // Chỉ uốn đường theo tuyến khi xe đang thật sự ở trên tuyến.
        nav.progress?.takeIf { it.offRoute < 60 }.let { on -> v<DriveView>(R.id.drive).update(if (on != null) nav.route else null, on?.along ?: 0.0, currentSpeed()) }
        text(R.id.phone_status, p.name?.let { n -> listOfNotNull(n, p.battery?.let { "pin ${it * 20}%" }, p.signal?.let { "sóng $it/5" }).joinToString(" · ") }
            ?: "Chưa kết nối điện thoại")
        map.render(); renderMic(); renderCall(); renderEq(); renderSettings()
    }

    /** Ô ảnh bìa: YouTube hiện ảnh; nhạc điện thoại và ổ đĩa hiện cột nhạc. */
    private fun renderArt() {
        val track = if (car.player) NowPlaying.track() else null
        val local = track?.isLocal == true
        val bars = track == null || local
        val playing = if (track != null) NowPlaying.isPlaying() else car.phone.media?.playing == true
        v<DriveView>(R.id.drive).frameMs = if (embed != null && NowPlaying.isPlaying()) 100 else 33
        val moving = bars && playing && resumed && embed == null
        levels.update(moving && (page == R.id.page_home || page == R.id.page_music), local, car.realBars && granted(Manifest.permission.RECORD_AUDIO))
        for (id in intArrayOf(R.id.home_bars, R.id.bars)) v<BarsView>(id).run { show(id, bars); source = levels::read; this.playing = moving }
    }

    private fun showArt(view: ImageView, track: Track?) {
        val art = track?.thumbnail ?: ""
        if (view.tag == art) return
        view.tag = art
        if (art.isEmpty()) view.setImageDrawable(null) else NowPlaying.showArt(view)
    }

    // --- Nhạc ---
    /** Bo tròn góc một view. [side]: 0 = cả 4 góc, 1 = chỉ hai góc phải, -1 = chỉ hai góc trái (kéo biên đối diện ra ngoài). */
    private fun roundCorners(view: View, side: Int) {
        val r = 20f * resources.displayMetrics.density
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) {
                val e = r.toInt() + 1
                when {
                    side > 0 -> o.setRoundRect(-e, 0, v.width, v.height, r)
                    side < 0 -> o.setRoundRect(0, 0, v.width + e, v.height, r)
                    else -> o.setRoundRect(0, 0, v.width, v.height, r)
                }
            }
        }
        view.clipToOutline = true
    }

    /** Bấm Play ở Trang chính khi chưa phát gì: chọn nguồn, mở bài gần nhất của nguồn (chưa có thì mở màn hình nguồn). */
    private fun chooseSource() {
        PopupMenu(this, v<View>(R.id.home_play)).apply {
            menu.add(0, 0, 0, "Thẻ nhớ").setIcon(R.drawable.ic_src_sdcard)
            menu.add(0, 1, 1, "YouTube").setIcon(R.drawable.ic_src_youtube)
            menu.add(0, 2, 2, "Bluetooth").setIcon(R.drawable.ic_src_bluetooth)
            try {
                val f = PopupMenu::class.java.getDeclaredField("mPopup"); f.isAccessible = true
                val helper = f.get(this)
                helper.javaClass.getMethod("setForceShowIcon", java.lang.Boolean.TYPE).invoke(helper, true)
            } catch (_: Exception) {}
            setOnMenuItemClickListener {
                when (it.itemId) {
                    0 -> playRecent(local = true)
                    1 -> playRecent(local = false)
                    else -> car.control(MediaCommand.PLAY)
                }
                true
            }
            show()
        }
    }

    private fun playRecent(local: Boolean) {
        val recent = TrackStore.get(this).recent().firstOrNull { it.isLocal == local }
        if (recent != null) music.playTrack(recent) else open(if (local) R.id.page_music else R.id.page_youtube)
    }

    private fun setupMedia() {
        click(R.id.play) { car.control(MediaCommand.TOGGLE) }
        click(R.id.home_play) { if (NowPlaying.track() == null && car.phone.media == null) chooseSource() else car.control(MediaCommand.TOGGLE) }
        for (id in intArrayOf(R.id.next, R.id.home_next)) click(id) { car.control(MediaCommand.NEXT) }
        for (id in intArrayOf(R.id.prev, R.id.home_prev)) click(id) { car.control(MediaCommand.PREV) }
        v<View>(R.id.home_controls).background = CloudControls(this) // viền đám mây ôm ba nút
        click(R.id.home_media) { open(if (car.player && NowPlaying.track()?.isLocal == false) R.id.page_youtube else R.id.page_music) }
        // Chế độ video: chạm ảnh bìa là xem toàn màn hình
        click(R.id.home_art_box) {
            if (car.player && NowPlaying.track()?.isLocal == false && PlaybackSettings.isVideo(this)) startActivity(Intent().setClassName(this, "com.nhaceq.app.VideoActivity"))
            else v<View>(R.id.home_media).performClick()
        }
        click(R.id.home_nav) { if (car.nav.pending != null && car.nav.destination == null) map.askResume() else open(R.id.page_map) }
        click(R.id.home_google) { map.openGoogleMaps() }
        click(R.id.assistant) { if (!car.phone.assistant()) toast("Không mở được trợ lý qua Bluetooth") }
        click(R.id.night) {
            car.dayNight = car.dayNight.next(night)
            if (car.night() != night && !updates.installing) recreate() else renderDayNight()
        }
        renderDayNight()
        for (id in intArrayOf(R.id.volume, R.id.eq_volume)) {
            v<SeekBar>(id).max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            slide(id) { audio.setStreamVolume(AudioManager.STREAM_MUSIC, it, 0) }
        }
    }

    private fun renderDayNight() {
        v<ImageView>(R.id.night_icon).setImageResource(car.dayNight.icon)
        v<TextView>(R.id.night_label).text = car.dayNight.label
        v<View>(R.id.night).contentDescription = car.dayNight.label
    }

    private fun syncVolume() { for (id in intArrayOf(R.id.volume, R.id.eq_volume)) v<SeekBar>(id).progress = audio.getStreamVolume(AudioManager.STREAM_MUSIC) }

    private fun slide(id: Int, set: (Int) -> Unit) = v<SeekBar>(id).setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) { if (user) set(p) }
        override fun onStartTrackingTouch(s: SeekBar) {}
        override fun onStopTrackingTouch(s: SeekBar) {}
    })

    private fun progress() {
        val dur = if (car.player) NowPlaying.durationMs() else car.phone.media?.durationMs ?: 0
        val pos = if (car.player) NowPlaying.positionMs() else car.phone.positionMs
        for (id in intArrayOf(R.id.progress, R.id.home_progress)) v<ProgressBar>(id).run { max = 1000; progress = if (dur > 0) (pos * 1000 / dur).toInt() else 0 }
        fun f(ms: Long) = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)
        text(R.id.time, if (dur > 0) "${f(pos)} / ${f(dur)}" else "")
    }

    // --- Điện thoại ---
    private class Contact(val name: String, val number: String) { override fun toString() = "$name\n$number" }
    private var contacts: List<Contact> = emptyList()

    private fun setupPhone() {
        val grid = v<GridLayout>(R.id.keys)
        val gap = (3 * resources.displayMetrics.density).toInt()
        for (k in "123456789*0#") grid.addView(TextView(this, null, 0, R.style.Btn).apply {
            setBackgroundResource(R.drawable.float_btn)
            text = k.toString(); textSize = 24f
            setOnClickListener { press(k) }
            if (k == '0') setOnLongClickListener { press('+'); true }
            layoutParams = GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED, 1f), GridLayout.spec(GridLayout.UNDEFINED, 1f))
                .apply { width = 0; height = 0; setMargins(gap, gap, gap, gap) }
        })
        click(R.id.erase) { number = number.dropLast(1); text(R.id.number, number) }
        click(R.id.dial) { if (number.isNotEmpty() && !car.phone.dial(number)) toast("Chưa có kênh gọi Bluetooth với điện thoại") }
        v<ListView>(R.id.contacts).setOnItemClickListener { l, _, i, _ -> number = (l.getItemAtPosition(i) as Contact).number; text(R.id.number, number) }
        v<EditText>(R.id.contact_filter).addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) = renderContacts()
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        click(R.id.call_answer) { if (!car.phone.answer()) toast("Không gửi được lệnh, hãy nghe máy trên điện thoại") }
        click(R.id.call_end) { if (!car.phone.hangUp()) toast("Không gửi được lệnh, hãy tắt máy trên điện thoại") }
        for (id in intArrayOf(R.id.call_volume_down, R.id.set_volume_down)) click(id) { car.callVolume(false) }
        for (id in intArrayOf(R.id.call_volume_up, R.id.set_volume_up)) click(id) { car.callVolume(true) }
        click(R.id.call_hide) { hiddenCall = true; renderCall() }
    }

    /** Nút tăng, giảm mic của xe: ở màn hình cuộc gọi và trong Cài đặt. */
    private fun setupMic() {
        fun step(by: Int) {
            val m = car.mic ?: return toast("Đầu xe không cho app chỉnh mức mic")
            val now = m.level ?: return toast("Đầu xe không cho app chỉnh mức mic")
            if (!m.set(now + by)) toast("Đầu xe không nhận mức mic mới")
            renderMic()
        }
        for (id in intArrayOf(R.id.call_mic_up, R.id.set_mic_up)) click(id) { step(MicGain.STEP) }
        for (id in intArrayOf(R.id.call_mic_down, R.id.set_mic_down)) click(id) { step(-MicGain.STEP) }
        click(R.id.set_mic_test) {
            if (micTest != null) micTest?.stop()
            else if (granted(Manifest.permission.RECORD_AUDIO)) testMic()
            else requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MIC)
        }
    }

    private var micTest: MicTest? = null

    private fun testMic() {
        if (micTest != null) return
        if (car.phone.call.state != CallState.IDLE) return toast("Đang có cuộc gọi, hãy thử lại sau")
        car.micTest(true)
        text(R.id.set_mic_test, "Dừng thử mic"); show(R.id.set_mic_bar, true)
        micTest = MicTest { s ->
            text(R.id.set_mic_result, s.text); show(R.id.set_mic_result, true)
            v<ProgressBar>(R.id.set_mic_bar).progress = s.level
            if (s.done) { micTest = null; car.micTest(false); text(R.id.set_mic_test, "Thử mic") }
        }.also { it.start() }
    }

    private fun renderVolumeKeys(calling: Boolean) {
        volumeControlStream = if (calling) AudioManager.STREAM_VOICE_CALL else AudioManager.STREAM_MUSIC
        show(R.id.call_volume_row, !car.phoneMic); show(R.id.set_volume_row, !car.phoneMic)
        val steps = car.pendingCallVolume
        text(R.id.set_volume_level, if (steps == 0) "Loa cuộc gọi" else "Cuộc gọi tới: ${if (steps > 0) "tăng" else "giảm"} ${kotlin.math.abs(steps)} nấc")
    }

    private fun renderMic() {
        val level = car.mic?.level
        show(R.id.call_mic_row, level != null && !car.phoneMic)
        for (id in intArrayOf(R.id.call_mic_level, R.id.set_mic_level)) text(id, if (level != null) "Mic của xe: $level/${MicGain.MAX}" else "Mic của xe")
        val note = if (level == null) "Đầu xe không cho app chỉnh mức mic." else if (car.phoneMic) "Đang nghe và nói trên điện thoại nên mức này chưa có tác dụng." else ""
        text(R.id.set_mic_note, note); show(R.id.set_mic_note, note.isNotEmpty())
    }

    private fun press(k: Char) { if (number.length < 20) { number += k; text(R.id.number, number) } }

    /** Danh bạ trên đầu xe (app Bluetooth gốc thường đồng bộ từ điện thoại vào đây). */
    private fun loadContacts() {
        if (!granted(Manifest.permission.READ_CONTACTS)) return
        Thread {
            val name = ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
            val list = contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, arrayOf(name, ContactsContract.CommonDataKinds.Phone.NUMBER),
                null, null, "$name COLLATE LOCALIZED ASC")?.use { c ->
                generateSequence { if (c.moveToNext()) c else null }.filter { c.getString(1) != null }.map { Contact(c.getString(0) ?: c.getString(1), c.getString(1)) }.toList()
            } ?: emptyList()
            handler.post { contacts = list; renderContacts() }
        }.start()
    }

    private fun renderContacts() {
        val q = plain(v<EditText>(R.id.contact_filter).text.toString())
        v<ListView>(R.id.contacts).adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, contacts.filter { q in plain(it.name) || q in it.number })
        show(R.id.contacts_empty, contacts.isEmpty())
    }

    /** Bỏ dấu để gõ "anh" tìm được "Ánh". */
    private fun plain(s: String) = Normalizer.normalize(s.trim().lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").replace('đ', 'd')

    private var callerNumber = ""
    private var callerName = ""
    private fun callerName(n: String): String {
        if (n == callerNumber) return callerName
        callerNumber = n
        callerName = if (n.isEmpty() || !granted(Manifest.permission.READ_CONTACTS)) "" else
            contentResolver.query(Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(n)),
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: ""
        return callerName
    }

    private fun renderCall() {
        val c = car.phone.call
        renderVolumeKeys(c.state != CallState.IDLE)
        if (c.state == CallState.IDLE) { hiddenCall = false; show(R.id.call, false); return }
        show(R.id.call, !hiddenCall)
        val ringing = c.state == CallState.RINGING
        val name = callerName(c.number)
        text(R.id.call_state, if (ringing) "Cuộc gọi đến" else "Đang gọi")
        text(R.id.call_name, name.ifEmpty { c.number.ifEmpty { "Số không xác định" } })
        text(R.id.call_number, if (name.isEmpty()) "" else c.number)
        show(R.id.call_answer, ringing)
        text(R.id.call_end, if (ringing) "Từ chối" else "Kết thúc")
        text(R.id.call_mic, if (car.phoneMic) "Nghe và nói trên điện thoại" else "Nghe và nói qua loa, mic của xe")
    }

    // --- EQ dùng chung cho nhạc điện thoại, YouTube và ổ đĩa ---
    private fun setupEq() {
        val row = v<LinearLayout>(R.id.presets)
        val d = resources.displayMetrics.density
        fun change(set: (EqConfig) -> EqConfig) { car.eq.config = set(car.eq.config); renderEq() }
        EqPresets.NAMES.forEachIndexed { i, name ->
            row.addView(TextView(this, null, 0, R.style.Btn).apply {
                text = name
                setOnClickListener { change { it.withGains(EqPresets.gains(i)) } }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, (52 * d).toInt()).apply { rightMargin = (8 * d).toInt() })
        }
        click(R.id.eq_on) { change { it.withEnabled(!it.enabled) } }
        click(R.id.eq_reset) { change { EqConfig.flat().withEnabled(it.enabled) } }
        v<EqView>(R.id.eq_view).onChange = { g -> change { it.withGains(g) } }
        // Mỗi nấc 0,5 dB; treble và khuếch đại có 0 dB ở giữa
        slide(R.id.bass) { p -> change { it.withBass(p / 2f) } }
        slide(R.id.treble) { p -> change { it.withTreble((p - 24) / 2f) } }
        slide(R.id.preamp) { p -> change { it.withPreamp((p - 24) / 2f) } }
        slide(R.id.surround) { p -> change { it.withWidth(p / 100f) } }
        val native = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL)
            .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, 0).putExtra(AudioEffect.EXTRA_PACKAGE_NAME, packageName)
        show(R.id.eq_native, native.resolveActivity(packageManager) != null)
        click(R.id.eq_native) { startActivityForResult(native, 2) } // bảng EQ cần biết app nào gọi
    }

    private fun renderEq() {
        val e = car.eq
        val c = e.config
        v<EqView>(R.id.eq_view).show(c.gains(), c.enabled)
        v<View>(R.id.eq_on).isSelected = c.enabled
        text(R.id.eq_on, if (c.enabled) "EQ bật" else "EQ tắt")
        val row = v<LinearLayout>(R.id.presets)
        val preset = EqPresets.match(c)
        for (i in 0 until row.childCount) row.getChildAt(i).isSelected = i == preset
        v<SeekBar>(R.id.bass).progress = (c.bass * 2).roundToInt(); text(R.id.bass_label, "Bass ${EqView.db(c.bass)}")
        v<SeekBar>(R.id.treble).progress = (c.treble * 2).roundToInt() + 24; text(R.id.treble_label, "Treble ${EqView.db(c.treble)}")
        v<SeekBar>(R.id.preamp).progress = (c.preamp * 2).roundToInt() + 24; text(R.id.preamp_label, "Khuếch đại ${EqView.db(c.preamp)}")
        v<SeekBar>(R.id.surround).progress = (c.width * 100).roundToInt(); text(R.id.surround_label, "Vòm ${(c.width * 100).roundToInt()}%")
        text(R.id.eq_status, when {
            !c.enabled -> "EQ đang tắt"
            e.playerActive -> "✓ Nhạc ${if (NowPlaying.track()?.isLocal == true) "trong ổ đĩa" else "YouTube"} đang đi qua EQ này"
            !car.systemEq -> "Áp dụng cho YouTube và ổ đĩa. Muốn chỉnh cả nhạc Bluetooth, bật mục EQ trong Cài đặt."
            else -> e.error ?: car.eqPath.text
        })
    }

    // --- Cài đặt và kiểm tra phần cứng ---
    private fun setupSettings() {
        fun go(a: String) { try { startActivity(Intent(a)) } catch (e: RuntimeException) { toast("Đầu xe không có trang này, hãy mở trong cài đặt gốc của xe") } }
        click(R.id.set_bt) { go(Settings.ACTION_BLUETOOTH_SETTINGS) }
        click(R.id.set_wifi) { go(Settings.ACTION_WIFI_SETTINGS) }
        click(R.id.set_update) { updates.checkNow() }
        text(R.id.set_version, "AutoCar ${BuildConfig.VERSION_NAME}")
        click(R.id.set_author) {
            try { startActivity(Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", "nguyenvanhoa.dn89@gmail.com", null))) }
            catch (e: ActivityNotFoundException) { toast("Đầu xe chưa có app gửi email") }
        }
        renderUpdate()
        click(R.id.set_visible) { go(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE) }
        click(R.id.set_radio_scan) {
            toast("Đang quét app radio của xe…")
            Thread {
                val lines = RadioScan.report(this)
                runOnUiThread { lines.forEach { Diag.note(it) }; renderSettings() }
            }.start()
        }
        click(R.id.set_reset_app) { confirmResetApp() }
        click(R.id.set_reset_device) { confirmResetDevice() }
        fun bind(id: Int, value: Boolean, set: (Boolean) -> Unit) = v<Switch>(id).run { isChecked = value; setOnCheckedChangeListener { _, on -> set(on) } }
        bind(R.id.set_mic, car.phoneMic) { car.phoneMic = it }
        bind(R.id.set_eq, car.systemEq) { car.systemEq = it; renderEq() }
        v<DriveView>(R.id.drive).plate = car.plate
        v<EditText>(R.id.set_plate).run {
            setText(car.plate)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable) { car.plate = s.toString(); v<DriveView>(R.id.drive).plate = car.plate }
            })
        }
        bind(R.id.set_bars, car.realBars) {
            car.realBars = it
            if (it && !granted(Manifest.permission.RECORD_AUDIO)) requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_BARS)
        }
        bind(R.id.set_weather, car.showWeather) { car.showWeather = it }
        bind(R.id.set_voice, car.nav.voice) { car.nav.voice = it }
        v<RadioGroup>(R.id.set_nav_app).run {
            check(when (car.nav.navApp) { NavApp.GOOGLE -> R.id.nav_google; NavApp.NAVITEL -> R.id.nav_navitel; else -> R.id.nav_inapp })
            setOnCheckedChangeListener { _, id -> car.nav.navApp = when (id) { R.id.nav_google -> NavApp.GOOGLE; R.id.nav_navitel -> NavApp.NAVITEL; else -> NavApp.IN_APP } }
        }
        bind(R.id.set_boot, car.autoStart) { car.autoStart = it }
    }

    private fun renderUpdate() { text(R.id.set_update_status, updates.status); text(R.id.set_update, updates.button) }

    private fun renderSettings() {
        val p = car.phone
        text(R.id.set_status, p.name?.let { "Đã kết nối với $it" } ?: "Chưa kết nối điện thoại")
        fun line(ok: Boolean, name: String, yes: String, no: String) = "${if (ok) "✓" else "✗"} $name: ${if (ok) yes else no}"
        text(R.id.set_diag, listOf(
            line(p.hasAdapter, "Bluetooth Android", "có", "không có, xe dùng module Bluetooth riêng"),
            line(p.hasSink, "Nhạc Bluetooth (A2DP)", "do Android xử lý", "do app gốc của xe xử lý; EQ này có thể không tác động"),
            line(p.hasAvrcp, "Điều khiển nhạc (AVRCP)", "có; tên bài chỉ hiện nếu firmware của xe hỗ trợ", "không có, dùng app Bluetooth gốc"),
            if (car.tsCar) "✓ Đầu xe TS: tự chuyển sang nhạc Bluetooth khi điện thoại phát" else "",
            line(p.hasHandsFree, "Cuộc gọi (HFP)", if (car.phoneMic) "có, nghe và nói trên điện thoại" else "có, nghe và nói qua loa, mic của xe", "không có; để dùng mic điện thoại, tắt mục Cuộc gọi của xe trên điện thoại"),
            if (!car.systemEq) "✓ EQ toàn hệ thống: đang tắt, app không can thiệp vào nhạc Bluetooth" else line(car.eq.active || car.eq.playerActive || car.eq.flat, "EQ toàn hệ thống", if (car.eq.flat) "đang phẳng nên không can thiệp vào âm thanh" else if (car.eq.playerActive) "đang nhường EQ của trình phát trong app" else "${car.eq.bandCount} băng tần", car.eq.error ?: "đang tắt"),
            if (car.systemEq) "    " + car.eqPath.text else "",
            car.mic?.let { m -> line(m.level != null, "Độ nhạy mic của xe", "${m.level}/${MicGain.MAX}", "đầu xe không cho app chỉnh") } ?: "",
            line(packageManager.hasSystemFeature(PackageManager.FEATURE_LOCATION_GPS), "GPS", "có", "không có, không hiện được vị trí xe"),
            line(car.nav.voiceReady == true, "Giọng đọc tiếng Việt", "có", "chưa có, cài bộ đọc tiếng Việt để nghe chỉ đường"),
            "Đầu xe: ${Build.MANUFACTURER} ${Build.MODEL} · ${Build.HARDWARE} · ${Build.DISPLAY} · Android ${Build.VERSION.RELEASE}",
        ).filter { it.isNotEmpty() }.plus(Diag.lines().let { if (it.isEmpty()) it else listOf("", "Nhật ký:") + it }).joinToString("\n"))
    }

    /** Xoá toàn bộ cài đặt và dữ liệu của app rồi tự khởi động lại. */
    private fun confirmResetApp() {
        AlertDialog.Builder(this)
            .setTitle("Reset ứng dụng")
            .setMessage("Xoá toàn bộ cài đặt và dữ liệu của AutoCar (biển số, dẫn đường, đăng nhập Google, EQ…) rồi khởi động lại app?")
            .setPositiveButton("Reset") { _, _ ->
                (getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).clearApplicationUserData()
            }
            .setNegativeButton("Huỷ", null)
            .show()
    }

    /** Khởi động lại đầu xe (cần quyền root của máy). */
    private fun confirmResetDevice() {
        AlertDialog.Builder(this)
            .setTitle("Khởi động lại đầu xe")
            .setMessage("Khởi động lại toàn bộ đầu xe Android? Cần đầu xe cho quyền root.")
            .setPositiveButton("Khởi động lại") { _, _ ->
                toast("Đang khởi động lại…")
                Thread {
                    val root = RootShell.request(RootShell::execute)
                    if (root != null) root.run("reboot")
                    else runOnUiThread { toast("Không khởi động lại được: đầu xe không cho quyền root") }
                }.start()
            }
            .setNegativeButton("Huỷ", null)
            .show()
    }

    companion object {
        private const val REQUEST_MIC = 41
        private const val REQUEST_BARS = 42
        @Volatile var visible = false
        /** Trình phát nhúng đang chạy lúc màn hình được tạo lại để đổi ngày/đêm. */
        private var resumeEmbed = false
    }
}