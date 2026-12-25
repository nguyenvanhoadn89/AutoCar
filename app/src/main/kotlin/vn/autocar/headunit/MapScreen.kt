package vn.autocar.headunit

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.TilesOverlay
import java.util.Locale

/** Trang bản đồ: vị trí xe, tìm kiếm, tuyến đường và chuyển sang Google Maps. */
class MapScreen(private val a: Activity, private val nav: Navigator) {
    private fun <T : View> v(id: Int): T = a.findViewById(id)
    private val map: MapView = v(R.id.map)
    private val input: EditText = v(R.id.search_text)
    private val results: ListView = v(R.id.results)
    private val d = a.resources.displayMetrics.density

    private val car = marker(R.drawable.car, Marker.ANCHOR_CENTER).apply { isFlat = true }
    private val pin = marker(R.drawable.pin, Marker.ANCHOR_BOTTOM)
    private val line = Polyline(map).apply {
        outlinePaint.color = Color.rgb(0x1E, 0x88, 0xE5); outlinePaint.strokeWidth = 7 * d
        setOnClickListener { _, _, _ -> false }
    }
    private var follow = true
    private var headingUp = false
    private var shownRoute: Route? = null
    private var wasGuiding = false

    init {
        map.setTileSource(TileSourceFactory.MAPNIK)
        map.setMultiTouchControls(true)
        map.isTilesScaledToDpi = true
        map.minZoomLevel = 4.0
        map.zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
        map.controller.setZoom(6.0)
        map.controller.setCenter(GeoPoint(16.0, 107.5)) // Việt Nam, tới khi biết vị trí xe
        map.overlays += MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint): Boolean { closeSearch(); return false }
            override fun longPressHelper(p: GeoPoint): Boolean {
                choose(Place("Điểm đã chọn", "%.5f, %.5f".format(Locale.US, p.latitude, p.longitude), LatLon(p.latitude, p.longitude)))
                return true
            }
        })
        setupTouch()

        v<View>(R.id.zoom_in).setOnClickListener { map.controller.zoomIn() }
        v<View>(R.id.zoom_out).setOnClickListener { map.controller.zoomOut() }
        v<View>(R.id.locate).setOnClickListener {
            follow = true
            if (nav.location == null) toast("Chưa có tín hiệu GPS") else if (map.zoomLevelDouble < 15) map.controller.setZoom(17.0)
            render()
        }
        v<View>(R.id.heading).setOnClickListener { headingUp = !headingUp; if (!headingUp) map.mapOrientation = 0f; follow = true; render() }

        input.setOnEditorActionListener { _, action, _ -> if (action == EditorInfo.IME_ACTION_SEARCH || action == EditorInfo.IME_NULL) { search(); true } else false }
        input.setOnFocusChangeListener { _, focused -> if (focused && input.text.isEmpty()) show(nav.recents()) }
        v<View>(R.id.search_go).setOnClickListener { search() }
        results.setOnItemClickListener { l, _, i, _ -> choose((l.getItemAtPosition(i) as Row).place) }
        v<View>(R.id.trip_go).setOnClickListener { if (nav.external && nav.destination != null) { if (openExternalNav()) nav.stop() } else if (nav.route == null) nav.findRoute() else { follow = true; nav.startGuiding() } }
        v<View>(R.id.trip_stop).setOnClickListener { nav.stop() }
        v<View>(R.id.trip_save).setOnClickListener { nav.destination?.let(::save) }
    }

    private fun marker(icon: Int, anchorY: Float) = Marker(map).apply {
        this.icon = a.getDrawable(icon)
        setAnchor(Marker.ANCHOR_CENTER, anchorY)
        setInfoWindow(null)
        setOnMarkerClickListener { _, _ -> true }
    }

    /** Người dùng kéo bản đồ thì ngừng bám theo xe, tới khi bấm nút vị trí. */
    @SuppressLint("ClickableViewAccessibility")
    private fun setupTouch() {
        map.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_MOVE && follow && (e.eventTime - e.downTime > 120)) { follow = false; render() }
            false
        }
    }

    private class Row(val place: Place) { override fun toString() = place.name + if (place.detail.isEmpty()) "" else "\n${place.detail}" }

    private fun show(list: List<Place>) {
        results.adapter = ArrayAdapter(a, android.R.layout.simple_list_item_1, list.map { Row(it) })
        results.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
        render()
    }

    private fun search() {
        val q = input.text.toString().trim()
        if (q.isEmpty()) return
        hideKeyboard()
        toast("Đang tìm…")
        nav.search(q) { list ->
            if (list == null) toast("Không tìm được, kiểm tra Internet")
            else { show(list); if (list.isEmpty()) toast("Không thấy \"$q\". Thử gõ tên khác hoặc thêm tên thành phố") }
        }
    }

    /** Hỏi có đi tiếp chuyến đi dở trước khi tắt máy không. */
    fun askResume() {
        val to = nav.pending ?: return
        AlertDialog.Builder(a).setTitle("Đi tiếp tới ${to.name}?").setMessage(to.detail)
            .setPositiveButton("Đi tiếp") { _, _ -> follow = true; nav.resumeTrip() }.setNegativeButton("Không") { _, _ -> nav.dropTrip() }.show()
    }

    private fun save(p: Place) {
        AlertDialog.Builder(a).setTitle("Lưu ${p.name}").setItems(arrayOf("Đặt làm Nhà", "Đặt làm Cơ quan", "Ghim với tên riêng")) { _, i ->
            if (i == 2) name(p) else { val to = if (i == 0) Navigator.HOME else Navigator.WORK; nav.setShortcut(to, p); toast("Đã đặt $to") }
        }.show()
    }

    private fun name(p: Place) {
        val field = EditText(a).apply { setText(p.name); selectAll(); setSingleLine(); imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI }
        AlertDialog.Builder(a).setTitle("Tên địa điểm").setView(field).setNegativeButton("Huỷ", null)
            .setPositiveButton("Lưu") { _, _ -> nav.pin(p.copy(name = field.text.toString().trim().ifEmpty { p.name })); toast("Đã ghim") }.show()
    }

    private fun remove(what: String, run: () -> Unit): Boolean {
        AlertDialog.Builder(a).setTitle("Xoá $what khỏi bản đồ?").setPositiveButton("Xoá") { _, _ -> run() }.setNegativeButton("Huỷ", null).show()
        return true
    }

    private var shownPlaces: List<Any?>? = null
    /** Hàng nút dưới ô tìm kiếm: chuyến đi dở, Nhà, Cơ quan và các nơi đã ghim. */
    private fun renderPlaces() {
        val pending = nav.pending; val home = nav.shortcut(Navigator.HOME); val work = nav.shortcut(Navigator.WORK); val pins = nav.pins
        val now = listOf(pending, home, work, pins)
        if (now == shownPlaces) return
        shownPlaces = now
        val row = v<LinearLayout>(R.id.places_row)
        row.removeAllViews()
        fun add(label: String, tap: () -> Unit, hold: (() -> Boolean)?) = row.addView(TextView(a, null, 0, R.style.Btn).apply {
            text = label; maxLines = 1; maxWidth = (260 * d).toInt(); ellipsize = android.text.TextUtils.TruncateAt.END
            setBackgroundResource(R.drawable.float_btn); elevation = 3 * d
            setOnClickListener { tap() }
            if (hold != null) setOnLongClickListener { hold() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (52 * d).toInt()).apply { rightMargin = (8 * d).toInt() })
        if (pending != null) add("Đi tiếp: ${pending.name}", ::askResume, null)
        for ((name, place) in listOf(Navigator.HOME to home, Navigator.WORK to work)) {
            if (place != null) add(name, { choose(place) }) { remove(name) { nav.setShortcut(name, null) } }
            else add("Đặt $name", { toast("Tìm địa chỉ hoặc nhấn giữ một điểm trên bản đồ, rồi bấm Lưu") }, null)
        }
        for (p in pins) add(p.name, { choose(p) }) { remove(p.name) { nav.unpin(p) } }
    }

    private fun choose(p: Place) { closeSearch(); input.setText(""); follow = false; nav.select(p) }
    private fun hideKeyboard() = (a.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(input.windowToken, 0)

    /** true nếu có danh sách đang mở và vừa được đóng. */
    fun closeSearch(): Boolean {
        val open = results.visibility == View.VISIBLE
        hideKeyboard(); input.clearFocus()
        results.visibility = View.GONE
        if (open) render()
        return open
    }

    /** Mở Google Maps, dẫn đường luôn nếu đã chọn điểm đến. false nếu đầu xe chưa cài. Nút Maps ở Trang chính luôn gọi hàm này. */
    fun openGoogleMaps(): Boolean = navigate(NavApp.GOOGLE)

    /** Giao việc dẫn đường cho app ngoài đang chọn (Google Maps hoặc Navitel). */
    fun openExternalNav(): Boolean = navigate(nav.navApp)

    /** Navitel và Google Maps đều nhận lệnh "google.navigation"; Navitel dùng ll=, Google dùng q=. */
    private fun navigate(app: NavApp): Boolean {
        if (app == NavApp.IN_APP) return false
        val pkg = if (app == NavApp.NAVITEL) (nav.navitelPackage() ?: return notInstalled(app)) else app.pkg
        val to = nav.destination?.at
        val uri = if (to == null) null else if (app == NavApp.NAVITEL) "google.navigation:ll=${to.lat},${to.lon}" else "google.navigation:q=${to.lat},${to.lon}&mode=d"
        if (uri != null) try { a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).setPackage(pkg)); return true } catch (e: ActivityNotFoundException) {} // nhận điểm đến không được thì chỉ mở app
        val open = a.packageManager.getLaunchIntentForPackage(pkg) ?: return notInstalled(app)
        a.startActivity(open)
        return true
    }

    private fun notInstalled(app: NavApp): Boolean { toast(if (app == NavApp.NAVITEL) "Đầu xe chưa cài Navitel" else "Đầu xe chưa cài Google Maps"); return false }
    private fun toast(s: String) = Toast.makeText(a, s, Toast.LENGTH_SHORT).show()

    fun setNight(on: Boolean) { map.overlayManager.tilesOverlay.run {
        setColorFilter(if (on) TilesOverlay.INVERT_COLORS else null)
        loadingBackgroundColor = a.getColor(R.color.raised); loadingLineColor = a.getColor(R.color.line) // ô chưa tải xong
    }; map.invalidate() }
    fun onResume() = map.onResume()
    fun onPause() = map.onPause()

    fun render() {
        val loc = nav.location
        val dest = nav.destination
        val route = nav.route
        if (loc != null) {
            car.position = GeoPoint(loc.latitude, loc.longitude)
            if (loc.hasBearing()) car.rotation = -loc.bearing // osmdroid quay ngược chiều kim đồng hồ
        }
        if (dest != null) pin.position = GeoPoint(dest.at.lat, dest.at.lon)
        if (route !== shownRoute) line.setPoints(route?.points?.map { GeoPoint(it.lat, it.lon) } ?: emptyList())
        // Thứ tự vẽ: tuyến đường dưới cùng, xe trên cùng. Không được sắp xếp map.overlays: đó là CopyOnWriteArrayList,
        // Collections.sort trên Android 6 ném UnsupportedOperationException.
        val shown = listOfNotNull(line.takeIf { route != null }, pin.takeIf { dest != null }, car.takeIf { loc != null })
        if (map.overlays.filter { it === line || it === pin || it === car } != shown) {
            for (overlay in listOf(line, pin, car)) map.overlays.remove(overlay)
            for (overlay in shown) map.overlays.add(overlay)
        }

        if (nav.guiding && !wasGuiding) { follow = true; map.controller.setZoom(17.5) }
        wasGuiding = nav.guiding
        if (route != null && route !== shownRoute && !nav.guiding && map.height > 0) {
            follow = false
            map.zoomToBoundingBox(BoundingBox.fromGeoPoints(route.points.map { GeoPoint(it.lat, it.lon) }), false, (90 * d).toInt())
        } else if (follow && loc != null) {
            if (map.zoomLevelDouble < 10) map.controller.setZoom(16.5)
            map.controller.setCenter(car.position)
            if (headingUp && loc.hasBearing()) map.mapOrientation = -loc.bearing
        }
        shownRoute = route
        map.invalidate()

        val p = nav.progress
        fun vis(id: Int, on: Boolean) { v<View>(id).visibility = if (on) View.VISIBLE else View.GONE }
        vis(R.id.turn, nav.guiding); vis(R.id.search_box, !nav.guiding)
        vis(R.id.trip, (dest != null || nav.message != null) && results.visibility != View.VISIBLE)
        vis(R.id.trip_go, dest != null && !nav.guiding && !nav.busy)
        vis(R.id.trip_save, dest != null && !nav.guiding)
        vis(R.id.places, dest == null && results.visibility != View.VISIBLE)
        renderPlaces()
        v<TextView>(R.id.trip_go).text = if (route == null && !nav.external) "Tìm lại" else "Dẫn đường"
        v<TextView>(R.id.trip_stop).text = if (nav.guiding) "Dừng" else if (dest == null) "Đóng" else "Huỷ"
        v<View>(R.id.turn_icon).rotation = (p?.next?.angle?.takeIf { !nav.lost } ?: 0).toFloat()
        v<TextView>(R.id.turn_distance).text = p?.takeIf { !nav.lost }?.let { Route.formatDistance(it.toNext) } ?: ""
        v<TextView>(R.id.turn_text).text = nav.instruction ?: ""
        v<TextView>(R.id.trip_name).text = dest?.name ?: nav.message ?: ""
        v<TextView>(R.id.trip_info).text = when {
            nav.busy && route == null -> "Đang tìm đường…"
            nav.message != null && dest != null -> nav.message
            p != null -> "${Route.formatDistance(p.remaining)} · ${Route.formatDuration(p.remainingSec)}"
            else -> dest?.detail ?: ""
        }
        v<View>(R.id.locate).isSelected = follow
        v<View>(R.id.heading).isSelected = headingUp
    }

    companion object {
        /** Phải gọi trước khi tạo MapView. */
        fun configure(c: Context) = Configuration.getInstance().run {
            userAgentValue = MapService.USER_AGENT
            osmdroidBasePath = c.filesDir.resolve("osmdroid")
            osmdroidTileCache = c.filesDir.resolve("osmdroid/tiles") // không để ở cacheDir để giữ bản đồ khi mất mạng
        }
    }
}