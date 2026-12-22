package vn.autocar.headunit

enum class DayNight(val label: String, val icon: Int) {
    AUTO("Tự động", R.drawable.ic_auto), DAY("Ban ngày", R.drawable.ic_day), NIGHT("Ban đêm", R.drawable.ic_night);

    /** Chế độ khi bấm nút: đang tự động thì sang chế độ trái với màn hình đang thấy, còn lại thì về tự động. */
    fun next(night: Boolean) = if (this != AUTO) AUTO else if (night) DAY else NIGHT
}

/**
 * Đoán xe đang ở trong hầm: cảm biến ánh sáng báo tối (nếu đầu xe có), hoặc đang chạy thì mất GPS.
 * Thời gian tính bằng mili giây kể từ khi máy khởi động. Kết quả được giữ tới khi có dấu hiệu ra khỏi hầm.
 */
class TunnelDetector {
    private var lastFix = 0L // 0 = chưa có vị trí nào từ khi bật GPS
    private var fixesSince = 0L
    private var speed = 0f
    private var gpsLost = false

    private var seenBright = false
    private var dark = false
    private var lightChange = 0L // lúc bắt đầu thấy khác với [dark], 0 = không khác

    /** GPS vừa được bật lại: khoảng trống trước đó không phải do hầm. */
    fun restart() { lastFix = 0 }

    fun onFix(now: Long, speed: Float) {
        if (lastFix == 0L || now - lastFix > LOST) fixesSince = now
        lastFix = now; this.speed = speed
        if (now - fixesSince >= HOLD) gpsLost = false
    }

    fun onLight(now: Long, lux: Float) {
        if (lux >= BRIGHT) seenBright = true
        // Có đầu xe báo cảm biến luôn bằng 0, nên chỉ tin "tối" khi đã từng thấy sáng.
        val changed = if (dark) lux >= BRIGHT else seenBright && lux <= DARK
        if (!changed) lightChange = 0 else if (lightChange == 0L) lightChange = now
    }

    fun inside(now: Long): Boolean {
        if (lightChange != 0L && now - lightChange >= HOLD) { dark = !dark; lightChange = 0 }
        if (lastFix != 0L && now - lastFix > LOST && speed >= 5f) gpsLost = true
        return dark || gpsLost
    }

    private companion object {
        const val LOST = 4_000L
        const val HOLD = 2_000L // bóng cầu vượt, cây lớn không làm màn hình nhấp nháy
        const val DARK = 40f // lux
        const val BRIGHT = 150f
    }
}