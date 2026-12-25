package vn.autocar.headunit

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.ListView
import android.widget.TextView
import com.nhaceq.app.LocalPlayer
import com.nhaceq.app.NowPlaying
import com.nhaceq.app.Track

/** Danh sách nhạc trong ổ đĩa ở trang Nhạc: các thư mục, rồi các bài trong thư mục. */
class MusicScreen(private val a: Activity, private val library: MusicLibrary) {
    private fun <T : View> v(id: Int): T = a.findViewById(id)
    private val list: ListView = v(R.id.lib_list)
    private val rows = Rows()
    private var folder: MusicFolder? = null
    private var player: LocalPlayer? = null
    private var started = false
    private var playing = ""

    /** Cắm hoặc rút ổ USB, thẻ nhớ. */
    private val mounts = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { if (library.folders != null && granted()) library.scan() } }

    init {
        list.adapter = rows
        list.setOnItemClickListener { _, _, i, _ -> val f = folder; if (f == null) { library.opened = library.folders!![i].path; render(); list.setSelection(0) } else play(f.tracks, i) }
        v<View>(R.id.lib_back).setOnClickListener { back() }
        v<View>(R.id.lib_play).setOnClickListener { folder?.let { play(it.tracks, 0) } }
        v<View>(R.id.lib_scan).setOnClickListener { load(true) }
    }

    private fun granted() = a.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    /** Gọi khi mở trang Nhạc. */
    fun open() { render(); if (library.folders == null) load(false) }

    private fun load(asked: Boolean) {
        if (granted()) library.scan()
        else if (asked || !requested) { requested = true; a.requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), REQUEST) }
    }

    fun onPermission(request: Int) { if (request == REQUEST) { if (granted()) library.scan() else render() } }

    fun start() {
        started = true
        library.listener = ::render
        a.registerReceiver(mounts, IntentFilter().apply {
            for (x in listOf(Intent.ACTION_MEDIA_MOUNTED, Intent.ACTION_MEDIA_UNMOUNTED, Intent.ACTION_MEDIA_REMOVED, Intent.ACTION_MEDIA_BAD_REMOVAL, Intent.ACTION_MEDIA_SCANNER_FINISHED)) addAction(x)
            addDataScheme("file")
        })
        player?.start()
        render()
    }

    fun stop() {
        started = false
        library.listener = null
        a.unregisterReceiver(mounts)
        player?.stop()
    }

    /** Phát một bài bất kỳ (nhạc máy hoặc YouTube) — dùng cho nút chọn nguồn ở Trang chính. */
    fun playTrack(track: Track) = play(listOf(track), 0)

    private fun play(tracks: List<Track>, index: Int) {
        val p = player ?: LocalPlayer(a).also { player = it; if (started) it.start() }
        p.play(tracks, index)
    }

    /** true nếu đang ở trong một thư mục và vừa quay ra. */
    fun back(): Boolean {
        if (folder == null) return false
        library.opened = null
        render()
        return true
    }

    fun render() {
        val all = library.folders.orEmpty()
        folder = all.firstOrNull { it.path == library.opened }
        val f = folder
        fun vis(id: Int, on: Boolean) { v<View>(id).visibility = if (on) View.VISIBLE else View.GONE }
        vis(R.id.lib_back, f != null); vis(R.id.lib_play, f != null); vis(R.id.lib_scan, f == null)
        v<TextView>(R.id.lib_title).text = f?.name ?: "Nhạc trong ổ đĩa"
        v<TextView>(R.id.lib_info).text = when {
            f != null -> "${f.tracks.size} bài · ${f.place}"
            library.scanning -> "Đang quét…"
            all.isEmpty() -> ""
            else -> "${all.size} thư mục · ${all.sumOf { it.tracks.size }} bài"
        }
        v<TextView>(R.id.lib_empty).text = when {
            !granted() -> "Cần quyền đọc bộ nhớ để tìm nhạc. Bấm Quét để cho phép."
            library.scanning || library.folders == null -> "Đang tìm nhạc trong bộ nhớ, thẻ nhớ và ổ USB…"
            else -> "Chưa thấy bài hát nào. Hãy chép nhạc vào bộ nhớ, thẻ nhớ hoặc cắm ổ USB rồi bấm Quét."
        }
        vis(R.id.lib_empty, all.isEmpty()); vis(R.id.lib_list, all.isNotEmpty())
        playing = NowPlaying.track()?.id ?: ""
        rows.notifyDataSetChanged()
    }

    /** Bài đang phát đổi thì tô lại dòng đang phát. */
    fun onPlayerChanged() { if ((NowPlaying.track()?.id ?: "") != playing) render() }

    private inner class Rows : BaseAdapter() {
        override fun getCount() = folder?.tracks?.size ?: library.folders?.size ?: 0
        override fun getItem(i: Int): Any = folder?.tracks?.get(i) ?: library.folders!![i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val view = old ?: a.layoutInflater.inflate(R.layout.row_music, parent, false)
            val item = getItem(i)
            val on = if (item is Track) item.id == playing else playing.isNotEmpty() && (item as MusicFolder).tracks.any { it.id == playing }
            view.findViewById<ImageView>(R.id.row_icon).setImageResource(if (item is Track) R.drawable.ic_music else R.drawable.ic_folder)
            view.findViewById<TextView>(R.id.row_title).run { text = if (item is Track) item.title else (item as MusicFolder).name; isSelected = on }
            view.findViewById<TextView>(R.id.row_text).run {
                text = if (item is Track) listOf(item.artist, if (item.durationSeconds > 0) Track.formatTime(item.durationSeconds) else "").filter { it.isNotEmpty() }.joinToString(" · ")
                    else (item as MusicFolder).run { listOf("${tracks.size} bài", place).filter { it.isNotEmpty() }.joinToString(" · ") }
                visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
            }
            return view
        }
    }

    private companion object {
        const val REQUEST = 3
        /** Chỉ tự hỏi quyền một lần mỗi lần chạy app. */
        var requested = false
    }
}
