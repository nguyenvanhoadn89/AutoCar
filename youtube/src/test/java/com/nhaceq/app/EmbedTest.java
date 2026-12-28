package com.nhaceq.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Looper;
import android.view.ViewGroup;
import android.webkit.WebView;

import androidx.media3.common.Player;
import androidx.media3.session.MediaSessionService;
import androidx.test.core.app.ApplicationProvider;

import com.nhaceq.app.yt.Youtube;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.util.Arrays;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** YouTube chặn lấy luồng: chuyển sang trình phát nhúng chính thức, hàng đợi giữ nguyên. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 23)
public class EmbedTest {
    private ServiceController<PlayerService> service;
    private Player player;

    @Before
    public void create() {
        ReflectionHelpers.setStaticField(com.nhaceq.app.eq.EqStore.class, "instance", null);
        ReflectionHelpers.setStaticField(TrackStore.class, "instance", null);
        service = Robolectric.buildService(PlayerService.class).create();
        Application app = ApplicationProvider.getApplicationContext();
        shadowOf(app).setComponentNameAndServiceForBindService(new ComponentName(app, PlayerService.class),
                service.get().onBind(new Intent(MediaSessionService.SERVICE_INTERFACE)));
        player = ReflectionHelpers.getStaticField(NowPlaying.class, "player");
        player.setMediaItems(Arrays.asList(track("a"), track("b"), track("c")));
    }

    private static androidx.media3.common.MediaItem track(String id) {
        return new Track(id, "Bài " + id, "", "", 100).toMediaItem().buildUpon()
                .setUri(com.nhaceq.app.yt.YoutubeDataSource.uriFor(id)).build();
    }

    @After
    public void destroy() {
        service.destroy();
    }

    private static void waitFor(BooleanSupplier done) throws InterruptedException {
        for (int i = 0; i < 300 && !done.getAsBoolean(); i++) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(20);
        }
        assertTrue(done.getAsBoolean());
    }

    @Test
    public void playsQueueAndObeysCarControls() throws Exception {
        ActivityController<EmbedActivity> screen = Robolectric.buildActivity(EmbedActivity.class).setup();
        EmbedPlayer a = screen.get().player;
        waitFor(() -> ReflectionHelpers.getField(a, "controller") != null);
        WebView web = (WebView) screen.get().<ViewGroup>findViewById(R.id.yt_embed).getChildAt(0);
        a.onReady();
        assertEquals("load('a', 0)", shadowOf(web).getLastEvaluatedJavascript());
        a.onState(1, 42, 200);
        assertTrue(NowPlaying.isPlaying());
        assertTrue(NowPlaying.usesSystemEq());
        assertEquals(42_000, NowPlaying.positionMs());
        assertEquals(200_000, NowPlaying.durationMs());

        NowPlaying.pause(); // có cuộc gọi
        assertEquals("player.pauseVideo()", shadowOf(web).getLastEvaluatedJavascript());
        a.onState(2, 42, 200);
        assertFalse(NowPlaying.isPlaying());
        NowPlaying.play();
        assertEquals("player.playVideo()", shadowOf(web).getLastEvaluatedJavascript());

        a.onState(0, 200, 200); // hết bài
        waitFor(() -> "load('b', 0)".equals(shadowOf(web).getLastEvaluatedJavascript()));
        a.onError(150); // chủ kênh không cho nhúng
        waitFor(() -> "load('c', 0)".equals(shadowOf(web).getLastEvaluatedJavascript()));
        NowPlaying.previous();
        waitFor(() -> "load('b', 0)".equals(shadowOf(web).getLastEvaluatedJavascript()));

        a.onState(1, 30, 200);
        screen.pause().stop(); // rời màn hình: dừng nhưng nhớ chỗ đang nghe
        waitFor(() -> player.getCurrentPosition() == 30_000);
        assertEquals("b", player.getCurrentMediaItem().mediaId);
        assertFalse(NowPlaying.isPlaying());
        assertTrue(screen.get().isFinishing());
    }

    /** Lỗi đã biết của WebView Android 5/6: phát video không ảnh bìa thì nó gọi getWidth() trên ảnh rỗng và văng app. */
    @Test
    public void givesTheVideoAPosterSoWebViewDoesNotCrash() throws Exception {
        ActivityController<EmbedActivity> screen = Robolectric.buildActivity(EmbedActivity.class).setup();
        EmbedPlayer a = screen.get().player;
        waitFor(() -> ReflectionHelpers.getField(a, "controller") != null);
        WebView web = (WebView) screen.get().<ViewGroup>findViewById(R.id.yt_embed).getChildAt(0);
        android.graphics.Bitmap poster = shadowOf(web).getWebChromeClient().getDefaultVideoPoster();
        assertTrue("phải có ảnh bìa, nếu không WebView văng", poster != null && poster.getWidth() > 0);
    }

    /** Trang mở được nhưng bài không chạy: phải đóng lại và báo, không quay vòng mãi. */
    @Test
    public void officialPlayerThatNeverStartsIsClosed() throws Exception {
        ActivityController<EmbedActivity> screen = Robolectric.buildActivity(EmbedActivity.class).setup();
        EmbedPlayer a = screen.get().player;
        waitFor(() -> ReflectionHelpers.getField(a, "controller") != null);
        a.onReady();
        a.onState(3, 0, 0);
        assertTrue(NowPlaying.isPlaying());
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(26));
        assertTrue(screen.get().isFinishing());
        assertFalse(NowPlaying.isPlaying());
    }

    @Test
    public void blockedSongOpensOfficialPlayerInsteadOfSkipping() throws Exception {
        Set<String> blocked = ReflectionHelpers.getStaticField(Youtube.class, "BLOCKED");
        blocked.add("a");
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        PlayerConnection connection = new PlayerConnection(host, new PlayerConnection.Callback() {
            @Override
            public void onConnected(androidx.media3.session.MediaController controller) {
            }

            @Override
            public void onPlayerChanged() {
            }
        });
        connection.start();
        waitFor(() -> ReflectionHelpers.getField(connection, "controller") != null);
        assertNull(shadowOf(host).getNextStartedActivity());
        Player.Listener listener = ReflectionHelpers.getField(connection, "listener");
        listener.onPlayerError(new androidx.media3.common.PlaybackException("chặn", null, 2000));
        assertEquals(EmbedActivity.class.getName(),
                shadowOf(host).getNextStartedActivity().getComponent().getClassName());
        connection.stop();
    }

    @Test
    public void blockedStreamFallsBackToOfficialPlayer() throws Exception {
        // Không thêm vào BLOCKED: mô phỏng 403 luồng phát đã hết cách, Rescue không còn thử lại
        Set<String> blocked = ReflectionHelpers.getStaticField(Youtube.class, "BLOCKED");
        blocked.remove("a");
        ReflectionHelpers.setStaticField(Rescue.class, "retrying", "");
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        PlayerConnection connection = new PlayerConnection(host, new PlayerConnection.Callback() {
            @Override
            public void onConnected(androidx.media3.session.MediaController controller) {
            }

            @Override
            public void onPlayerChanged() {
            }
        });
        connection.start();
        waitFor(() -> ReflectionHelpers.getField(connection, "controller") != null);
        assertNull(shadowOf(host).getNextStartedActivity());
        Player.Listener listener = ReflectionHelpers.getField(connection, "listener");
        listener.onPlayerError(new androidx.media3.common.PlaybackException("403", null, 2004));
        assertEquals(EmbedActivity.class.getName(),
                shadowOf(host).getNextStartedActivity().getComponent().getClassName());
        connection.stop();
    }
}
