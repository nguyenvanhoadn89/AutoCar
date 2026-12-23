package vn.autocar.headunit

import android.content.SharedPreferences
import com.nhaceq.app.Diag

/**
 * Độ nhạy mic khi gọi trên đầu xe TS (MediaTek): 0..15, nằm trong bảng tham số âm thanh của hệ thống, giống mục BtMicGain trong
 * cài đặt nhà máy của hãng. Bảng còn chứa tham số khác nên chỉ sửa đúng ô này, và không ghi gì nếu đọc bảng không được.
 */
class MicGain(private val prefs: SharedPreferences, private val table: Table = SystemTable) {
    interface Table {
        /** null nếu đầu xe không có. */
        fun read(): ByteArray?
        fun write(data: ByteArray): Boolean
    }

    /** null = đầu xe không cho chỉnh. */
    var level: Int? = null; private set

    fun refresh() { level = load()?.let { it[AT].toInt() and 0xff } }

    private fun load(): ByteArray? = table.read()?.takeIf { d -> d.size == SIZE && d.any { it != 0.toByte() } && d[AT + 1] == 0.toByte() && d[AT] in 0..MAX }

    /** Trả về false nếu đầu xe không nhận; đọc lại để chắc chắn chứ không tin mã trả về. */
    fun set(value: Int): Boolean {
        val v = value.coerceIn(0, MAX)
        val d = load() ?: return false
        if (d[AT].toInt() != v) { d[AT] = v.toByte(); table.write(d) }
        refresh()
        val ok = level == v
        Diag.note("mic của xe: đặt $v, ${if (ok) "xe đã nhận" else "xe không nhận (đang là $level)"}")
        if (ok) prefs.edit().putInt(KEY, v).apply()
        return ok
    }

    /** Hãng có thể đặt lại sau khi ngắt ắc quy. Chưa từng chỉnh thì để nguyên. */
    fun restore() {
        refresh()
        val saved = prefs.getInt(KEY, -1)
        if (saved >= 0 && level != null && level != saved) set(saved)
    }

    private object SystemTable : Table {
        private fun call(name: String, data: ByteArray) = try {
            Class.forName("android.media.AudioSystem").getMethod(name, ByteArray::class.java, Int::class.javaPrimitiveType).invoke(null, data, data.size) == 0
        } catch (e: ReflectiveOperationException) { false } catch (e: LinkageError) { false }
        override fun read() = ByteArray(SIZE).takeIf { call("getEmParameter", it) }
        override fun write(data: ByteArray) = call("setEmParameter", data)
    }

    companion object {
        const val MAX = 15
        const val STEP = 3
        const val SIZE = 1444
        const val AT = 92
        private const val KEY = "mic_gain"
    }
}
