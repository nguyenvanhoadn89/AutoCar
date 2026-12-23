package vn.autocar.headunit

import android.content.Context
import android.os.Build
import android.os.Environment
import com.nhaceq.app.Diag
import com.nhaceq.app.root.RootShell
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Ghi nhật ký hệ thống ra tệp để tìm lỗi trên xe thật. Không gửi đi đâu; người dùng tự chép tệp. */
object Report {
    private val SYSTEM = listOf("dumpsys audio", "dumpsys media.audio_flinger", "dumpsys media.audio_policy", "dumpsys bluetooth_manager",
        "dumpsys media_session", "getprop", "logcat -d -v time -t 8000")

    /** USB và thẻ nhớ trước, rồi Download, cuối cùng là thư mục riêng của app. */
    @Suppress("DEPRECATION")
    fun dirs(c: Context): List<File> = c.getExternalFilesDirs(null).drop(1).filterNotNull() +
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) + listOfNotNull(c.getExternalFilesDir(null))

    /** Chặn luồng gọi. Trả về các tệp đã ghi, tệp dễ lấy nhất (USB, thẻ nhớ) trước. */
    fun write(c: Context, status: String, run: (List<String>) -> String = RootShell::execute): List<File> {
        val root = RootShell.request { run(it) }
        val text = buildString {
            append("AutoCar ${BuildConfig.VERSION_NAME} · ${Build.MODEL} · ${Build.DISPLAY} · root: ${root != null}\n\n$status\n\n")
            Diag.lines().forEach { append(it).append('\n') }
            // Không có root thì Android chỉ cho đọc nhật ký của chính app.
            if (root == null) append("\n===== logcat của app\n").append(try { run(listOf("logcat", "-d", "-v", "time")) } catch (e: IOException) { "$e" })
            else for (s in SYSTEM) append("\n===== $s\n").append(root.run(s))
        }
        val name = "AutoCar-loi-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())}.txt"
        val written = dirs(c).mapNotNull { d -> try { d.mkdirs(); File(d, name).apply { writeText(text) } } catch (e: IOException) { null } }
        if (written.isEmpty()) throw IOException("Không ghi được vào bộ nhớ")
        return written
    }
}
