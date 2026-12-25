package vn.autocar.headunit

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream

/** Đọc tên lệnh từ AndroidManifest nhị phân mà không cần đầu xe thật. */
class RadioScanTest {
    /** Dựng một kho chuỗi XML nhị phân Android (UTF-8) chứa đúng các chuỗi cho trước. */
    private fun axml(vararg strings: String, utf8: Boolean = true): ByteArray {
        fun le16(v: Int) = byteArrayOf((v and 0xFF).toByte(), (v shr 8 and 0xFF).toByte())
        fun le32(v: Int) = le16(v and 0xFFFF) + le16(v shr 16 and 0xFFFF)
        val data = ByteArrayOutputStream(); val offsets = ArrayList<Int>()
        for (s in strings) {
            offsets += data.size()
            if (utf8) { val b = s.toByteArray(Charsets.UTF_8); data.write(b.size); data.write(b.size); data.write(b); data.write(0) }
            else { val b = s.toByteArray(Charsets.UTF_16LE); data.write(le16(s.length)); data.write(b); data.write(byteArrayOf(0, 0)) }
        }
        while (data.size() % 4 != 0) data.write(0)
        val stringsStart = 28 + strings.size * 4
        val poolSize = stringsStart + data.size()
        val pool = ByteArrayOutputStream()
        pool.write(le16(0x0001)); pool.write(le16(0x001C)); pool.write(le32(poolSize))
        pool.write(le32(strings.size)); pool.write(le32(0)); pool.write(le32(if (utf8) 0x100 else 0))
        pool.write(le32(stringsStart)); pool.write(le32(0))
        for (o in offsets) pool.write(le32(o))
        pool.write(data.toByteArray())
        val file = ByteArrayOutputStream()
        file.write(le16(0x0003)); file.write(le16(8)); file.write(le32(8 + poolSize))
        file.write(pool.toByteArray())
        return file.toByteArray()
    }

    @Test fun readsActionStringsUtf8() {
        val s = RadioScan.stringsIn(axml("forfan.intent.action.FM", "com.ts.radio.POWER", "android.intent.action.MAIN", "receiver"))
        assertTrue(s.contains("forfan.intent.action.FM")); assertTrue(s.contains("com.ts.radio.POWER"))
    }

    @Test fun readsUtf16Too() {
        assertTrue(RadioScan.stringsIn(axml("com.autochips.radio.SET_FREQ", utf8 = false)).contains("com.autochips.radio.SET_FREQ"))
    }

    @Test fun ignoresRubbish() {
        assertTrue(RadioScan.stringsIn(byteArrayOf(1, 2, 3, 4)).isEmpty())
        assertTrue(RadioScan.stringsIn(ByteArray(0)).isEmpty())
    }
}
