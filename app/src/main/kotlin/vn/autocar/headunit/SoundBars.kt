package vn.autocar.headunit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.media.audiofx.Visualizer
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import com.nhaceq.app.Diag
import com.nhaceq.app.eq.Spectrum
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/** Cột nhạc nhảy theo tiếng, kiểu đèn trên dàn âm thanh ô tô: cột lên nhanh, rơi chậm, có vạch đỉnh. */
class BarsView(c: Context, a: AttributeSet?) : View(c, a) {
    /** Độ cao cần tới của từng cột (0..1); null là im lặng. */
    var source: () -> FloatArray? = { null }
    var playing = false; set(v) { if (field != v) { field = v; last = 0; invalidate() } }
    val level = FloatArray(Spectrum.BARS)
    private val peak = FloatArray(Spectrum.BARS)
    private var last = 0L
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c.getColor(R.color.accent) }
    private val cap = Paint().apply { color = c.getColor(R.color.text) }
    private val gap = Paint().apply { color = c.getColor(R.color.raised) }

    /** Trả về true nếu còn cột đang chuyển động. */
    fun step(ms: Long): Boolean {
        val want = if (playing) source() else null
        var moving = false
        for (i in level.indices) {
            val to = want?.get(i) ?: 0f
            level[i] = if (to > level[i]) level[i] + (to - level[i]) * 0.7f else maxOf(to, level[i] - ms * 0.0022f)
            peak[i] = maxOf(level[i], peak[i] - ms * 0.0006f)
            if (peak[i] > 0.001f) moving = true
        }
        return moving
    }

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis()
        val moving = step(if (last == 0L) FRAME else (now - last).coerceIn(0, 200))
        last = now
        val left = width * 0.08f; val w = width - 2 * left
        val top = height * 0.12f; val h = height - 2 * top
        val slot = w / level.size; val thick = slot * 0.68f
        val row = h / ROWS
        for (i in level.indices) {
            val x = left + slot * i + (slot - thick) / 2
            // Lúc im vẫn còn một nấc để thấy đây là cột nhạc
            c.drawRect(x, top + h - maxOf(row, h * level[i]), x + thick, top + h, bar)
        }
        for (n in 1 until ROWS) (top + row * n).let { y -> c.drawRect(left, y - row * 0.14f, left + w, y + row * 0.14f, gap) }
        for (i in peak.indices) if (peak[i] > 1.2f / ROWS) {
            val x = left + slot * i + (slot - thick) / 2; val y = top + h * (1 - peak[i])
            c.drawRect(x, y - row * 0.12f, x + thick, y + row * 0.12f, cap)
        }
        if ((playing || moving) && isShown) postInvalidateDelayed(FRAME)
    }

    private companion object { const val FRAME = 40L; const val ROWS = 14 }
}

/**
 * Tiếng cho cột nhạc. Bài trong ổ đĩa: lấy từ trình phát. Nhạc điện thoại: mặc định chỉ mô phỏng, vì đo tiếng thật phải gắn
 * vào đầu ra chung của Android, chỗ từng bị nghi làm nhạc Bluetooth ù rồi dừng; người dùng tự bật trong Cài đặt.
 */
class SoundLevels {
    private var visualizer: Visualizer? = null
    private var failed = false
    private val spectrum = Spectrum()
    private val wave = ByteArray(Spectrum.SIZE)
    private val mono = FloatArray(Spectrum.SIZE)
    private var heardAt = 0L
    private var local = false

    /** [real]: được phép đo tiếng thật của điện thoại. */
    fun update(playing: Boolean, local: Boolean, real: Boolean) {
        this.local = local
        Spectrum.active = playing && local
        if (playing && !local && real) attach() else { detach(); failed = false }
    }

    fun read(): FloatArray? = if (local) Spectrum.heard(System.nanoTime() / 1_000_000) else measured() ?: simulate(SystemClock.uptimeMillis())

    /** Đang nhảy theo tiếng thật của điện thoại, không phải mô phỏng. */
    val measuring get() = visualizer != null && SystemClock.uptimeMillis() - heardAt < SILENT_MS

    private fun attach() {
        if (visualizer != null || failed) return
        try {
            visualizer = Visualizer(0).apply { captureSize = Spectrum.SIZE; enabled = true }
            Diag.note("cột nhạc: đo tiếng thật")
        } catch (e: RuntimeException) { failed = true; detach(); Diag.note("cột nhạc: không đo được tiếng", e) }
    }

    private fun detach() {
        val v = visualizer ?: return
        visualizer = null; heardAt = 0
        try { v.enabled = false; v.release() } catch (e: RuntimeException) {}
    }

    /** null khi không đo được hoặc im lặng: đầu xe giải mã Bluetooth bằng chip riêng thì Android không nghe thấy gì. */
    private fun measured(): FloatArray? {
        val v = visualizer ?: return null
        try {
            if (v.getWaveForm(wave) != Visualizer.SUCCESS) return null
            var loud = false
            for (i in wave.indices) { mono[i] = ((wave[i].toInt() and 0xFF) - 128) / 128f; if (abs(mono[i]) > 0.02f) loud = true }
            if (loud) heardAt = SystemClock.uptimeMillis()
            return if (measuring) spectrum.levels(mono, v.samplingRate / 1000) else null
        } catch (e: RuntimeException) { failed = true; detach(); return null }
    }

    companion object {
        private const val SILENT_MS = 2_000L
        private const val BEAT = 545.0 // khoảng 110 nhịp một phút

        /** Nhịp trống đều cho cột trầm, các cột khác dao động lệch nhau. */
        fun simulate(ms: Long) = FloatArray(Spectrum.BARS) { i ->
            val kick = exp(-(ms % BEAT) / 130.0) * (1 - i / 8.0).coerceAtLeast(0.0)
            val snare = exp(-((ms + BEAT) % (2 * BEAT)) / 160.0) * (1 - abs(i - 10) / 6.0).coerceAtLeast(0.0)
            val t = ms / 1000.0
            val wave = 0.34 + 0.13 * sin(t * (3.1 + i * 0.37) + i * 1.7) + 0.11 * sin(t * (5.3 + i * 0.21) + i * 2.9)
            (wave + 0.5 * kick + 0.35 * snare).coerceIn(0.0, 1.0).toFloat()
        }
    }
}
