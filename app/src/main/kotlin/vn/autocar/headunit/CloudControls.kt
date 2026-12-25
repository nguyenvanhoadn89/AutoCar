package vn.autocar.headunit

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable

/**
 * Viền nối ba nút lùi / phát / sau ở Trang chính: chỉ một nét line, không tô nền. Nét ôm hai nút
 * lùi và sau rồi nối nhau bằng một thanh chạy phía sau nút phát; nút phát (tròn to, màu nhấn) đè lên
 * trên nên nét không vòng quanh nó.
 */
class CloudControls(context: Context) : Drawable() {
    private val res = context.resources
    private val side = res.getDimension(R.dimen.control) / 2f       // bán kính nút lùi/sau
    private val mid = res.getDimension(R.dimen.control_play) / 2f    // bán kính nút phát
    private val gap = res.getDimension(R.dimen.control_gap)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = res.getColor(R.color.line, null); strokeWidth = res.displayMetrics.density * 1.5f
    }
    private val outline = Path()

    override fun onBoundsChange(b: Rect) = build()

    private fun build() {
        val b = bounds
        if (b.isEmpty) return
        val cy = b.exactCenterY()
        val contentW = side * 4 + mid * 2 + gap * 2
        val startX = b.exactCenterX() - contentW / 2f
        val prevX = startX + side
        val nextX = startX + contentW - side
        val bar = side * 0.6f
        val union = Path()
        fun add(p: Path) { union.op(p, Path.Op.UNION) }
        add(Path().apply { addCircle(prevX, cy, side, Path.Direction.CW) })
        add(Path().apply { addRect(RectF(prevX, cy - bar, nextX, cy + bar), Path.Direction.CW) }) // thanh nối chạy sau nút phát
        add(Path().apply { addCircle(nextX, cy, side, Path.Direction.CW) })
        outline.set(union)
    }

    override fun draw(canvas: Canvas) {
        canvas.drawPath(outline, stroke)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}