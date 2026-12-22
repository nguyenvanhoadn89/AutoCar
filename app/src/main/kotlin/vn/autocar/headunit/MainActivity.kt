package vn.autocar.headunit

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.os.Build
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.ContactsContract
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@SuppressLint("SetTextI18n")
class MainActivity : Activity() {
    private lateinit var car: Core
    private lateinit var map: MapScreen
    private val updates by lazy { UpdatePrompt(this) }
    private val handler = Handler(Looper.getMainLooper())
    private val audio by lazy { getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    private val tabs = listOf(R.id.tab_home to R.id.page_home, R.id.tab_map to R.id.page_map, R.id.tab_music to R.id.page_music,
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
        car.http // đặt CA mới trước khi bản đồ tải ảnh đầu tiên
        setContentView(R.layout.main)
        map = MapScreen(this, car.nav)
        map.setNight(night)
        savedInstanceState?.run { number = getString("number", ""); hiddenCall = getBoolean("hidden_call"); text(R.id.number, number) }
        tabs.forEach { (tab, page) -> click(tab) { open(page) } }
        setupMedia(); setupPhone(); setupEq(); setupSettings()
        open(savedInstanceState?.getInt("page") ?: R.id.page_home)
        val missing = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.READ_CONTACTS).filterNot { granted(it) }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1)
        updates.checkOnce()
    }

    fun open(target: Int) {
        page = target
        tabs.forEach { (t, p) -> v<View>(t).isSelected = p == target; show(p, p == target) }
        if (target == R.id.page_eq || target == R.id.page_music) syncVolume()
        if (target == R.id.page_phone) loadContacts()
        currentFocus?.let { (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(it.windowToken, 0) }
    }

    override fun onSaveInstanceState(o: Bundle) { super.onSaveInstanceState(o); o.putInt("page", page); o.putString("number", number); o.putBoolean("hidden_call", hiddenCall) }

    override fun onStart() {
        super.onStart()
        visible = true
        map.onResume()
        car.observe(refresh)
        car.trackLocation(true)
        handler.post(tick)
    }

    override fun onStop() {
        visible = false
        map.onPause()
        car.unobserve(refresh)
        car.trackLocation(false)
        handler.removeCallbacks(tick)
        super.onStop()
    }

    override fun onDestroy() { updates.stop(); super.onDestroy() }

    override fun onRequestPermissionsResult(r: Int, p: Array<out String>, g: IntArray) = car.trackLocation(true)

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (page == R.id.page_map && map.closeSearch()) return
        if (page != R.id.page_home) open(R.id.page_home) else moveTaskToBack(true)
    }

    // --- Cập nhật định kỳ: đồng hồ, tốc độ, tiến độ bài hát ---
    private val vi = Locale.forLanguageTag("vi")
    private val clock = SimpleDateFormat("HH:mm", vi)
    private val date = SimpleDateFormat("EEEE, d 'tháng' M", vi)
    private val tick = object : Runnable {
        override fun run() {
            val now = Date()
            text(R.id.clock, clock.format(now))
            text(R.id.date, date.format(now).replaceFirstChar { it.uppercase() })
            speed(); progress()
            if (car.night() != night) { recreate(); return }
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
        val title = m?.title?.ifEmpty { null } ?: if (m?.playing == true) "Đang phát từ điện thoại" else "Chưa phát nhạc"
        text(R.id.title, title); text(R.id.home_title, title)
        text(R.id.artist, m?.artist ?: ""); text(R.id.home_artist, m?.artist ?: "")
        text(R.id.source, p.name?.let { "Từ $it" } ?: "Kết nối Bluetooth với điện thoại để nghe nhạc")
        val icon = if (m?.playing == true) R.drawable.ic_pause else R.drawable.ic_play
        v<ImageView>(R.id.play).setImageResource(icon); v<ImageView>(R.id.home_play).setImageResource(icon)
        speed(); progress()

        val nav = car.nav
        val step = nav.progress?.takeIf { nav.guiding }
        text(R.id.nav_title, step?.let { Route.formatDistance(it.toNext) } ?: nav.destination?.name ?: "Đi đâu?")
        text(R.id.nav_text, step?.next?.text ?: if (nav.destination != null) "Chạm để xem đường đi và bắt đầu" else "Chạm để tìm địa điểm")
        v<ImageView>(R.id.nav_icon).run {
            setImageResource(if (step != null) R.drawable.ic_turn else if (nav.destination != null) R.drawable.pin else R.drawable.ic_search)
            rotation = (step?.next?.angle ?: 0).toFloat()
        }
        show(R.id.eta, step != null)
        if (step != null) {
            text(R.id.eta_time, clock.format(Date(System.currentTimeMillis() + (step.remainingSec * 1000).toLong())))
            text(R.id.eta_info, "${Route.formatDistance(step.remaining)} · ${Route.formatDuration(step.remainingSec)}")
        }
        // Chỉ uốn đường theo tuyến khi xe đang thật sự ở trên tuyến.
        nav.progress?.takeIf { it.offRoute < 60 }.let { on -> v<DriveView>(R.id.drive).update(if (on != null) nav.route else null, on?.along ?: 0.0, currentSpeed()) }
        text(R.id.phone_status, p.name?.let { n -> listOfNotNull(n, p.battery?.let { "pin ${it * 20}%" }, p.signal?.let { "sóng $it/5" }).joinToString(" · ") }
            ?: "Chưa kết nối điện thoại")
        map.render(); renderCall(); renderEq(); renderSettings()
    }

    // --- Nhạc ---
    private fun setupMedia() {
        for (id in intArrayOf(R.id.play, R.id.home_play)) click(id) { car.control(MediaCommand.TOGGLE) }
        for (id in intArrayOf(R.id.next, R.id.home_next)) click(id) { car.control(MediaCommand.NEXT) }
        for (id in intArrayOf(R.id.prev, R.id.home_prev)) click(id) { car.control(MediaCommand.PREV) }
        click(R.id.home_media) { open(R.id.page_music) }
        click(R.id.home_nav) { open(R.id.page_map) }
        click(R.id.home_google) { map.openGoogleMaps() }
        click(R.id.assistant) { if (!car.phone.assistant()) toast("Không mở được trợ lý qua Bluetooth") }
        click(R.id.night) {
            car.dayNight = car.dayNight.next(night)
            if (car.night() != night) recreate() else renderDayNight()
        }
        renderDayNight()
        for (id in intArrayOf(R.id.volume, R.id.eq_volume)) {
            v<SeekBar>(id).max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            slide(id) { audio.setStreamVolume(AudioManager.STREAM_MUSIC, it, 0) }
        }
    }

    private fun renderDayNight() = v<TextView>(R.id.night).run {
        text = car.dayNight.label
        setCompoundDrawablesWithIntrinsicBounds(0, car.dayNight.icon, 0, 0)
    }

    private fun syncVolume() { for (id in intArrayOf(R.id.volume, R.id.eq_volume)) v<SeekBar>(id).progress = audio.getStreamVolume(AudioManager.STREAM_MUSIC) }

    private fun slide(id: Int, set: (Int) -> Unit) = v<SeekBar>(id).setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) { if (user) set(p) }
        override fun onStartTrackingTouch(s: SeekBar) {}
        override fun onStopTrackingTouch(s: SeekBar) {}
    })

    private fun progress() {
        val dur = car.phone.media?.durationMs ?: 0
        val pos = car.phone.positionMs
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
        click(R.id.call_hide) { hiddenCall = true; renderCall() }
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
        if (c.state == CallState.IDLE) { hiddenCall = false; show(R.id.call, false); return }
        show(R.id.call, !hiddenCall)
        val ringing = c.state == CallState.RINGING
        val name = callerName(c.number)
        text(R.id.call_state, if (ringing) "Cuộc gọi đến" else "Đang gọi")
        text(R.id.call_name, name.ifEmpty { c.number.ifEmpty { "Số không xác định" } })
        text(R.id.call_number, if (name.isEmpty()) "" else c.number)
        show(R.id.call_answer, ringing)
        text(R.id.call_end, if (ringing) "Từ chối" else "Kết thúc")
        show(R.id.call_mic, car.phoneMic)
    }

    // --- EQ ---
    private fun setupEq() {
        val row = v<LinearLayout>(R.id.presets)
        val d = resources.displayMetrics.density
        for ((id, name) in EqPreset.ALL.map { it.id to it.label } + (EqPreset.CUSTOM to "Tự chỉnh"))
            row.addView(TextView(this, null, 0, R.style.Btn).apply {
                text = name; tag = id
                setOnClickListener { car.eq.select(id); renderEq() }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, (52 * d).toInt()).apply { rightMargin = (8 * d).toInt() })
        click(R.id.eq_on) { car.eq.enabled = !car.eq.enabled; renderEq() }
        v<EqView>(R.id.eq_view).onChange = { b, g -> car.eq.setGain(b, g); renderEq() }
        slide(R.id.bass) { car.eq.bass = it }
        slide(R.id.surround) { car.eq.surround = it }
        val native = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL)
            .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, 0).putExtra(AudioEffect.EXTRA_PACKAGE_NAME, packageName)
        show(R.id.eq_native, native.resolveActivity(packageManager) != null)
        click(R.id.eq_native) { startActivityForResult(native, 2) } // bảng EQ cần biết app nào gọi
        v<SeekBar>(R.id.bass).progress = car.eq.bass
        v<SeekBar>(R.id.surround).progress = car.eq.surround
    }

    private fun renderEq() {
        val e = car.eq
        v<EqView>(R.id.eq_view).show(e.centers, e.gains, e.maxGain, e.enabled)
        v<View>(R.id.eq_on).isSelected = e.enabled
        text(R.id.eq_on, if (e.enabled) "EQ bật" else "EQ tắt")
        val row = v<LinearLayout>(R.id.presets)
        for (i in 0 until row.childCount) row.getChildAt(i).run { isSelected = tag == e.preset }
        v<View>(R.id.bass).isEnabled = e.hasBass
        v<View>(R.id.surround).isEnabled = e.hasSurround
        text(R.id.eq_status, e.error ?: if (e.enabled) car.eqPath.text else "EQ đang tắt")
    }

    // --- Cài đặt và kiểm tra phần cứng ---
    private fun setupSettings() {
        fun go(a: String) { try { startActivity(Intent(a)) } catch (e: RuntimeException) { toast("Đầu xe không có trang này, hãy mở trong cài đặt gốc của xe") } }
        click(R.id.set_bt) { go(Settings.ACTION_BLUETOOTH_SETTINGS) }
        click(R.id.set_wifi) { go(Settings.ACTION_WIFI_SETTINGS) }
        click(R.id.set_update) { updates.checkNow() }
        text(R.id.set_version, "Phiên bản ${BuildConfig.VERSION_NAME} · Tác giả: Mr Hòa")
        click(R.id.set_visible) { go(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE) }
        fun bind(id: Int, value: Boolean, set: (Boolean) -> Unit) = v<Switch>(id).run { isChecked = value; setOnCheckedChangeListener { _, on -> set(on) } }
        bind(R.id.set_mic, car.phoneMic) { car.phoneMic = it }
        bind(R.id.set_voice, car.nav.voice) { car.nav.voice = it }
        bind(R.id.set_boot, car.autoStart) { car.autoStart = it }
    }

    private fun renderSettings() {
        val p = car.phone
        text(R.id.set_status, p.name?.let { "Đã kết nối với $it" } ?: "Chưa kết nối điện thoại")
        fun line(ok: Boolean, name: String, yes: String, no: String) = "${if (ok) "✓" else "✗"} $name: ${if (ok) yes else no}"
        text(R.id.set_diag, listOf(
            line(p.hasAdapter, "Bluetooth Android", "có", "không có, xe dùng module Bluetooth riêng"),
            line(p.hasSink, "Nhạc Bluetooth (A2DP)", "do Android xử lý", "do app gốc của xe xử lý; EQ này có thể không tác động"),
            line(p.hasAvrcp, "Điều khiển nhạc (AVRCP)", "có; tên bài chỉ hiện nếu firmware của xe hỗ trợ", "không có, dùng app Bluetooth gốc"),
            line(p.hasHandsFree, "Cuộc gọi (HFP)", "có, âm thanh tự trả về điện thoại", "không có; để dùng mic điện thoại, tắt mục Cuộc gọi của xe trên điện thoại"),
            line(car.eq.active, "EQ toàn hệ thống", "${car.eq.centers.size} băng tần", car.eq.error ?: "đang tắt"),
            "    " + car.eqPath.text,
            line(packageManager.hasSystemFeature(PackageManager.FEATURE_LOCATION_GPS), "GPS", "có", "không có, không hiện được vị trí xe"),
            line(car.nav.voiceReady == true, "Giọng đọc tiếng Việt", "có", "chưa có, cài bộ đọc tiếng Việt để nghe chỉ đường"),
            "Đầu xe: ${Build.MANUFACTURER} ${Build.MODEL} · ${Build.HARDWARE} · ${Build.DISPLAY} · Android ${Build.VERSION.RELEASE}",
        ).joinToString("\n"))
    }

    companion object { @Volatile var visible = false }
}