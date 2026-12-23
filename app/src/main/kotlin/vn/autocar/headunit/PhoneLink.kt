package vn.autocar.headunit

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.Parcelable
import android.os.SystemClock
import android.view.KeyEvent
import com.nhaceq.app.Diag

enum class MediaCommand { PLAY, PAUSE, TOGGLE, NEXT, PREV }
enum class CallState { IDLE, RINGING, ACTIVE }

data class Media(val title: String, val artist: String, val album: String, val playing: Boolean, val positionMs: Long, val durationMs: Long)
data class Call(val state: CallState, val number: String)

/**
 * Nói chuyện với điện thoại (Android hoặc iPhone) bằng các profile Bluetooth chuẩn, không cần app trên điện thoại:
 * A2DP (nhạc), AVRCP (điều khiển, tên bài), HFP (cuộc gọi, pin, sóng).
 * Vai trò "phía xe" là API ẩn của Android 6, chỉ có khi hãng đầu xe bật trong firmware,
 * nên mọi lời gọi đều qua reflection và được phép thất bại.
 */
@Suppress("DEPRECATION")
@SuppressLint("MissingPermission") // targetSdk 28: quyền BLUETOOTH được cấp khi cài
class PhoneLink(private val context: Context, private val usePhoneMic: () -> Boolean, private val inAppPlaying: () -> Boolean, private val changed: () -> Unit) {
    private val adapter: BluetoothAdapter? = BluetoothAdapter.getDefaultAdapter()
    private val proxies = HashMap<Int, BluetoothProfile>()

    var media: Media? = null; private set
    private var mediaAt = 0L
    var call = Call(CallState.IDLE, ""); private set
    /** 0..5 như HFP báo về; null = chưa biết. */
    var battery: Int? = null; private set
    var signal: Int? = null; private set

    val hasAdapter get() = adapter != null
    val hasSink get() = A2DP_SINK in proxies
    val hasAvrcp get() = AVRCP in proxies
    val hasHandsFree get() = HEADSET_CLIENT in proxies
    val canControl get() = hasAvrcp && musicDevice != null
    val canCall get() = devices(HEADSET_CLIENT).isNotEmpty()

    private val musicDevice get() = devices(AVRCP).firstOrNull() ?: devices(A2DP_SINK).firstOrNull()
    val name: String? get() = try {
        (devices(A2DP_SINK).firstOrNull() ?: devices(HEADSET_CLIENT).firstOrNull())?.let { it.name ?: it.address }
    } catch (e: SecurityException) { null }

    val positionMs: Long get() {
        val m = media ?: return 0
        val p = m.positionMs + if (m.playing) SystemClock.elapsedRealtime() - mediaAt else 0
        return if (m.durationMs > 0) p.coerceIn(0, m.durationMs) else p
    }

    private fun devices(profile: Int): List<BluetoothDevice> =
        try { proxies[profile]?.connectedDevices ?: emptyList() } catch (e: RuntimeException) { emptyList() }

    fun start() {
        val f = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
        for (a in arrayOf(SINK_STATE, SINK_PLAYING, TRACK_EVENT, HFP_STATE, HFP_AUDIO, HFP_CALL, HFP_EVENT, TS_TRACK, TS_STATUS, TS_EVENT)) f.addAction(a)
        context.registerReceiver(receiver, f)
        bind()
    }

