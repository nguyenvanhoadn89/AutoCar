package vn.autocar.headunit

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.util.Log
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.nhaceq.app.Diag
import kotlin.system.exitProcess

/**
 * Chạy một việc phụ thuộc phần cứng hoặc firmware của đầu xe; hỏng thì bỏ qua tính năng đó, không làm sập app.
 * Bắt cả [LinkageError] vì firmware có thể thiếu lớp, hàm hoặc không nạp được thư viện gốc.
 */
fun attempt(what: String, run: () -> Unit) {
    try { run() } catch (e: Exception) { Log.e("AutoCar", what, e) } catch (e: LinkageError) { Log.e("AutoCar", what, e) }
}

/** Khi app lỗi: hiện chi tiết để người dùng chụp lại, thay cho hộp thoại "đã dừng" không có thông tin. */
object Crash {
    const val EXTRA = "report"

    fun install(c: Context) = Thread.setDefaultUncaughtExceptionHandler { _, e ->
        Log.e("AutoCar", "Lỗi không xử lý", e)
        try {
            val report = report(e)
            Diag.note("app lỗi", e)
            c.startActivity(Intent(c, CrashActivity::class.java).putExtra(EXTRA, report)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        } finally { Process.killProcess(Process.myPid()); exitProcess(10) }
    }

    fun report(e: Throwable) = "AutoCar ${BuildConfig.VERSION_NAME} · ${Build.MANUFACTURER} ${Build.MODEL} · ${Build.HARDWARE} · " +
        "${Build.DISPLAY} · Android ${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT}) · ${Build.SUPPORTED_ABIS.joinToString()}\n\n" +
        // Nguyên nhân gốc lên đầu để chụp một màn hình là đủ.
        generateSequence(e) { it.cause }.take(10).toList().asReversed().mapIndexed { i, x ->
            "$x\n" + x.stackTrace.take(14).joinToString("\n") { "  $it" } +
                // Chuyện xảy ra ngay trước đó thường mới là nguyên nhân thật.
                if (i == 0) Diag.lines().takeLast(6).joinToString("") { "\n· $it" } else ""
        }.joinToString("\n\n").take(8_000)
}

/** Chạy ở tiến trình riêng và không dùng theme, layout hay [Core] của app, để vẫn mở được khi chính chúng bị lỗi. */
class CrashActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (12 * resources.displayMetrics.density).toInt()
        fun button(label: String, run: () -> Unit) = Button(this).apply { text = label; setOnClickListener { run() } }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(TextView(context).apply { text = "AutoCar gặp lỗi. Hãy chụp màn hình này gửi cho người phát triển."; textSize = 18f })
            addView(LinearLayout(context).apply {
                addView(button("Mở lại app") { startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); finish() })
                addView(button("Đóng") { finish() })
            })
            addView(ScrollView(context).apply { addView(TextView(context).apply { text = intent.getStringExtra(Crash.EXTRA); textSize = 13f; setTextIsSelectable(true) }) })
        })
    }
}