package vn.autocar.headunit

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import com.nhaceq.app.Diag
import java.io.IOException
import kotlin.math.log10
import kotlin.math.sqrt

/** Thu vài giây từ mic của xe rồi phát lại. Bản thu chỉ nằm trong bộ nhớ, xong là bỏ. */
class MicTest(private val audio: Audio = SystemAudio, private val seconds: Int = 5, private val show: (State) -> Unit) {
    /** [level] 0..100. [done] khi đã xong hẳn. */
    class State(val text: String, val level: Int, val done: Boolean = false)

    interface Audio {
        /** Gọi [onBlock] cho mỗi 0,1 giây thu được, tới khi nó trả về false. */
        fun record(onBlock: (ShortArray) -> Boolean)
        fun play(sound: List<ShortArray>, go: () -> Boolean)
    }

    @Volatile private var running = false
    private val main = Handler(Looper.getMainLooper())

    fun start() {
        if (running) return
        running = true
        Thread({ run() }, "MicTest").start()
    }

    fun stop() { running = false }

    private fun post(s: State) { main.post { show(s) } }

    private fun run() {
        val end = try {
            val sound = ArrayList<ShortArray>()
            audio.record { block ->
                sound += block
                post(State("Hãy nói vào mic… còn ${seconds - sound.size / 10} giây", percent(loudness(block))))
                running && sound.size < seconds * 10
            }
            // Bỏ phần đầu vì nhiều máy có tiếng "bụp" khi mở mic.
            val loudest = sound.drop(3).maxOfOrNull(::loudness) ?: 0.0
            val result = verdict(loudest)
            Diag.note("thử mic: mức to nhất ${loudest.toInt()}/32767")
            if (running && loudest >= SILENT) { post(State("Đang phát lại…", percent(loudest))); audio.play(sound) { running } }
            State(result, percent(loudest), true)
        } catch (e: IOException) { State("Không mở được mic: ${e.message}", 0, true) }
        catch (e: RuntimeException) { State("Không mở được mic: ${e.message}", 0, true) }
        running = false
        post(end)
    }

    @SuppressLint("MissingPermission") // MainActivity xin quyền trước khi gọi
    private object SystemAudio : Audio {
        private const val RATE = 16_000
        override fun record(onBlock: (ShortArray) -> Boolean) {
            val size = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (size <= 0) throw IOException("đầu xe không hỗ trợ")
            val r = AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(size, RATE / 5 * 2))
            try {
                if (r.state != AudioRecord.STATE_INITIALIZED) throw IOException("app khác đang dùng mic")
                r.startRecording()
                var more = true
                while (more) {
                    val block = ShortArray(RATE / 10)
                    var n = 0
                    while (n < block.size) {
                        val got = r.read(block, n, block.size - n)
                        if (got <= 0) throw IOException("mic không trả dữ liệu ($got)")
                        n += got
                    }
                    more = onBlock(block)
                }
                r.stop()
            } finally { r.release() }
        }

        override fun play(sound: List<ShortArray>, go: () -> Boolean) {
            val size = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            @Suppress("DEPRECATION")
            val t = AudioTrack(AudioManager.STREAM_MUSIC, RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(size, RATE / 5 * 2), AudioTrack.MODE_STREAM)
            try {
                if (t.state != AudioTrack.STATE_INITIALIZED) throw IOException("không phát lại được")
                t.play()
                for (b in sound) { if (!go()) return; t.write(b, 0, b.size) }
                t.stop() // phát nốt phần còn trong bộ đệm
                Thread.sleep(300)
            } finally { t.release() }
        }
    }

    companion object {
        const val SILENT = 30.0
        const val WEAK = 600.0

        fun loudness(b: ShortArray): Double {
            if (b.isEmpty()) return 0.0
            val mean = b.sumOf { it.toDouble() } / b.size
            return sqrt(b.sumOf { (it - mean) * (it - mean) } / b.size)
        }

        /** Tai nghe theo thang log: -70 dB trở xuống là 0, to nhất là 100. */
        fun percent(loudness: Double) = if (loudness <= 0) 0 else ((20 * log10(loudness / 32767) + 70) / 70 * 100).toInt().coerceIn(0, 100)

        fun verdict(loudness: Double) = when {
            loudness < SILENT -> "✗ Không thu được tiếng. Mic có thể hỏng, lỏng dây hoặc bị tắt."
            loudness < WEAK -> "! Mic có thu nhưng nhỏ. Hãy nói gần lỗ MIC hơn hoặc tăng mức mic."
            else -> "✓ Mic của xe thu tốt."
        }
    }
}
