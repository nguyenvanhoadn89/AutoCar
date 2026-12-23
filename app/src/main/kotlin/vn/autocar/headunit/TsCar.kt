package vn.autocar.headunit

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.nhaceq.app.Diag

/**
 * Đầu xe TS (com.ts.MainUI, app "bluetouch"). Cứ 3 giây dịch vụ của hãng lại dừng nhạc điện thoại nếu đầu xe không ở chế độ
 * nhạc Bluetooth. Hãng nhận lệnh [ACQUIRE] từ app khác để vào chế độ này mà không cần mở màn hình của họ.
 * Khi app khác (YouTube, radio) giành quyền phát, hãng tự rời chế độ và dừng nhạc điện thoại.
 */
object TsCar {
    const val PACKAGE = "com.ts.MainUI"
    const val ACQUIRE = "net.easyconn.a2dp.acquire"

    const val VOLUME_UP = "forfan.intent.action.VOLUMEUP"
    const val VOLUME_DOWN = "forfan.intent.action.VOLUMEDN"

    /** Như núm âm lượng trên mặt máy: đang gọi thì chỉnh mức riêng của cuộc gọi, không đụng mức nhạc. Hãng tự hiện thanh âm lượng. */
    fun volume(c: Context, up: Boolean) = c.sendBroadcast(Intent(if (up) VOLUME_UP else VOLUME_DOWN).setPackage(PACKAGE))

    fun installed(c: Context) = try { c.packageManager.getPackageInfo(PACKAGE, 0); true } catch (e: PackageManager.NameNotFoundException) { false }

    fun playBluetooth(c: Context) {
        c.sendBroadcast(Intent(ACQUIRE).setPackage(PACKAGE))
        Diag.note("báo đầu xe chuyển sang nhạc Bluetooth")
    }
}
