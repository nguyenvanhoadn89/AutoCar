package vn.autocar.headunit

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import android.widget.Toast
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Một bản phát hành trên GitHub có kèm tệp APK. [sha256] rỗng nếu GitHub không cung cấp. */
class Release(val version: String, val notes: String, val url: String, val size: Long, val sha256: String) {
    companion object {
        /** null nếu bản phát hành không kèm APK. */
        fun parse(json: String): Release? {
            val o = JSONObject(json)
            val assets = o.getJSONArray("assets")
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }.firstOrNull { it.getString("name").endsWith(".apk") } ?: return null
            val digest = if (apk.isNull("digest")) "" else apk.optString("digest")
            return Release(o.getString("tag_name").removePrefix("v"), if (o.isNull("body")) "" else o.optString("body").trim(),
                apk.getString("browser_download_url"), apk.getLong("size"), if (digest.startsWith("sha256:")) digest.substring(7) else "")
        }

        /** So từng số một: 1.10 mới hơn 1.9. */
        fun isNewer(version: String, current: String): Boolean {
            fun parts(s: String) = s.split(".").map { p -> p.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
            val a = parts(version); val b = parts(current)
            for (i in 0 until maxOf(a.size, b.size)) (a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }).let { if (it != 0) return it > 0 }
            return false
        }
    }
}

/** Tìm, tải và cài bản mới từ GitHub Releases. Mọi hàm đều chặn, không gọi trên luồng giao diện. */
class Updater(private val context: Context, private val http: OkHttpClient) {
    /** Bản mới hơn bản đang chạy, null nếu không có. */
    fun check(): Release? {
        val request = Request.Builder().url("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest")
            .header("Accept", "application/vnd.github+json").build()
        http.newCall(request).execute().use {
            if (it.code == 404) return null // chưa phát hành bản nào
            if (!it.isSuccessful) throw IOException("GitHub trả về HTTP ${it.code}")
            return try { Release.parse(it.body!!.string())?.takeIf { r -> Release.isNewer(r.version, BuildConfig.VERSION_NAME) } }
            catch (e: JSONException) { throw IOException(e) }
        }
    }

    /** Tải APK về bộ nhớ đệm và đối chiếu SHA-256. Ngắt luồng để huỷ. */
    fun download(release: Release, progress: (Int) -> Unit): File {
        val apk = File(context.cacheDir, "update.apk")
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        http.newCall(Request.Builder().url(release.url).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("GitHub trả về HTTP ${response.code}")
            val input = response.body!!.byteStream()
            apk.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
                    out.write(buffer, 0, n); digest.update(buffer, 0, n); total += n
                    progress((total * 100 / maxOf(1, release.size)).toInt().coerceAtMost(100))
                }
            }
        }
        val hex = digest.digest().joinToString("") { "%02x".format(it) }
        if (total != release.size || release.sha256.isNotEmpty() && !release.sha256.equals(hex, ignoreCase = true)) {
            apk.delete()
            throw IOException("Tệp cập nhật bị hỏng")
        }
        return apk
    }

    /** Báo lỗi sớm nếu APK không phải bản mới của chính app này. Hệ thống vẫn kiểm tra lại khi cài. */
    @Suppress("DEPRECATION")
    fun verify(apk: File) {
        val pm = context.packageManager
        val update = pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNATURES)
        val current = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
        if (update == null || update.packageName != current.packageName || update.versionCode <= current.versionCode) throw IOException("APK không phải bản mới của app")
        if (update.signatures?.contentEquals(current.signatures) == false) throw IOException("APK ký bằng khoá khác")
    }

    /**
     * Cài thẳng bằng root rồi tự mở lại app; false nếu không có root.
     * Phải chạy tách khỏi app vì hệ thống đóng app khi cài.
     */
    fun installWithRoot(apk: File): Boolean = try {
        val p = ProcessBuilder("su").redirectErrorStream(true).start()
        val target = "/data/local/tmp/autocar-update.apk" // trình cài đặt không đọc được thư mục riêng của app
        p.outputStream.bufferedWriter().use {
            it.write("cp ${apk.path} $target && chmod 644 $target && (sh -c 'pm install -r $target; rm -f $target; " +
                "am start -n ${context.packageName}/${MainActivity::class.java.name}' >/dev/null 2>&1 &) && echo started\nexit\n")
        }
        val killer = Thread { try { Thread.sleep(TimeUnit.SECONDS.toMillis(30)); p.destroy() } catch (_: InterruptedException) {} }.apply { isDaemon = true; start() }
        p.inputStream.bufferedReader().readText().contains("started").also { killer.interrupt() }
    } catch (e: IOException) { false }

    /** Giao cho trình cài đặt của Android, người dùng phải bấm đồng ý. */
    fun installWithSystem(apk: File) {
        val installer = context.packageManager.packageInstaller
        val id = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(context.packageName) })
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { out -> apk.inputStream().use { it.copyTo(out) }; session.fsync(out) }
            // Hệ thống phải điền thêm kết quả vào intent nên không được để bất biến
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            session.commit(PendingIntent.getBroadcast(context, id, Intent(context, InstallReceiver::class.java), flags).intentSender)
        }
    }
}

