package vn.autocar.headunit

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import com.nhaceq.app.Track
import java.io.File

/** Một thư mục có nhạc. */
class MusicFolder(val path: String, val name: String, val place: String, val tracks: List<Track>)

/** Nhạc trong bộ nhớ, thẻ nhớ và ổ USB, xếp theo thư mục. Chỉ dùng từ luồng chính. */
class MusicLibrary(private val app: Context) {
    /** null khi chưa quét lần nào. */
    var folders: List<MusicFolder>? = null
    /** Đường dẫn thư mục đang mở. */
    var opened: String? = null
    var scanning = false; private set
    var listener: (() -> Unit)? = null
    private var again = false

    fun scan() {
        if (scanning) { again = true; return }
        scanning = true
        listener?.invoke()
        val main = Handler(Looper.getMainLooper())
        Thread {
            val found = try { group(indexed(), files(volumes())) } catch (e: RuntimeException) { android.util.Log.e("MusicLibrary", "Lỗi quét nhạc", e); emptyList() }
            main.post {
                folders = found; scanning = false
                if (again) { again = false; scan() } else listener?.invoke()
            }
        }.start()
    }

    /** Bài đã được Android lập chỉ mục: có tên bài, ca sĩ, thời lượng, ảnh bìa. */
    @Suppress("DEPRECATION")
    private fun indexed(): Map<String, Track> {
        val result = HashMap<String, Track>()
        app.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Audio.Media.DATA, MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.ALBUM_ID), null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val path = c.getString(0) ?: continue
                val artist = c.getString(2)?.takeIf { it != MediaStore.UNKNOWN_STRING } ?: ""
                val art = if (c.isNull(4)) "" else ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), c.getLong(4)).toString()
                result[path] = Track(id(File(path)), c.getString(1) ?: File(path).nameWithoutExtension, artist, art, c.getLong(3) / 1000)
            }
        }
        return result
    }

    companion object {
        /** Các loại tệp mà trình phát mở được. */
        private val TYPES = setOf("mp3", "m4a", "aac", "flac", "ogg", "opus", "wav", "mka")
        private val SKIP = setOf("android", "ringtones", "notifications", "alarms", "lost.dir")
        private const val DEPTH = 8

        private fun id(f: File) = Uri.fromFile(f).toString()

        /** Ổ USB trên đầu xe thường không được Android lập chỉ mục nên phải tự tìm trong các ổ đang gắn. */
        @Suppress("DEPRECATION")
        private fun volumes(): List<File> =
            (listOf(Environment.getExternalStorageDirectory()) +
                File("/storage").listFiles().orEmpty().filter { it.name != "emulated" && it.name != "self" } +
                File("/mnt").listFiles().orEmpty().filter { it.name.startsWith("usb") })
                .mapNotNull { try { it.canonicalFile } catch (e: java.io.IOException) { null } }
                .distinct().filter { it.isDirectory && it.canRead() }

        fun files(roots: List<File>): List<File> = roots.flatMap { root ->
            root.walkTopDown().maxDepth(DEPTH)
                .onEnter { it == root || !it.name.startsWith(".") && it.name.lowercase() !in SKIP && !File(it, ".nomedia").exists() }
                .filter { it.isFile && !it.name.startsWith(".") && it.extension.lowercase() in TYPES }.toList()
        }.distinct()

        /** Chỉ lấy tệp đang có thật trong ổ; [indexed] cho biết thêm tên bài, ca sĩ. */
        fun group(indexed: Map<String, Track>, files: List<File>): List<MusicFolder> =
            files.groupBy { it.parentFile!! }.map { (dir, list) ->
                MusicFolder(dir.path, name(dir), dir.parent?.let { place(it) } ?: "", list.sortedBy { order(it.name) }
                    .map { indexed[it.path] ?: Track(id(it), it.nameWithoutExtension, "", "", 0) })
            }.sortedBy { order(it.path) }

        private fun name(dir: File) = if (dir.path == INTERNAL) "Bộ nhớ trong" else if (dir.parent == "/storage" || dir.parent == "/mnt") "Ổ ${dir.name}" else dir.name
        private fun place(path: String) = path.replaceFirst(INTERNAL, "Bộ nhớ trong").replaceFirst(Regex("^/(storage|mnt)/?"), "").replace("/", " › ")
        private const val INTERNAL = "/storage/emulated/0"

        /** Không phân biệt hoa thường, "2" đứng trước "10". */
        private fun order(s: String) = s.lowercase().replace(Regex("\\d+")) { it.value.trimStart('0').padStart(12, '0') }
    }
}
