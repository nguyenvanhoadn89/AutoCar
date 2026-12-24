package vn.autocar.headunit

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.os.Looper
import android.view.View
import android.widget.Switch
import androidx.media3.session.MediaSessionService
import com.nhaceq.app.NowPlaying
import com.nhaceq.app.PlaybackSettings
import com.nhaceq.app.PlayerService
import com.nhaceq.app.Track
import com.nhaceq.app.eq.Spectrum
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [23], qualifiers = "w1024dp-h600dp-land-mdpi")
class SoundBarsTest {
    private val app = RuntimeEnvironment.getApplication()
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test fun barsRiseFastFallSlowlyAndRest() {
        val v = BarsView(app, null)
        v.source = { FloatArray(Spectrum.BARS) { 1f } }
        assertFalse("chưa phát thì nằm yên", v.step(40))
        v.playing = true
        repeat(4) { v.step(40) }; assertTrue(v.level.all { it > 0.95f })
        v.playing = false
        v.step(40); assertTrue("rơi từ từ", v.level[0] in 0.7f..0.97f)
        repeat(100) { v.step(40) }; assertFalse("về nghỉ thì thôi vẽ", v.step(40))
    }

    @Test fun simulatedBarsStayInRangeAndMove() {
        val frames = (0L..4_000 step 40).map { SoundLevels.simulate(it) }
        assertTrue(frames.all { f -> f.all { it in 0f..1f } })
        for (i in 0 until Spectrum.BARS) assertTrue("cột $i đứng yên", frames.maxOf { it[i] } - frames.minOf { it[i] } > 0.15f)
    }

    @Test fun phoneMusicNeverTouchesTheSoundPathUnlessAllowed() {
        val s = SoundLevels()
        s.update(playing = true, local = false, real = false)
        assertFalse(s.measuring); assertNotNull(s.read()); assertFalse(Spectrum.active)
        s.update(playing = true, local = true, real = true); assertTrue(Spectrum.active)
        s.update(playing = false, local = true, real = true); assertFalse(Spectrum.active)
        assertFalse(app.core.realBars)
    }

    @Test fun phoneMusicShowsDancingBarsOnBothPages() {
        app.core.start()
        val c = Robolectric.buildActivity(MainActivity::class.java).setup(); val a = c.get(); idle()
        val home = a.findViewById<BarsView>(R.id.home_bars)
        assertEquals(View.VISIBLE, home.visibility); assertFalse(home.playing)
        fun phone(state: Int) { app.sendBroadcast(Intent(PhoneLink.TRACK_EVENT)
            .putExtra("${PhoneLink.AVRCP_NS}.extra.METADATA", MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Diễm xưa").build())
            .putExtra("${PhoneLink.AVRCP_NS}.extra.PLAYBACK", PlaybackState.Builder().setState(state, 1_000, 1f).build())); idle() }
        phone(PlaybackState.STATE_PLAYING)
        assertTrue(home.playing)
        a.open(R.id.page_music); assertTrue(a.findViewById<BarsView>(R.id.bars).playing)
        c.pause(); assertFalse("màn hình tắt thì không vẽ", home.playing)
        c.resume(); phone(PlaybackState.STATE_PAUSED); assertFalse(home.playing)
        c.pause().stop().destroy()
    }

    @Test fun realBarsAskForPermission() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.READ_CONTACTS) // không để hộp xin quyền khác đang chờ
        val c = Robolectric.buildActivity(MainActivity::class.java).setup(); val a = c.get(); idle()
        a.findViewById<Switch>(R.id.set_bars).isChecked = true
        assertTrue(app.core.realBars)
        assertArrayEquals(arrayOf(Manifest.permission.RECORD_AUDIO), shadowOf(a).lastRequestedPermission.requestedPermissions)
        a.onRequestPermissionsResult(42, arrayOf(Manifest.permission.RECORD_AUDIO), intArrayOf(-1))
        assertFalse(app.core.realBars)
        c.pause().stop().destroy()
    }

    /** Trang chính chỉ hiện ảnh bìa; chế độ video thì chạm ảnh mới mở toàn màn hình. */
    @Test fun tappingTheCoverOpensFullScreenOnlyInVideoMode() {
        val service = Robolectric.buildService(PlayerService::class.java).create()
        shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(app, PlayerService::class.java),
            service.get().onBind(Intent(MediaSessionService.SERVICE_INTERFACE)))
        app.core.start()
        val field = NowPlaying::class.java.getDeclaredField("player").apply { isAccessible = true }
        val item = Track("abcdefghijk", "Bài", "Ca sĩ", "", 200).toMediaItem().buildUpon().setUri("nhaceq:abcdefghijk").build()
        val player = field.get(null)!!
        player.javaClass.methods.first { it.name == "setMediaItem" && it.parameterTypes.size == 1 }.apply { isAccessible = true }.invoke(player, item)
        NowPlaying.play()
        val c = Robolectric.buildActivity(MainActivity::class.java).setup(); val a = c.get(); idle()
        val art = a.findViewById<View>(R.id.home_art_box)
        assertEquals(View.GONE, a.findViewById<View>(R.id.home_bars).visibility)
        while (shadowOf(a).nextStartedActivity != null) Unit
        art.performClick()
        assertNull("chỉ nghe nhạc", shadowOf(a).nextStartedActivity); assertEquals(View.VISIBLE, a.findViewById<View>(R.id.page_youtube).visibility)
        a.open(R.id.page_home); PlaybackSettings.setVideo(app, true); idle()
        a.findViewById<View>(R.id.home_play).performClick(); idle()
        assertNull("bấm phát không mở toàn màn hình", shadowOf(a).nextStartedActivity)
        NowPlaying.play(); idle(); art.performClick()
        assertEquals("com.nhaceq.app.VideoActivity", shadowOf(a).nextStartedActivity.component!!.className)
        c.pause().stop().destroy(); service.destroy()
    }
}
