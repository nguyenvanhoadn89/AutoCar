package vn.autocar.headunit

import android.app.ActivityManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Chép phần mềm Bluetooth và âm thanh của hãng đầu xe ra một tệp zip để tìm chỗ ngắt nhạc.
 * Chỉ đọc các tệp hệ thống mà app nào cũng đọc được; không có dữ liệu cá nhân và không gửi đi đâu.
 */
object Firmware {
    private const val MAX_FILE = 60L shl 20
    private const val MAX_TOTAL = 200L shl 20
    private val STOCK = Regex("^(android$|com\\.android\\.|com\\.google\\.|com\\.mediatek\\.)")

    /** Phần đáng xem nhất đứng trước, phòng khi hết dung lượng. */
    fun files(c: Context, chosen: String?, system: File = File("/system")): List<File> {
        val apps = c.packageManager.getInstalledPackages(0).mapNotNull { it.applicationInfo }
            .filter { it.flags and ApplicationInfo.FLAG_SYSTEM != 0 && it.sourceDir != null }
        fun bluetooth(a: ApplicationInfo) = a.packageName == chosen || "bluetooth" in a.packageName || "bluetooth" in a.sourceDir.lowercase()
        val first = apps.filter(::bluetooth)
        val vendor = apps.filter { !bluetooth(it) && !STOCK.containsMatchIn(it.packageName) }.sortedBy { File(it.sourceDir).length() }
        fun under(path: String, ok: (File) -> Boolean) = File(system, path).walkTopDown().maxDepth(3).filter { it.isFile && ok(it) }.toList()
        val native = listOf("lib", "lib64").flatMap { under(it) { f -> f.extension == "so" && Regex("bluetooth|a2dp|libbt").containsMatchIn(f.name) } }
        val framework = under("framework") { Regex("^(services|mediatek-framework|framework)\\.(jar|odex)$").matches(it.name) }
        return (first.flatMap(::code) + native + under("etc/bluetooth") { true } + File(system, "build.prop") + framework + vendor.flatMap(::code))
            .distinct().filter { it.isFile && it.length() <= MAX_FILE }
    }

    /** APK cùng mã đã dịch sẵn (odex): trên Android 6, APK hệ thống thường không còn chứa mã. */
    private fun code(a: ApplicationInfo): List<File> {
        val apk = File(a.sourceDir)
        val dir = apk.parentFile ?: return listOf(apk)
        val name = apk.nameWithoutExtension
        return listOf(apk, File(dir, "$name.odex")) + File(dir, "oat").walkTopDown().filter { it.name == "$name.odex" }
    }

    fun export(c: Context, chosen: String?, system: File = File("/system")): File {
        var error: IOException? = null
        for (dir in Report.dirs(c)) {
            val out = File(dir, "AutoCar-dauxe.zip")
            try { dir.mkdirs(); write(c, files(c, chosen, system), out); return out }
            catch (e: IOException) { error = e; out.delete() }
        }
        throw error ?: IOException("Không ghi được vào bộ nhớ")
    }

    @Suppress("DEPRECATION")
    private fun write(c: Context, files: List<File>, out: File) = ZipOutputStream(out.outputStream().buffered()).use { zip ->
        val list = StringBuilder("${Build.MODEL} · ${Build.DISPLAY} · AutoCar ${BuildConfig.VERSION_NAME}\n\n== Dịch vụ đang chạy\n")
        val am = c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        am.getRunningServices(300).forEach { list.append("${it.service.flattenToShortString()} · ${it.process}\n") }
        list.append("\n== App hệ thống\n")
        c.packageManager.getInstalledPackages(0).filter { (it.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_SYSTEM != 0 }
            .forEach { list.append("${it.packageName} ${it.versionName} · ${it.applicationInfo?.sourceDir}\n") }
        list.append("\n== Tệp\n")
        var total = 0L
        for (f in files) {
            if (total + f.length() > MAX_TOTAL) { list.append("BỎ QUA vì quá lớn: $f\n"); continue }
            val input = try { f.inputStream() } catch (e: IOException) { list.append("KHÔNG ĐỌC ĐƯỢC: $f (${e.message})\n"); continue }
            input.use { zip.putNextEntry(ZipEntry(f.path.replace('\\', '/').replace(":", "").trimStart('/'))); it.copyTo(zip); zip.closeEntry() }
            total += f.length()
            list.append("$f ${f.length()}\n")
        }
        zip.putNextEntry(ZipEntry("danh-sach.txt")); zip.write(list.toString().toByteArray()); zip.closeEntry()
    }
}