    private fun bind() {
        val a = adapter ?: return
        for (p in intArrayOf(A2DP_SINK, AVRCP, HEADSET_CLIENT)) if (p !in proxies) try {
            a.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) { proxies[profile] = proxy; changed() }
                override fun onServiceDisconnected(profile: Int) { proxies.remove(profile); changed() }
            }, p)
        } catch (e: RuntimeException) {} // firmware không có profile này
    }

    /** Gọi hàm ẩn; false nếu firmware không có hoặc từ chối. */
    private fun invoke(profile: Int, name: String, types: Array<Class<*>?>, vararg args: Any): Boolean {
        val p = proxies[profile] ?: return false
        return try { p.javaClass.getMethod(name, *types).invoke(p, *args) != false }
        catch (e: ReflectiveOperationException) { false } catch (e: RuntimeException) { false }
    }

    // --- Nhạc ---
    fun control(c: MediaCommand): Boolean {
        val d = musicDevice ?: return false
        val key = when (c) {
            MediaCommand.PLAY -> 0x44
            MediaCommand.PAUSE -> 0x46
            MediaCommand.TOGGLE -> if (media?.playing == true) 0x46 else 0x44
            MediaCommand.NEXT -> 0x4B
            MediaCommand.PREV -> 0x4C
        }
        val types = arrayOf(BluetoothDevice::class.java, INT, INT)
        return (invoke(AVRCP, "sendPassThroughCmd", types, d, key, KeyEvent.ACTION_DOWN) &&
            invoke(AVRCP, "sendPassThroughCmd", types, d, key, KeyEvent.ACTION_UP)).also { note("app gửi lệnh $c: $it") }
    }

    private fun track(i: Intent) {
        val md = i.getParcelableExtra<MediaMetadata>("$AVRCP_NS.extra.METADATA")
        val st = i.getParcelableExtra<PlaybackState>("$AVRCP_NS.extra.PLAYBACK")
        val old = media ?: Media("", "", "", false, 0, 0)
        val position = st?.position ?: if (md != null) 0 else positionMs
        media = old.copy(
            title = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: old.title,
            artist = if (md != null) md.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: "" else old.artist,
            album = if (md != null) md.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: "" else old.album,
            durationMs = md?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0) ?: old.durationMs,
            playing = st?.let { it.state == PlaybackState.STATE_PLAYING } ?: old.playing,
            positionMs = position.coerceAtLeast(0),
        )
        mediaAt = SystemClock.elapsedRealtime()
    }

    /** Đầu xe TS phát tên bài bằng thông báo riêng: từng cặp mã thuộc tính AVRCP và nội dung. */
    private fun tsTrack(i: Intent) {
        val a = HashMap<Int, String>()
        for (n in 0 until i.getByteExtra("$TS_NS.extra.COUNT", 0)) i.getStringExtra("$TS_NS.extra.VALUE_%x".format(n))?.let { a[i.getIntExtra("$TS_NS.extra.ATTRIBUTE_ID_%x".format(n), 0)] = it.trim() }
        val title = a[1] ?: return
        val old = media ?: Media("", "", "", false, 0, 0)
        val same = title == old.title
        media = old.copy(title = title, artist = a[2] ?: "", album = a[3] ?: "", durationMs = a[7]?.toLongOrNull()?.coerceAtLeast(0) ?: if (same) old.durationMs else 0, positionMs = if (same) positionMs else 0)
        mediaAt = SystemClock.elapsedRealtime()
    }

    private fun tsStatus(i: Intent) {
        val state = i.getByteExtra("$TS_NS.extra.PLAY_STATUS", -1).toInt()
        if (state !in 0..2) return // đang tua hoặc lỗi
        confirm(state == 1)
        val length = i.getIntExtra("$TS_NS.extra.SONG_LENGTH", -1).toLong()
        val position = i.getIntExtra("$TS_NS.extra.SONG_POSITION", -1).toLong()
        val old = media ?: Media("", "", "", false, 0, 0)
        media = old.copy(playing = state == 1, durationMs = if (length > 0) length else old.durationMs, positionMs = if (position >= 0) position else positionMs)
        mediaAt = SystemClock.elapsedRealtime()
    }

    /** Android 6 gốc không gửi tên bài, chỉ báo nhạc đang chạy hay dừng. */
    private fun playing(on: Boolean) {
        media = (media ?: Media("", "", "", false, 0, 0)).copy(playing = on, positionMs = positionMs)
        mediaAt = SystemClock.elapsedRealtime()
    }

    /** Kênh nhạc Bluetooth đang mở. Chưa chắc là nhạc: tiếng khóa màn hình, bàn phím, thông báo của điện thoại cũng mở kênh vài giây. */
    private var streamOpen = false
    /** Điện thoại tự báo đang phát hay dừng (AVRCP) từ lúc mở kênh; null = chưa báo. */
    private var confirmed: Boolean? = null

    private fun confirm(on: Boolean) {
        if (confirmed != on) note(if (on) "điện thoại báo: đang phát" else "điện thoại báo: không phát")
        confirmed = on
    }

    private fun stream(open: Boolean) {
        streamOpen = open
        note(if (open) "nhạc: phát" else "nhạc: dừng")
        if (!open) { confirmed = null; playing(false) }
        else if (confirmed == true || !inAppPlaying()) playing(true)
        else note("app đang phát nhạc nên bỏ qua, có thể chỉ là tiếng khóa máy")
    }

    /** Nhạc trong app đã dừng mà kênh vẫn mở: coi như điện thoại đang phát. */
    fun settle() { if (streamOpen && confirmed == null && media?.playing != true && !inAppPlaying()) playing(true) }

    /** Thông báo AVRCP của đầu xe TS: sự kiện 1 là đổi trạng thái phát, giá trị 1 là đang phát. */
    private fun tsEvent(i: Intent) {
        if (i.getByteExtra("$TS_NS.extra.EVENTID", 0).toInt() != 1 || i.getLongExtra("$TS_NS.extra.PARAM", -1) != 1L) return
        confirm(true)
        if (media?.playing != true) playing(true)
    }

    // --- Cuộc gọi ---
    /**
     * Trả âm thanh cuộc gọi về điện thoại (đóng kênh SCO) để dùng mic của điện thoại.
     * Vẫn giữ kênh điều khiển HFP nên xe hiện được người gọi và nghe/tắt máy.
     */
    fun applyCallPolicy() {
        if (usePhoneMic()) { if (voice != 0) note("trả tiếng gọi về điện thoại: ${invoke(HEADSET_CLIENT, "disconnectAudio", arrayOf())}") }
        else if (call.state == CallState.ACTIVE && voice == 0) note("xin tiếng gọi ra loa xe: ${invoke(HEADSET_CLIENT, "connectAudio", arrayOf())}")
    }
    /** Kênh thoại (SCO) giữa điện thoại và xe: 0 đóng, 1 đang mở, 2 đã mở. Loa và mic luôn đi cùng nhau trên kênh này. */
    private var voice = 0
    private val handler = Handler(Looper.getMainLooper())
    /** iPhone thường tự mở kênh thoại; chỉ xin khi nó không làm. */
    private val askForVoice = Runnable { if (!usePhoneMic()) applyCallPolicy() }

    fun note(s: String) = Diag.note(s)

    fun answer() = withCaller { invoke(HEADSET_CLIENT, "acceptCall", arrayOf(BluetoothDevice::class.java, INT), it, 0) }
    fun hangUp() = withCaller {
        if (call.state == CallState.RINGING) invoke(HEADSET_CLIENT, "rejectCall", arrayOf(BluetoothDevice::class.java), it)
        else invoke(HEADSET_CLIENT, "terminateCall", arrayOf(BluetoothDevice::class.java, INT), it, 0)
    }
    fun dial(number: String) = withCaller { invoke(HEADSET_CLIENT, "dial", arrayOf(BluetoothDevice::class.java, String::class.java), it, number) }
    /** Mở Google Assistant hoặc Siri trên điện thoại. */
    fun assistant() = withCaller { invoke(HEADSET_CLIENT, "startVoiceRecognition", arrayOf(BluetoothDevice::class.java), it) }

    private fun withCaller(run: (BluetoothDevice) -> Boolean): Boolean = devices(HEADSET_CLIENT).firstOrNull()?.let(run) ?: false

    private fun callChanged(i: Intent) {
        val c: Any = i.getParcelableExtra<Parcelable>("$HFP_NS.extra.CALL") ?: return
        try {
            val state = c.javaClass.getMethod("getState").invoke(c) as Int
            val number = c.javaClass.getMethod("getNumber").invoke(c) as? String ?: ""
            call = Call(when (state) {
                4, 5 -> CallState.RINGING // INCOMING, WAITING
                7 -> CallState.IDLE // TERMINATED
                else -> CallState.ACTIVE
            }, number)
            note("cuộc gọi: trạng thái $state")
            handler.removeCallbacks(askForVoice)
            if (call.state == CallState.ACTIVE && voice == 0) handler.postDelayed(askForVoice, 2_000)
        } catch (e: ReflectiveOperationException) {}
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val state = i.getIntExtra(BluetoothProfile.EXTRA_STATE, 0)
            when (i.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED ->
                    if (i.getIntExtra(BluetoothAdapter.EXTRA_STATE, 0) == BluetoothAdapter.STATE_ON) bind() else { media = null; streamOpen = false; confirmed = null; endCalls() }
                SINK_STATE -> { note("kênh nhạc: kết nối $state"); if (state == BluetoothProfile.STATE_DISCONNECTED) { media = null; streamOpen = false; confirmed = null } }
                SINK_PLAYING -> stream(state == 10) // STATE_PLAYING
                HFP_STATE -> if (state == BluetoothProfile.STATE_DISCONNECTED) endCalls()
                HFP_AUDIO -> { voice = state; note("kênh thoại: $state"); if (state != 0) applyCallPolicy() }
                HFP_CALL -> callChanged(i)
                HFP_EVENT -> {
                    i.getIntExtra("$HFP_NS.extra.BATTERY_LEVEL", -1).let { if (it >= 0) battery = it }
                    i.getIntExtra("$HFP_NS.extra.NETWORK_SIGNAL_STRENGTH", -1).let { if (it >= 0) signal = it }
                }
                TRACK_EVENT -> track(i)
                TS_TRACK -> tsTrack(i)
                TS_STATUS -> tsStatus(i)
                TS_EVENT -> tsEvent(i)
            }
            changed()
        }
    }

    private fun endCalls() { voice = 0; call = Call(CallState.IDLE, ""); battery = null; signal = null }

    companion object {
        private val INT: Class<*>? = Int::class.javaPrimitiveType
        const val A2DP_SINK = 11
        const val AVRCP = 12
        const val HEADSET_CLIENT = 16
        const val AVRCP_NS = "android.bluetooth.avrcp-controller.profile"
        const val HFP_NS = "android.bluetooth.headsetclient"
        /** Có từ Android 7; đầu xe Android 6 chỉ gửi khi hãng đã bổ sung. */
        const val TRACK_EVENT = "$AVRCP_NS.action.TRACK_EVENT"
        const val TS_NS = "com.autochips.bluetooth.avrcpct.profile"
        const val TS_TRACK = "$TS_NS.action.GET_ELEMENT_ATTRIBUTES"
        const val TS_STATUS = "$TS_NS.action.GET_PLAYER_STATUS"
        const val TS_EVENT = "$TS_NS.action.ACTION_EVENT_NOTIFICATION_CHANGED"
        const val SINK_STATE = "android.bluetooth.a2dp-sink.profile.action.CONNECTION_STATE_CHANGED"
        const val SINK_PLAYING = "android.bluetooth.a2dp-sink.profile.action.PLAYING_STATE_CHANGED"
        const val HFP_STATE = "$HFP_NS.profile.action.CONNECTION_STATE_CHANGED"
        const val HFP_AUDIO = "$HFP_NS.profile.action.AUDIO_STATE_CHANGED"
        const val HFP_CALL = "$HFP_NS.profile.action.AG_CALL_CHANGED"
        const val HFP_EVENT = "$HFP_NS.profile.action.AG_EVENT"
    }
}