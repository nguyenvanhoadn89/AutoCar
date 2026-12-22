package vn.autocar.headunit

import android.content.SharedPreferences
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer

/**
 * EQ trên đầu xe, gắn vào session 0 (đầu ra chung) nên tác động lên mọi âm thanh đi qua
 * AudioFlinger, gồm nhạc Bluetooth của điện thoại nếu đầu xe giải mã A2DP bằng Android.
 */
class EqEngine(private val prefs: SharedPreferences) {
    private var eq: Equalizer? = null
    private var bassFx: BassBoost? = null
    private var virtFx: Virtualizer? = null
    var error: String? = null; private set
    var centers = DoubleArray(0); private set
    var gains = FloatArray(0); private set
    var maxGain = 12f; private set

    var enabled = prefs.getBoolean("eq_on", true)
        set(v) { field = v; prefs.edit().putBoolean("eq_on", v).apply(); apply() }
    var preset = prefs.getString("eq_preset", "flat") ?: "flat"; private set
    var bass = prefs.getInt("eq_bass", 0)
        set(v) { field = v; prefs.edit().putInt("eq_bass", v).apply(); apply() }
    var surround = prefs.getInt("eq_surround", 0)
        set(v) { field = v; prefs.edit().putInt("eq_surround", v).apply(); apply() }

    fun attach() {
        if (eq != null) return
        try {
            val e = Equalizer(PRIORITY, 0)
            eq = e
            centers = DoubleArray(e.numberOfBands.toInt()) { e.getCenterFreq(it.toShort()) / 1000.0 }
            maxGain = minOf(e.bandLevelRange[1].toInt(), -e.bandLevelRange[0]) / 100f
            gains = FloatArray(centers.size)
            loadGains()
        } catch (e: RuntimeException) { error = "Đầu xe không hỗ trợ EQ toàn hệ thống (${e.message})"; return }
        // Bass và âm vòm là tuỳ chọn: thiếu chúng thì EQ vẫn chạy.
        bassFx = try { BassBoost(PRIORITY, 0) } catch (e: RuntimeException) { null }
        virtFx = try { Virtualizer(PRIORITY, 0) } catch (e: RuntimeException) { null }
        apply()
    }

    val hasBass get() = bassFx != null
    val hasSurround get() = virtFx != null
    val active: Boolean get() = try { eq?.enabled == true && eq?.hasControl() == true } catch (e: RuntimeException) { false }

    fun select(id: String) {
        preset = id
        prefs.edit().putString("eq_preset", id).apply()
        loadGains(); apply()
    }

    fun setGain(band: Int, db: Float) {
        gains[band] = db.coerceIn(-maxGain, maxGain)
        preset = EqPreset.CUSTOM
        prefs.edit().putString("eq_preset", preset).putString("eq_custom", gains.joinToString(",")).apply()
        apply()
    }

    private fun loadGains() {
        val p = EqPreset.byId(preset)
        if (p != null) { for (i in gains.indices) gains[i] = p.gainAt(centers[i]).coerceIn(-maxGain, maxGain); return }
        val saved = prefs.getString("eq_custom", null)?.split(",")?.mapNotNull { it.toFloatOrNull() } ?: return
        if (saved.size == gains.size) for (i in gains.indices) gains[i] = saved[i].coerceIn(-maxGain, maxGain)
    }

    private fun apply() {
        try {
            eq?.let { e ->
                gains.forEachIndexed { i, g -> e.setBandLevel(i.toShort(), (g * 100).toInt().toShort()) }
                e.enabled = enabled
            }
            bassFx?.let { it.setStrength(bass.toShort()); it.enabled = enabled && bass > 0 }
            virtFx?.let { it.setStrength(surround.toShort()); it.enabled = enabled && surround > 0 }
            error = null
        } catch (e: RuntimeException) { error = "Một ứng dụng khác đang giữ quyền điều khiển EQ" }
    }

    private companion object { const val PRIORITY = 1000 }
}