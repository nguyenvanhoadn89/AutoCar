package vn.autocar.headunit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.nhaceq.app.eq.EqConfig
import java.util.Locale
import kotlin.math.roundToInt

/** Mười cần gạt EQ và đường cong nối giữa chúng. */
class EqView(c: Context, a: AttributeSet?) : View(c, a) {
    var onChange: ((FloatArray) -> Unit)? = null
    private var gains = FloatArray(EqConfig.BANDS)
    private var band = -1
    private val d = resources.displayMetrics.density
    private val accent = c.getColor(R.color.accent)
    private val dim = c.getColor(R.color.dim)
    private val track = Paint(1).apply { color = c.getColor(R.color.raised); strokeWidth = 6 * d; strokeCap = Paint.Cap.ROUND }
    private val zero = Paint(1).apply { color = c.getColor(R.color.line); strokeWidth = d }
    private val curve = Paint(1).apply { color = accent; strokeWidth = 3 * d; style = Paint.Style.STROKE }
    private val area = Paint(1)
    private val knob = Paint(1).apply { color = accent }
    private val hole = Paint(1).apply { color = c.getColor(R.color.surface) }
    private val label = Paint(1).apply { textSize = 13 * resources.displayMetrics.density; textAlign = Paint.Align.CENTER }
    private val path = Path()

    fun show(gains: FloatArray, on: Boolean) {
        this.gains = gains
        alpha = if (on) 1f else 0.4f
        invalidate()
    }

    private val top get() = 34 * d
    private val bottom get() = height - 34 * d
    private fun x(i: Int) = width * (i + 0.5f) / gains.size
    private fun y(g: Float) = (top + bottom) / 2 - g / MAX * (bottom - top) / 2

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val soft = Color.argb(70, Color.red(accent), Color.green(accent), Color.blue(accent))
        area.shader = LinearGradient(0f, top, 0f, bottom, soft, soft and 0xFFFFFF, Shader.TileMode.CLAMP)
    }

    override fun onDraw(c: Canvas) {
        c.drawLine(0f, y(0f), width.toFloat(), y(0f), zero)
        for (i in gains.indices) c.drawLine(x(i), top, x(i), bottom, track)
        path.reset()
        path.moveTo(x(0), y(gains[0]))
        for (i in 1 until gains.size) { val m = (x(i - 1) + x(i)) / 2; path.cubicTo(m, y(gains[i - 1]), m, y(gains[i]), x(i), y(gains[i])) }
        c.drawPath(path, curve)
        path.lineTo(x(gains.size - 1), bottom); path.lineTo(x(0), bottom); path.close()
        c.drawPath(path, area)
        for (i in gains.indices) {
            val r = (if (i == band) 15 else 12) * d
            c.drawCircle(x(i), y(gains[i]), r, knob)
            c.drawCircle(x(i), y(gains[i]), r * 0.42f, hole)
            val hz = EqConfig.FREQUENCIES[i]
            label.color = if (i == band) accent else dim
            c.drawText(if (hz >= 1000) "${hz / 1000}k" else "$hz", x(i), height - 8 * d, label)
            c.drawText(db(gains[i]), x(i), 18 * d, label)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { band = (e.x / width * gains.size).toInt().coerceIn(gains.indices); parent.requestDisallowInterceptTouchEvent(true) }
            MotionEvent.ACTION_MOVE -> {}
            else -> { band = -1; invalidate(); return true }
        }
        val g = ((top + bottom) / 2 - e.y) / ((bottom - top) / 2) * MAX
        val changed = gains.copyOf().also { it[band] = ((g * 2).roundToInt() / 2f).coerceIn(-MAX, MAX) }
        gains = changed; invalidate()
        onChange?.invoke(changed)
        return true
    }

    companion object {
        private const val MAX = EqConfig.MAX_GAIN
        /** +3, -1.5, 0 */
        fun db(g: Float) = if (g == 0f) "0" else if (g % 1f == 0f) "%+d".format(g.toInt()) else "%+.1f".format(Locale.ROOT, g)
    }
}
