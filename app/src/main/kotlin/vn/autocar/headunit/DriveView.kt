package vn.autocar.headunit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.hypot

/**
 * Cảnh lái xe ở Trang chính: ô tô nhìn từ phía sau trên con đường phối cảnh.
 * Đường uốn theo tuyến thật phía trước, vạch kẻ trôi theo tốc độ GPS. Không có tuyến thì vẽ đường thẳng.
 */
class DriveView(c: Context, a: AttributeSet?) : View(c, a) {
    private var route: Route? = null
    private var guided = false
    private var sides: List<Side> = emptyList()
    private var along = 0.0
    private var speed = 0f
    /** Khoảng cách giữa hai hình; tăng lên để nhường CPU khi có video chạy bên cạnh. */
    var frameMs = 33L
    /** Biển số trên đuôi xe. */
    var plate = ""; set(v) { if (field != v) { field = v; invalidate() } }
    private var fixAt = 0L
    private var travelled = 0.0 // chỉ để vạch kẻ trôi khi không có tuyến
    private var lastFrame = 0L

    private val d = resources.displayMetrics.density
    private val car = c.getDrawable(R.drawable.car_rear)!!
    private val sky = Paint()
    private val ground = Paint()
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val asphalt = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = fill(c.getColor(R.color.road_edge))
    private val dash = fill(c.getColor(R.color.road_dash))
    private val ribbon = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val plateEdge = fill(Color.rgb(0x2A, 0x33, 0x3B))
    private val plateBack = fill(Color.WHITE)
    private val plateText = fill(Color.rgb(0x11, 0x16, 0x1B)).apply { typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD); textAlign = Paint.Align.CENTER }
    private val path = Path()
    private val farHills = Path()
    private val nearHills = Path()
    private val farPaint = fill(c.getColor(R.color.hill_far))
    private val nearPaint = fill(c.getColor(R.color.hill_near))
    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    // Android 6 vẽ đường phức tạp bằng GPU qua ảnh trung gian to bằng cả hình: mặt đường vượt khỏi màn hình sẽ bị bỏ, không vẽ.
    init { setLayerType(LAYER_TYPE_SOFTWARE, null) }

    /** [guided]: đang theo tuyến tới điểm đến nên tô dải xanh. [sides]: các đường khác quanh xe, để thấy ngã ba, ngã tư, vòng xuyến. */
    fun update(route: Route?, along: Double, speed: Float, guided: Boolean = route != null, sides: List<Side> = emptyList()) {
        travelled = shown(travelled)
        this.guided = guided
        this.sides = sides
        this.route = route
        this.along = along
        this.speed = if (speed < 1f) 0f else speed
        fixAt = SystemClock.uptimeMillis()
        invalidate()
    }

    /** GPS chỉ báo mỗi giây một lần; nội suy theo tốc độ để xe chạy mượt giữa hai lần. */
    private fun shown(base: Double) = base + speed * (SystemClock.uptimeMillis() - fixAt).coerceIn(0, 1_500) / 1000.0

    // --- Phép chiếu: máy quay đặt sau và cao hơn xe ---
    private val horizon get() = height * 0.36f
    private val focal get() = (height - horizon) * BACK * 0.93f / CAMERA // gầm xe nằm ngay trên mép dưới
    private fun sx(x: Float, y: Float) = width / 2f + focal * x / (y + BACK)
    private fun sy(y: Float) = horizon + focal * CAMERA / (y + BACK)

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (w == 0 || h == 0) return
        val hz = horizon
        fun vertical(from: Float, to: Float, top: Int, bottom: Int) = LinearGradient(0f, from, 0f, to, context.getColor(top), context.getColor(bottom), Shader.TileMode.CLAMP)
        sky.shader = vertical(0f, hz, R.color.sky_top, R.color.sky_bottom)
        ground.shader = vertical(hz, h.toFloat(), R.color.ground_top, R.color.ground_bottom)
        asphalt.shader = vertical(hz, h.toFloat(), R.color.road_top, R.color.road_bottom)
        ribbon.shader = vertical(hz, h.toFloat(), R.color.ribbon_top, R.color.ribbon_bottom)
        hills(farHills, w, hz, 0.30f, 5, 0.6f)
        hills(nearHills, w, hz, 0.15f, 7, 0.1f)
        glow.shader = RadialGradient(w / 2f, hz, w * 0.5f, context.getColor(R.color.glow), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        shadow.shader = RadialGradient(0f, 0f, 1f, context.getColor(R.color.car_shadow), Color.TRANSPARENT, Shader.TileMode.CLAMP)
    }

    /** Dãy đồi ở chân trời: [count] ngọn cao thấp khác nhau, ngọn cao nhất bằng [tall] phần bầu trời. */
    private fun hills(p: Path, w: Int, hz: Float, tall: Float, count: Int, shift: Float) {
        val step = w.toFloat() / (count - 1)
        p.reset(); p.moveTo(-step, hz)
        for (i in 0..count) {
            val x = (i - shift) * step
            p.quadTo(x, hz - hz * tall * HILLS[(i + count) % HILLS.size] * 2, x + step / 2, hz - hz * tall * 0.25f)
        }
        p.lineTo(w + step, hz); p.close()
    }

    override fun onDraw(c: Canvas) {
        val began = SystemClock.uptimeMillis()
        val w = width.toFloat(); val h = height.toFloat(); val hz = horizon
        c.drawRect(0f, 0f, w, hz, sky)
        c.drawRect(0f, 0f, w, hz, glow)
        c.drawPath(farHills, farPaint)
        c.drawPath(nearHills, nearPaint)
        c.drawRect(0f, hz, w, h, ground)

        val r = route
        val here = shown(along)
        val view = r?.view(here, POINTS, STEP)
        val line = view?.line ?: STRAIGHT
        val phase = if (guided) here else shown(travelled)
        val others = if (view == null) emptyList() else sides.flatMap { s ->
            val p = FloatArray(s.points.size * 2)
            for (i in s.points.indices) view.place(s.points[i], p, i)
            RoadNet.clip(p, -150f, -1.5f, 150f, RoadNet.SIGHT.toFloat()).map { it to s.half }
        }
        c.save()
        c.clipRect(0f, hz, w, h)
        // Mỗi lớp vẽ cho mọi con đường rồi mới tới lớp sau: vạch mép tự mở ra ở chỗ các đường gặp nhau
        for ((inset, paint) in LAYERS) {
            for ((p, half) in others) strip(c, p, -half + inset, half - inset, paint(this))
            strip(c, line, -ROAD + inset, ROAD - inset, paint(this))
        }
        if (guided) strip(c, line, -1.1f, 1.1f, ribbon)
        for (lane in floatArrayOf(-ROAD / 3, ROAD / 3)) dashes(c, line, lane, phase)
        c.restore()

        // Xe đứng yên ở gốc toạ độ, con đường chạy lại phía xe.
        val cw = (focal * CAR_WIDTH / BACK).coerceAtMost(w * 0.42f)
        val ch = cw * 0.8f
        val bottom = sy(0f)
        c.save(); c.translate(w / 2, bottom - ch * 0.03f); c.scale(cw * 0.62f, ch * 0.13f); c.drawCircle(0f, 0f, 1f, shadow); c.restore()
        car.setBounds((w / 2 - cw / 2).toInt(), (bottom - ch).toInt(), (w / 2 + cw / 2).toInt(), bottom.toInt())
        car.draw(c)
        if (plate.isNotEmpty()) plate(c, w / 2, bottom - ch, cw / 150)

        // Khoảng 30 khung/giây là đủ mượt mà vẫn nhẹ cho chip của đầu xe.
        if (speed > 0 && SystemClock.uptimeMillis() - fixAt < 1_500 && isShown)
            postInvalidateDelayed(maxOf(frameMs, SystemClock.uptimeMillis() - began)) // giao lộ phức tạp thì vẽ thưa hơn, chừa sức cho nhạc và chỉ đường
    }

    /** Biển dài kiểu Việt Nam, vẽ trùm lên biển trống trong hình xe. [u]: một đơn vị của hình xe (rộng 150). */
    private fun plate(c: Canvas, x: Float, top: Float, u: Float) {
        val y = top + 84.5f * u; val halfW = 33 * u; val halfH = 8.5f * u; val round = 1.5f * u
        c.drawRoundRect(x - halfW, y - halfH, x + halfW, y + halfH, round, round, plateEdge)
        val b = 0.8f * u
        c.drawRoundRect(x - halfW + b, y - halfH + b, x + halfW - b, y + halfH - b, round, round, plateBack)
        plateText.textSize = 13 * u
        val wide = plateText.measureText(plate)
        if (wide > 60 * u) plateText.textSize *= 60 * u / wide
        c.drawText(plate, x, y - (plateText.ascent() + plateText.descent()) / 2, plateText)
    }

    /** Dải dọc theo đường, từ độ lệch ngang [from] tới [to] (mét). */
    private fun strip(c: Canvas, line: FloatArray, from: Float, to: Float, p: Paint) {
        path.reset()
        val n = line.size / 2
        for (i in 0 until n) point(line, i, from).let { (x, y) -> if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
        for (i in n - 1 downTo 0) point(line, i, to).let { (x, y) -> path.lineTo(x, y) }
        path.close()
        c.drawPath(path, p)
    }

    /** Vạch 4 m, cách 8 m. */
    private fun dashes(c: Canvas, line: FloatArray, lane: Float, phase: Double) {
        val n = line.size / 2
        val shift = ((phase % 12) / STEP).toFloat()
        var i = 12f / STEP - shift - 12f / STEP
        while (i < n - 1) {
            val from = maxOf(i, 0f); val to = i + 4f / STEP
            if (to > from && to < n - 1) {
                path.reset()
                val (x0, y0) = point(line, from, lane - 0.12f); val (x1, y1) = point(line, to, lane - 0.12f)
                val (x2, y2) = point(line, to, lane + 0.12f); val (x3, y3) = point(line, from, lane + 0.12f)
                path.moveTo(x0, y0); path.lineTo(x1, y1); path.lineTo(x2, y2); path.lineTo(x3, y3); path.close()
                c.drawPath(path, dash)
            }
            i += 12f / STEP
        }
    }

    private fun point(line: FloatArray, at: Float, offset: Float): Pair<Float, Float> {
        val i = at.toInt().coerceAtMost(line.size / 2 - 2); val t = at - i
        val a = point(line, i, offset); val b = point(line, i + 1, offset)
        return (a.first + (b.first - a.first) * t) to (a.second + (b.second - a.second) * t)
    }

    private fun point(line: FloatArray, i: Int, offset: Float): Pair<Float, Float> {
        val n = line.size / 2
        val p = maxOf(i - 1, 0); val q = minOf(i + 1, n - 1)
        val dx = line[q * 2] - line[p * 2]; val dy = line[q * 2 + 1] - line[p * 2 + 1]
        val len = hypot(dx, dy).coerceAtLeast(0.01f)
        val x = line[i * 2] + dy / len * offset
        val y = (line[i * 2 + 1] - dx / len * offset).coerceAtLeast(-1.5f) // dưới mép màn hình, không cần chiếu tiếp
        return sx(x, y) to sy(y)
    }

    private companion object {
        /** Lề đường, vạch trắng ở mép, mặt đường: thụt vào bao nhiêu mét và vẽ bằng gì. */
        val LAYERS = listOf<Pair<Float, (DriveView) -> Paint>>(0f to { it.asphalt }, 0.25f to { it.edge }, 0.45f to { it.asphalt })
        val HILLS = floatArrayOf(0.7f, 1f, 0.55f, 0.85f, 0.6f)
        const val CAMERA = 5f // mét, độ cao máy quay
        const val BACK = 9f // mét, máy quay ở sau xe
        const val CAR_WIDTH = 2.5f
        const val ROAD = 5.4f // nửa bề rộng mặt đường
        const val STEP = 3f
        const val POINTS = 90
        /** Bắt đầu sau xe vài mét để mặt đường phủ hết mép dưới. */
        val STRAIGHT = FloatArray(POINTS * 2) { if (it % 2 == 0) 0f else (it / 2 - Route.BEHIND) * STEP }
    }
}