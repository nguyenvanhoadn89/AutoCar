package vn.autocar.headunit

import android.content.Context
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import com.nhaceq.app.eq.EqConfig
import com.nhaceq.app.eq.EqStore
import kotlin.math.roundToInt

/**
 * Bộ EQ chung của app. Cấu hình nằm ở [EqStore]; trình phát trong app (YouTube, ổ đĩa) tự xử lý theo nó.
 * Lớp này áp cùng cấu hình lên session 0 (đầu ra chung) cho âm thanh còn lại, gồm nhạc Bluetooth
 * của điện thoại nếu đầu xe giải mã A2DP bằng Android.
 */
class EqEngine(private val context: Context, private val allowed: () -> Boolean) {
    private val store by lazy { EqStore.get(context) }
    private var eq: Equalizer? = null
    private var bassFx: BassBoost? = null
    private var virtFx: Virtualizer? = null
    var error: String? = null; private set
    private var centers = DoubleArray(0)
    private var maxGain = 12f
    val bandCount get() = centers.size

    var config: EqConfig
        get() = store.config()
        set(v) { store.update(v); apply() }

    /** Trình phát trong app đang phát và đã tự chỉnh âm: tắt EQ hệ thống để không bị chỉnh hai lần. */
    var playerActive = false
        set(v) { if (field != v) { field = v; apply() } }
    /** EQ phẳng thì không chỉnh gì, nên cũng không gắn hiệu ứng: ở một số đầu xe chỉ gắn thôi đã làm nhạc Bluetooth bị ù. */
    val flat get() = config.run { gains().all { it == 0f } && preamp == 0f && bass == 0f && treble == 0f && width == 0f }
    private val wanted get() = allowed() && config.enabled && !playerActive && !flat

    private fun attach() {
        if (eq != null) return
        try {
            val e = Equalizer(PRIORITY, 0)
            eq = e
            centers = DoubleArray(e.numberOfBands.toInt()) { e.getCenterFreq(it.toShort()) / 1000.0 }
            maxGain = minOf(e.bandLevelRange[1].toInt(), -e.bandLevelRange[0]) / 100f
        } catch (e: RuntimeException) { error = "Đầu xe không hỗ trợ EQ toàn hệ thống (${e.message})"; return }
        // Bass và âm vòm là tuỳ chọn: thiếu chúng thì EQ vẫn chạy.
        bassFx = try { BassBoost(PRIORITY, 0) } catch (e: RuntimeException) { null }
        virtFx = try { Virtualizer(PRIORITY, 0) } catch (e: RuntimeException) { null }
        send()
    }

    private fun release() {
        for (fx in listOf(eq, bassFx, virtFx)) try { fx?.release() } catch (e: RuntimeException) {}
        eq = null; bassFx = null; virtFx = null
    }

    /** Gọi khi có tiếng bắt đầu phát: hệ thống âm thanh có thể đã khởi động lại hoặc app khác vừa giành EQ. */
    fun refresh() = apply()

    val active: Boolean get() = try { eq?.enabled == true && eq?.hasControl() == true } catch (e: RuntimeException) { false }

    private fun apply() {
        if (!wanted) { release(); error = null; return }
        if (eq != null && send() && active) return
        release(); attach() // hiệu ứng cũ đã chết hoặc mất quyền: tạo lại
        if (eq != null && error == null && !active) error = BUSY
    }

    private fun send(): Boolean {
        val c = config
        return try {
            eq?.let { e ->
                centers.forEachIndexed { i, hz ->
                    e.setBandLevel(i.toShort(), (EqCurve.gainAt(c, hz, bassFx == null).coerceIn(-maxGain, maxGain) * 100).toInt().toShort())
                }
                e.enabled = wanted
            }
            // Lỗi ở bass hoặc âm vòm không được làm hỏng EQ chính.
            try { bassFx?.let { it.setStrength((c.bass / EqConfig.MAX_GAIN * 1000).roundToInt().toShort()); it.enabled = wanted && c.bass > 0 } } catch (e: RuntimeException) {}
            try { virtFx?.let { it.setStrength((c.width * 1000).roundToInt().toShort()); it.enabled = wanted && c.width > 0 } } catch (e: RuntimeException) {}
            error = null
            true
        } catch (e: RuntimeException) { error = BUSY; false }
    }

    private companion object {
        const val PRIORITY = Int.MAX_VALUE // giành quyền trước các app EQ khác
        const val BUSY = "Một ứng dụng khác đang giữ quyền điều khiển EQ"
    }
}

/** Nhạc của điện thoại có đi qua EQ này không. */
enum class EqPath(val text: String) {
    PHONE("✓ Nhạc từ điện thoại đang đi qua EQ này"),
    SOUND("✓ Có âm thanh đang đi qua EQ này"),
    BYPASS("✗ Điện thoại đang phát nhưng âm thanh đi thẳng qua chip của đầu xe, không qua Android nên EQ này không chỉnh được. Hãy dùng EQ gốc của xe."),
    SILENT("Dùng chung cho nhạc điện thoại, YouTube và ổ đĩa. Chưa thấy nhạc điện thoại đi qua Android; nếu điện thoại đang phát mà vẫn hiện dòng này thì hãy dùng EQ gốc của xe.");

    companion object {
        /** [phonePlaying]: Bluetooth của Android báo điện thoại đang phát; [soundActive]: Android đang phát tiếng nhạc. */
        fun of(phonePlaying: Boolean, soundActive: Boolean) =
            if (soundActive) { if (phonePlaying) PHONE else SOUND } else if (phonePlaying) BYPASS else SILENT
    }
}
