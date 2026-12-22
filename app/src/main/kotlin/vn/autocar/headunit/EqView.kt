package vn.autocar.headunit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.roundToInt

/** Các cần gạt EQ và đường cong nối giữa chúng. */
class EqView(c: Context, a: AttributeSet?) : View(c, a) {
    var onChange: ((Int, Float) -> Unit)? = null
    private var centers = DoubleArray(0)
    private var gains = FloatArray(0)
    private var max = 12f
    private var band = -1
    private val d = resources.displayMetrics.density
    private val accent = c.getColor(R.color.accent)
    private val track = Paint(1).apply { color = c.getColor(R.color.raised); strokeWidth = 6 * d; strokeCap = Paint.Cap.ROUND }
    private val curve = Paint(1).apply { color = accent; strokeWidth = 3 * d; style = Paint.Style.STROKE }
    private val knob = Paint(1).apply { color = accent }
    private val label = Paint(1).apply { color = c.getColor(R.color.dim); textSize = 14 * resources.displayMetrics.scaledDensity; textAlign = Paint.Align.CENTER }
    private val path = Path()

    fun show(centers: DoubleArray, gains: FloatArray, max: Float, on: Boolean) {
        this.centers = centers; this.gains = gains; this.max = max
        alpha = if (on) 1f else 0.4f
        invalidate()
    }

    private val top get() = 34 * d
    private val bottom get() = height - 34 * d
    private fun x(i: Int) = width * (i + 0.5f) / centers.size
    private fun y(g: Float) = (top + bottom) / 2 - g / max * (bottom - top) / 2

    override fun onDraw(c: Canvas) {
        if (centers.isEmpty()) return
        path.reset()
        for (i in centers.indices) {
            c.drawLine(x(i), top, x(i), bottom, track)
            if (i == 0) path.moveTo(x(0), y(gains[0]))
            else { val m = (x(i - 1) + x(i)) / 2; path.cubicTo(m, y(gains[i - 1]), m, y(gains[i]), x(i), y(gains[i])) }
        }
        c.drawPath(path, curve)
        for (i in centers.indices) {
            c.drawCircle(x(i), y(gains[i]), 13 * d, knob)
            val hz = centers[i]
            c.drawText(if (hz >= 1000) "${(hz / 100).roundToInt() / 10.0}k".replace(".0k", "k") else "${hz.roundToInt()}", x(i), height - 8 * d, label)
            c.drawText("%+d".format(gains[i].roundToInt()), x(i), 18 * d, label)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (centers.isEmpty()) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { band = (e.x / width * centers.size).toInt().coerceIn(centers.indices); parent.requestDisallowInterceptTouchEvent(true) }
            MotionEvent.ACTION_MOVE -> {}
            else -> { band = -1; return true }
        }
        var g = ((top + bottom) / 2 - e.y) / ((bottom - top) / 2) * max
        if (abs(g) < 0.6f) g = 0f // dễ trả về 0 dB
        onChange?.invoke(band, g.coerceIn(-max, max))
        return true
    }
}
