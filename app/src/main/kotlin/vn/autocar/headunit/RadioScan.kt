package vn.autocar.headunit

import android.content.Context
import android.content.pm.PackageManager
import java.io.IOException
import java.util.zip.ZipFile

/**
 * Dò app radio FM gốc của đầu xe để biết nó nhận lệnh (action) gì, vì mỗi hãng làm một kiểu và không công bố.
 * Chỉ đọc, không gửi lệnh. Đọc tên lệnh từ AndroidManifest nhị phân của app đó (file nào trong máy cũng đọc được).
 */
object RadioScan {
    /** Gói hệ thống hay thấy ở đầu xe Trung Quốc; cộng thêm app nào có tên gợi ý radio. */
    private val HINTS = listOf("radio", "fm", "tuner", "forfan", "autochip", "microntek", "hct", "hsae", "dvd", "tuner")
    private val PREFIXES = listOf("com.ts.", "com.autochips.", "com.forfan.", "com.microntek.", "com.hsae.", "com.hct.", "com.fyt.", "com.syu.")

    /** Báo cáo nhiều dòng cho Nhật ký. Chạy ở luồng nền (đọc đĩa). */
    fun report(context: Context): List<String> {
        val pm = context.packageManager
        val out = ArrayList<String>()
        val apps = try { pm.getInstalledApplications(0) } catch (e: RuntimeException) { emptyList() }
        val radios = apps.filter { a ->
            val name = a.packageName.lowercase()
            PREFIXES.any { name.startsWith(it) } || HINTS.any { it in name } ||
                (try { pm.getApplicationLabel(a).toString().lowercase() } catch (e: RuntimeException) { "" }).let { l -> "radio" in l || "fm" in l }
        }
        out += "Quét radio: ${radios.size} app khả nghi trong ${apps.size}"
        for (a in radios.sortedBy { it.packageName }) {
            val label = try { pm.getApplicationLabel(a).toString() } catch (e: RuntimeException) { "" }
            val path = a.publicSourceDir ?: a.sourceDir
            val actions = try { if (path != null) manifestActions(path) else emptyList() } catch (e: Exception) { listOf("[đọc lỗi: ${e.javaClass.simpleName}]") }
            val interesting = actions.filter { s -> HINTS.any { it in s.lowercase() } || ".action." in s }.distinct()
            out += "• ${a.packageName} ($label)"
            if (interesting.isEmpty()) out += "   không thấy lệnh radio" else interesting.sorted().forEach { out += "   $it" }
        }
        // Bắt được một đài rồi thì các lệnh khác thường cùng tiền tố; liệt kê cả gói launcher để đối chiếu.
        return out
    }

    /** Mọi chuỗi trong kho chuỗi của AndroidManifest nhị phân của một APK. */
    @Throws(IOException::class)
    fun manifestActions(apkPath: String): List<String> =
        ZipFile(apkPath).use { zip ->
            val entry = zip.getEntry("AndroidManifest.xml") ?: return emptyList()
            zip.getInputStream(entry).use { stringsIn(it.readBytes()) }
        }.filter { it.contains('.') && it.length in 4..120 && it.none { c -> c == '/' || c == ' ' } }

    /** Đọc kho chuỗi (string pool) ngay sau phần đầu 8 byte của tệp XML nhị phân Android. */
    fun stringsIn(axml: ByteArray): List<String> {
        fun u16(p: Int) = (axml[p].toInt() and 0xFF) or ((axml[p + 1].toInt() and 0xFF) shl 8)
        fun u32(p: Int) = (u16(p).toLong() or (u16(p + 2).toLong() shl 16)).toInt()
        if (axml.size < 8 + 28 || u16(0) != 0x0003 || u16(8) != 0x0001) return emptyList() // không phải XML nhị phân Android
        val pool = 8
        val count = u32(pool + 8)
        val utf8 = (u32(pool + 16) and 0x100) != 0
        val stringsStart = pool + u32(pool + 20)
        val out = ArrayList<String>(count)
        for (i in 0 until count.coerceIn(0, 100_000)) {
            try {
                var p = stringsStart + u32(pool + 28 + i * 4)
                if (utf8) {
                    if (axml[p].toInt() and 0x80 != 0) p++; p++ // bỏ số ký tự (1-2 byte)
                    var len = axml[p++].toInt() and 0xFF
                    if (len and 0x80 != 0) len = (len and 0x7F shl 8) or (axml[p++].toInt() and 0xFF)
                    out += String(axml, p, len, Charsets.UTF_8)
                } else {
                    var len = u16(p); p += 2
                    if (len and 0x8000 != 0) { len = (len and 0x7FFF shl 16) or u16(p); p += 2 }
                    out += String(axml, p, len * 2, Charsets.UTF_16LE)
                }
            } catch (e: IndexOutOfBoundsException) { /* chuỗi hỏng, bỏ qua */ }
        }
        return out
    }
}
