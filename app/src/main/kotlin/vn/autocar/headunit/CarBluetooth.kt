package vn.autocar.headunit

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo

/** App Bluetooth có sẵn của đầu xe. Nhiều đầu xe chỉ phát nhạc và gọi điện đúng khi app này lo Bluetooth. */
class CarBluetooth(private val context: Context) {
    class App(val label: String, val component: ComponentName, val system: Boolean)

    private val prefs = context.getSharedPreferences("car", Context.MODE_PRIVATE)

    /** Mọi app mở được từ màn hình chính, để người dùng chọn khi không tự nhận ra. */
    fun all(): List<App> {
        val pm = context.packageManager
        return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .filter { it.activityInfo.packageName != context.packageName }
            .map { App(it.loadLabel(pm).toString(), ComponentName(it.activityInfo.packageName, it.activityInfo.name),
                it.activityInfo.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0) }
            .sortedBy { it.label.lowercase() }
    }

    var app: App? = null; private set

    init { attempt("App Bluetooth gốc") { find() } }

    private fun find() {
        val apps = all()
        val saved = prefs.getString("bt_app", null)
        app = apps.firstOrNull { it.component.flattenToString() == saved }
            ?: apps.filter { it.system && it.component.packageName != "com.android.settings" }
                .let { s -> s.firstOrNull { "bluetooth" in it.label.lowercase() } ?: s.firstOrNull { NAME.containsMatchIn(it.component.packageName.lowercase()) || NAME.containsMatchIn(it.label.lowercase()) } }
    }

    fun choose(a: App) { prefs.edit().putString("bt_app", a.component.flattenToString()).apply(); app = a }

    fun open(from: Context): Boolean {
        val a = app ?: return false
        return try {
            from.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(a.component)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
            true
        } catch (e: RuntimeException) { false }
    }

    private companion object { val NAME = Regex("bluetooth|(^|[^a-z])bt([^a-z]|$|phone|music|call)") }
}
