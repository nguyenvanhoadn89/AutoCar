package vn.autocar.headunit

import com.nhaceq.app.eq.EqConfig
import kotlin.math.ln

/** Quy cấu hình EQ 10 băng về độ lợi tại một tần số bất kỳ, vì EQ của đầu xe có thể chỉ có 5 hay 6 băng tần. */
object EqCurve {
    /** dB tại [hz]. [bassInBands]: đầu xe không có hiệu ứng bass riêng nên cộng bass vào các băng trầm. */
    fun gainAt(c: EqConfig, hz: Double, bassInBands: Boolean): Float =
        band(c, hz) + c.preamp + c.treble * ramp(hz, 3_000.0, 8_000.0) + if (bassInBands) c.bass * (1 - ramp(hz, 80.0, 300.0)) else 0f

    /** Nội suy giữa hai băng gần nhất theo thang log. */
    private fun band(c: EqConfig, hz: Double): Float {
        val f = EqConfig.FREQUENCIES
        val i = f.indexOfFirst { it >= hz }
        if (i == 0) return c.gain(0)
        if (i < 0) return c.gain(f.size - 1)
        val t = ramp(hz, f[i - 1].toDouble(), f[i].toDouble())
        return c.gain(i - 1) + t * (c.gain(i) - c.gain(i - 1))
    }

    private fun ramp(hz: Double, from: Double, to: Double) = (ln(hz / from) / ln(to / from)).coerceIn(0.0, 1.0).toFloat()
}