/** Nhận kết quả từ trình cài đặt của Android và mở màn hình xin xác nhận. */
class InstallReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION ->
                intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> {}
            else -> {
                Log.e("InstallReceiver", "Cài thất bại ($status): ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                Toast.makeText(context, "Không cài được bản mới", Toast.LENGTH_LONG).show()
            }
        }
    }
}

/** Hỏi người dùng rồi tải và cài bản mới. */
class UpdatePrompt(private val a: Activity) {
    private var worker: Thread? = null
    private var dialog: AlertDialog? = null

    /** Mỗi lần mở app tự kiểm tra một lần; không có bản mới hoặc lỗi mạng thì im lặng. */
    fun checkOnce() { if (!checked) check(false) }
    fun checkNow() { toast("Đang kiểm tra…"); check(true) }

    private fun check(manual: Boolean) {
        if (BuildConfig.UPDATE_REPO.isEmpty() || worker?.isAlive == true) return
        run {
            try {
                val r = Updater(a, a.core.http).check()
                checked = true
                post { if (r != null) ask(r) else if (manual) toast("Đang dùng bản mới nhất") }
            } catch (e: IOException) {
                Log.w("UpdatePrompt", "Không kiểm tra được bản mới", e)
                if (manual) post { toast("Không kiểm tra được, xem lại Internet và giờ của xe") }
            }
        }
    }

    private fun ask(r: Release) {
        dialog = AlertDialog.Builder(a).setTitle("Có bản mới ${r.version}")
            .setMessage(listOf("Đang dùng bản ${BuildConfig.VERSION_NAME}", r.notes).filter { it.isNotEmpty() }.joinToString("\n\n"))
            .setPositiveButton("Cập nhật") { _, _ -> install(r) }.setNegativeButton("Để sau", null).show()
    }

    private fun install(r: Release) {
        dialog = AlertDialog.Builder(a).setTitle("Cập nhật ${r.version}").setMessage("Đang tải…").setCancelable(false)
            .setNegativeButton("Huỷ") { _, _ -> stop() }.show()
        run {
            try {
                val updater = Updater(a, a.core.http)
                var shown = -1
                val apk = updater.download(r) { p -> if (p != shown) { shown = p; post { dialog?.setMessage("Đang tải… $p%") } } }
                updater.verify(apk)
                post { dialog?.setMessage("Đang cài…") }
                if (updater.installWithRoot(apk)) Thread.sleep(90_000) // cài xong thì app bị đóng ngay tại đây
                updater.installWithSystem(apk)
                post { close() }
            } catch (e: InterruptedException) { // người dùng đã huỷ
            } catch (e: IOException) {
                if (Thread.currentThread().isInterrupted) return@run
                Log.e("UpdatePrompt", "Cập nhật thất bại", e)
                post { close(); toast("Cập nhật thất bại: ${e.message}") }
            }
        }
    }

    fun stop() { worker?.interrupt(); close() }
    private fun close() { dialog?.dismiss(); dialog = null }
    private fun toast(s: String) = Toast.makeText(a, s, Toast.LENGTH_LONG).show()
    private fun run(task: () -> Unit) { worker = Thread(task, "update").apply { start() } }
    private fun post(task: () -> Unit) = a.runOnUiThread { if (!a.isDestroyed) task() }

    private companion object { var checked = false }
}