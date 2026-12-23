package com.nhaceq.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Build;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.media3.common.C;
import androidx.media3.common.Player;
import androidx.media3.common.Tracks;
import androidx.media3.datasource.DataSpec;
import androidx.media3.session.MediaSessionService;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ApplicationProvider;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.nhaceq.app.eq.EqPresets;
import com.nhaceq.app.eq.EqStore;
import com.nhaceq.app.yt.YoutubeDataSource;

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

import java.time.Duration;
import java.util.function.BooleanSupplier;

/** Chạy trên framework Android 6.0 (API 23) mô phỏng. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 23)
public class Android6Test {
    private ServiceController<PlayerService> service;

    @Before
    public void connectPlayerService() {
        // Robolectric tạo Application mới cho mỗi test nên singleton cũng phải tạo lại
        ReflectionHelpers.setStaticField(EqStore.class, "instance", null);
        ReflectionHelpers.setStaticField(TrackStore.class, "instance", null);
        ReflectionHelpers.setStaticField(YoutubeModel.class, "instance", null);
        ReflectionHelpers.setStaticField(com.nhaceq.app.yt.GoogleAccount.class, "instance", null);
        service = Robolectric.buildService(PlayerService.class).create();
        Application app = ApplicationProvider.getApplicationContext();
        ComponentName name = new ComponentName(app, PlayerService.class);
        shadowOf(app).setComponentNameAndServiceForBindService(name,
                service.get().onBind(new Intent(MediaSessionService.SERVICE_INTERFACE)));
    }

    @After
    public void destroyPlayerService() {
        service.destroy();
    }

    private Activity host;

    /** Tab YouTube trong một Activity thường, giống như trong AutoCar. */
    private YoutubePage openTab() {
        host = Robolectric.buildActivity(Activity.class).setup().get();
        YoutubePage page = new YoutubePage(host, host.findViewById(android.R.id.content));
        page.start();
        return page;
    }

    private int visibility(int id) {
        return host.findViewById(id).getVisibility();
    }

    private String text(int id) {
        return ((TextView) host.findViewById(id)).getText().toString();
    }

    @Test
    public void allScreensOpen() {
        assertEquals(23, Build.VERSION.SDK_INT);
        assertNotNull(Robolectric.buildActivity(LoginActivity.class).setup().get().findViewById(R.id.code));
        assertNotNull(Robolectric.buildActivity(PlayerActivity.class).setup().get().findViewById(R.id.seek));
        assertNotNull(Robolectric.buildActivity(VideoActivity.class).setup().get().findViewById(R.id.video));
    }

    @Test
    public void homeHasOneHorizontalRowPerList() {
        TrackStore.get(ApplicationProvider.getApplicationContext()).addRecent(new Track("id1", "Bài một", "Ca sĩ", "", 100));
        YoutubePage page = openTab();
        ViewGroup rows = host.findViewById(R.id.yt_rows);
        String[] titles = {"Gợi ý cho bạn", "Thịnh hành", "Playlist", "Nghe gần đây", "Yêu thích"};
        assertEquals(titles.length, rows.getChildCount());
        for (int i = 0; i < titles.length; i++) {
            View row = rows.getChildAt(i);
            assertEquals(titles[i], ((TextView) row.findViewById(R.id.yt_row_title)).getText().toString());
            RecyclerView list = row.findViewById(R.id.yt_row_list);
            assertTrue(list.getLayoutManager().canScrollHorizontally());
        }
        // Chưa đăng nhập: hàng playlist mời đăng nhập; chưa thích bài nào: ẩn hàng Yêu thích
        View signIn = rows.getChildAt(2).findViewById(R.id.yt_action);
        assertEquals(View.VISIBLE, signIn.getVisibility());
        signIn.performClick();
        assertEquals(LoginActivity.class.getName(),
                shadowOf(host).getNextStartedActivity().getComponent().getClassName());
        assertEquals(View.VISIBLE, rows.getChildAt(3).getVisibility());
        assertEquals(View.GONE, rows.getChildAt(4).getVisibility());

        assertFalse(page.back());
        rows.getChildAt(3).findViewById(R.id.yt_row_all).performClick();
        assertEquals("Nghe gần đây", text(R.id.yt_heading));
        assertEquals(View.VISIBLE, visibility(R.id.yt_list));
        assertTrue(page.back());
        assertEquals(View.VISIBLE, visibility(R.id.yt_home));
        host.findViewById(R.id.yt_search).performClick();
        assertEquals(View.VISIBLE, visibility(R.id.yt_search_bar));
        assertTrue(page.back());
        assertEquals(View.GONE, visibility(R.id.yt_search_bar));
    }

    @Test
    public void tappingTrackSendsWholeListToService() throws Exception {
        TrackStore store = TrackStore.get(ApplicationProvider.getApplicationContext());
        store.addRecent(new Track("id2", "Bài hai", "Ca sĩ", "", 100));
        store.addRecent(new Track("id1", "Bài một", "Ca sĩ", "", 100));
        YoutubePage page = openTab();
        waitFor(() -> page.controller != null);
        page.onClick(YoutubeModel.Page.RECENT, 1);
        Player player = service.get().onGetSession(null).getPlayer();
        waitFor(() -> player.getMediaItemCount() == 2);
        assertEquals("id2", player.getCurrentMediaItem().mediaId);
        assertEquals("nhaceq:id2",
                player.getCurrentMediaItem().localConfiguration.uri.toString());
        assertTrue(player.getPlayWhenReady());
        waitFor(() -> visibility(R.id.yt_mini) == View.VISIBLE);
        assertEquals("Bài hai", text(R.id.yt_mini_title));
        assertEquals("Bài hai", NowPlaying.track().title);

        page.show(YoutubeModel.Page.QUEUE);
        TrackAdapter queue = (TrackAdapter) ((RecyclerView) host.findViewById(R.id.yt_list)).getAdapter();
        waitFor(() -> queue.getItemCount() == 2);
        NowPlaying.pause();
        assertFalse(player.getPlayWhenReady());
        page.stop();
        assertNull(page.controller);
    }

    /** Đổi giao diện ngày đêm tạo lại màn hình: trang đang mở và danh sách phải còn nguyên. */
    @Test
    public void reopenedTabKeepsPage() {
        TrackStore.get(ApplicationProvider.getApplicationContext()).addRecent(new Track("id1", "Bài một", "Ca sĩ", "", 100));
        YoutubePage page = openTab();
        page.show(YoutubeModel.Page.RECENT);
        page.stop();
        openTab();
        assertEquals("Nghe gần đây", text(R.id.yt_heading));
        assertEquals(1, ((RecyclerView) host.findViewById(R.id.yt_list)).getAdapter().getItemCount());
    }

    /** Tìm thật rồi bấm kết quả thứ hai: hàng đợi phải là bài đó và các bài liên quan. */
    @Test
    public void tappingSearchResultQueuesRelatedTracks() throws Exception {
        assumeTrue(Boolean.getBoolean("live"));
        PlaybackSettings.setVideo(ApplicationProvider.getApplicationContext(), false);
        YoutubePage page = openTab();
        waitFor(() -> page.controller != null);
        // Hai hàng ngang đầu tự tải khi mở tab
        ViewGroup rows = host.findViewById(R.id.yt_rows);
        for (int i = 0; i < 2; i++) {
            RecyclerView row = rows.getChildAt(i).findViewById(R.id.yt_row_list);
            waitFor(() -> row.getAdapter().getItemCount() > 5);
        }
        host.findViewById(R.id.yt_search).performClick();
        ((TextView) host.findViewById(R.id.yt_input)).setText("lạc trôi");
        host.findViewById(R.id.yt_go).performClick();
        TrackAdapter adapter = (TrackAdapter) ((RecyclerView) host.findViewById(R.id.yt_list)).getAdapter();
        waitFor(() -> adapter.getItemCount() > 3);
        String chosen = adapter.tracks().get(1).id;
        page.onClick(YoutubeModel.Page.SEARCH, 1);
        Player player = service.get().onGetSession(null).getPlayer();
        waitFor(() -> player.getMediaItemCount() > 5);
        assertEquals(chosen, player.getMediaItemAt(0).mediaId);
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (int i = 0; i < player.getMediaItemCount(); i++) {
            assertTrue(ids.add(player.getMediaItemAt(i).mediaId));
        }
    }

    @Test
    public void tappingTrackOpensFullscreenOnlyInVideoMode() throws Exception {
        Application app = ApplicationProvider.getApplicationContext();
        TrackStore.get(app).addRecent(new Track("id1", "Bài một", "Ca sĩ", "", 100));
        YoutubePage page = openTab();
        waitFor(() -> page.controller != null);

        PlaybackSettings.setVideo(app, false);
        page.onClick(YoutubeModel.Page.RECENT, 0);
        assertNull(shadowOf(host).getNextStartedActivity());

        PlaybackSettings.setVideo(app, true);
        page.onClick(YoutubeModel.Page.RECENT, 0);
        assertEquals(VideoActivity.class.getName(),
                shadowOf(host).getNextStartedActivity().getComponent().getClassName());
        Player player = service.get().onGetSession(null).getPlayer();
        waitFor(() -> player.getMediaItemCount() == 1 && player.getPlayWhenReady());
    }

    @Test
    public void eqAndSettingsOpenTheSharedPages() {
        openTab();
        host.findViewById(R.id.yt_eq).performClick();
        assertEquals(AppScreens.EQ, shadowOf(host).getNextStartedActivity().getStringExtra(AppScreens.EXTRA));
        host.findViewById(R.id.yt_settings).performClick();
        assertEquals(AppScreens.SETTINGS, shadowOf(host).getNextStartedActivity().getStringExtra(AppScreens.EXTRA));
        PlayerActivity player = Robolectric.buildActivity(PlayerActivity.class).setup().get();
        player.findViewById(R.id.eq_button).performClick();
        assertEquals(AppScreens.EQ, shadowOf(player).getNextStartedActivity().getStringExtra(AppScreens.EXTRA));
    }

    /** Bấm Back khi đang xem video: hình phải tắt ngay trong onPause, trước khi khung hình bị gỡ. */
    @Test
    public void backFromFullscreenStopsPictureFirstAndKeepsPlaying() throws Exception {
        Player player = service.get().onGetSession(null).getPlayer();
        player.setMediaItem(new Track("id1", "Bài một", "", "", 100).toMediaItem().buildUpon()
                .setUri(YoutubeDataSource.uriFor("id1")).build());
        player.setPlayWhenReady(true);
        ActivityController<VideoActivity> screen = Robolectric.buildActivity(VideoActivity.class).setup();
        waitFor(() -> screen.get().controller != null);
        assertFalse(videoDisabled(player));
        screen.get().getOnBackPressedDispatcher().onBackPressed();
        assertTrue(screen.get().isFinishing());
        screen.pause();
        assertTrue(videoDisabled(player));
        assertNull(screen.get().<androidx.media3.ui.PlayerView>findViewById(R.id.video).getPlayer());
        screen.stop().destroy();
        shadowOf(android.os.Looper.getMainLooper()).idle();
        assertTrue(player.getPlayWhenReady());
        assertEquals(1, player.getMediaItemCount());
    }

    /** Android 6: không bao giờ chuyển bộ giải mã đang chạy sang khung hình khác. */
    @Test
    public void decoderIsClosedInsteadOfSwitchingSurface() {
        java.util.ArrayList<androidx.media3.exoplayer.Renderer> out = new java.util.ArrayList<>();
        new PlayerService.EqRenderersFactory(service.get()).buildVideoRenderers(service.get(), 0,
                androidx.media3.exoplayer.mediacodec.MediaCodecSelector.DEFAULT, false,
                new android.os.Handler(android.os.Looper.getMainLooper()),
                new androidx.media3.exoplayer.video.VideoRendererEventListener() { }, 5000, out);
        assertEquals(1, out.size());
        SafeVideoRenderer renderer = (SafeVideoRenderer) out.get(0);
        assertTrue(renderer.codecNeedsSetOutputSurfaceWorkaround("OMX.MTK.VIDEO.DECODER.AVC"));
        assertFalse(renderer.shouldUsePlaceholderSurface(null));
    }

    @Test
    public void diagSurvivesASuddenDeath() throws Exception {
        java.io.File file = new java.io.File(ApplicationProvider.<Application>getApplicationContext().getFilesDir(), "diag-test.txt");
        Diag.keep(file);
        Diag.note("rời video: tắt hình");
        Diag.keep(file); // như khi app mở lại
        java.util.List<String> lines = Diag.lines();
        assertEquals(2, lines.size());
        assertTrue(lines.get(0).endsWith("rời video: tắt hình"));
        assertTrue(lines.get(1).endsWith("— app mở lại —"));
    }

    @Test
    public void settingsPanelFitsInAPlainActivity() {
        host = Robolectric.buildActivity(Activity.class).setup().get();
        SettingsPanel panel = new SettingsPanel(host, host.findViewById(android.R.id.content));
        panel.refresh();
        ((android.widget.RadioGroup) host.findViewById(R.id.modes)).check(R.id.mode_video);
        assertTrue(PlaybackSettings.isVideo(host));
        ((ViewGroup) host.findViewById(R.id.qualities)).getChildAt(0).performClick();
        assertEquals(PlaybackSettings.QUALITIES[0], PlaybackSettings.quality(host));
        host.findViewById(R.id.download_folder).performClick();
        assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, shadowOf(host).getNextStartedActivity().getAction());
    }

    @Test
    public void screensFollowDayAndNightButVideoStaysDark() {
        YoutubePage.setNight(false);
        assertEquals(0xFFF4F6FA, Robolectric.buildActivity(LoginActivity.class).setup().get().getColor(R.color.yt_background));
        assertEquals(0xFF0F1317, Robolectric.buildActivity(VideoActivity.class).setup().get().getColor(R.color.yt_background));
        YoutubePage.setNight(true);
        assertEquals(0xFF0F1317, Robolectric.buildActivity(LoginActivity.class).setup().get().getColor(R.color.yt_background));
    }

    /** Mở luồng thật ở cả hai chế độ rồi bấm Home: nhạc phải phát tiếp, hình phải ngừng. */
    @Test
    public void switchesModeAndKeepsPlayingAfterHome() throws Exception {
        assumeTrue(Boolean.getBoolean("live"));
        Application app = ApplicationProvider.getApplicationContext();
        PlaybackSettings.setVideo(app, false);
        Player player = service.get().onGetSession(null).getPlayer();
        player.setMediaItem(new Track("KIvToUOc2Tc", "SUPERCAR", "Sơn Tùng M-TP", "", 173)
                .toMediaItem().buildUpon().setUri(YoutubeDataSource.uriFor("KIvToUOc2Tc")).build());
        player.prepare();
        player.play();
        waitFor(() -> hasTrack(player, C.TRACK_TYPE_AUDIO));
        assertFalse(hasTrack(player, C.TRACK_TYPE_VIDEO));

        ActivityController<PlayerActivity> screen =
                Robolectric.buildActivity(PlayerActivity.class).setup();
        waitFor(() -> screen.get().controller != null);
        ((ChipGroup) screen.get().findViewById(R.id.modes)).check(R.id.mode_video);
        waitFor(() -> hasTrack(player, C.TRACK_TYPE_VIDEO) && hasTrack(player, C.TRACK_TYPE_AUDIO));
        assertEquals("KIvToUOc2Tc", player.getCurrentMediaItem().mediaId);
        assertEquals(View.VISIBLE, screen.get().findViewById(R.id.video_frame).getVisibility());
        waitFor(() -> !videoDisabled(player));

        screen.pause().stop();
        waitFor(() -> videoDisabled(player));
        assertTrue(player.getPlayWhenReady());
        assertEquals(1, player.getMediaItemCount());

        screen.restart().start().resume();
        waitFor(() -> !videoDisabled(player));
        PlaybackSettings.setVideo(app, false);
    }

    private static void drag(View view, float fromY, float toY) {
        view.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 200, fromY, 0));
        for (int i = 1; i <= 4; i++) {
            view.dispatchTouchEvent(MotionEvent.obtain(0, i * 20, MotionEvent.ACTION_MOVE, 200,
                    fromY + (toY - fromY) * i / 4, 0));
        }
        view.dispatchTouchEvent(MotionEvent.obtain(0, 100, MotionEvent.ACTION_UP, 200, toY, 0));
    }

    @Test
    public void fullscreenGesturesShowToolbarAndSuggestions() throws Exception {
        VideoActivity activity = Robolectric.buildActivity(VideoActivity.class).setup().get();
        View touch = activity.findViewById(R.id.touch);
        View toolbar = activity.findViewById(R.id.toolbar);
        View suggestions = activity.findViewById(R.id.suggestions);
        drag(touch, 50, 250); // vuốt xuống
        assertEquals(View.GONE, toolbar.getVisibility());
        drag(touch, 200, 200); // chạm
        assertEquals(View.VISIBLE, toolbar.getVisibility());
        assertEquals(View.GONE, suggestions.getVisibility());
        drag(touch, 50, 250);
        drag(touch, 250, 50); // vuốt lên
        assertEquals(View.VISIBLE, toolbar.getVisibility());
        assertEquals(View.VISIBLE, suggestions.getVisibility());
        activity.getOnBackPressedDispatcher().onBackPressed();
        assertEquals(View.GONE, suggestions.getVisibility());
        assertFalse(activity.isFinishing());
    }

    @Test
    public void choosingFullscreenSuggestionPlaysItAndKeepsQueue() throws Exception {
        assumeTrue(Boolean.getBoolean("live"));
        Player player = service.get().onGetSession(null).getPlayer();
        for (String id : new String[]{"KIvToUOc2Tc", "L9igl6Q7LM4"}) {
            player.addMediaItem(new Track(id, id, "", "", 0).toMediaItem().buildUpon()
                    .setUri(YoutubeDataSource.uriFor(id)).build());
        }
        VideoActivity activity = Robolectric.buildActivity(VideoActivity.class).setup().get();
        waitFor(() -> activity.controller != null
                && activity.controller.getMediaItemCount() == 2);
        drag(activity.findViewById(R.id.touch), 250, 50);
        RecyclerView list = activity.findViewById(R.id.suggestions_list);
        waitFor(() -> list.getAdapter().getItemCount() > 5);
        list.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(136, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 800, 136);
        String chosen = ((TrackAdapter) list.getAdapter()).tracks().get(0).id;
        list.getChildAt(0).performClick();
        waitFor(() -> player.getMediaItemCount() == 3);
        waitFor(() -> player.getCurrentMediaItem().mediaId.equals(chosen));
        assertEquals("L9igl6Q7LM4", player.getMediaItemAt(2).mediaId);
        assertTrue(player.getPlayWhenReady());
    }

    private static boolean videoDisabled(Player player) {
        return player.getTrackSelectionParameters().disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO);
    }

    private static boolean hasTrack(Player player, int type) {
        for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
            if (group.getType() == type) {
                return true;
            }
        }
        return false;
    }

    private static void waitFor(BooleanSupplier condition) throws InterruptedException {
        for (int i = 0; i < 400 && !condition.getAsBoolean(); i++) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50));
            Thread.sleep(50);
        }
        assertTrue(condition.getAsBoolean());
    }

    @Test
    public void eqSettingsAreSaved() {
        Application app = ApplicationProvider.getApplicationContext();
        EqStore store = EqStore.get(app);
        store.update(store.config().withGains(EqPresets.gains(1)).withTreble(-6));
        assertEquals(1, EqPresets.match(store.config()));
        assertEquals(7, app.getSharedPreferences("eq", 0).getFloat("band0", 0), 0);
        assertEquals(-6, app.getSharedPreferences("eq", 0).getFloat("treble", 0), 0);
    }

    @Test
    public void stutteringVideoLowersQuality() {
        Application app = ApplicationProvider.getApplicationContext();
        androidx.media3.exoplayer.ExoPlayer player = new androidx.media3.exoplayer.ExoPlayer.Builder(app).build();
        PlaybackSettings.setVideo(app, true);
        SmoothVideo smooth = new SmoothVideo(app, player);
        smooth.onDroppedVideoFrames(null, 50, 2000); // vừa mở bài, chưa tính
        assertEquals(360, PlaybackSettings.quality(app));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6));
        smooth.onDroppedVideoFrames(null, 50, 20_000); // lác đác
        assertEquals(360, PlaybackSettings.quality(app));
        smooth.onDroppedVideoFrames(null, 50, 2000);
        assertEquals(240, PlaybackSettings.quality(app));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6));
        smooth.onDroppedVideoFrames(null, 50, 2000);
        assertEquals(240, PlaybackSettings.quality(app));
        PlaybackSettings.setVideo(app, false);
        player.release();
    }

    @Test
    public void favoritesAreStored() {
        TrackStore store = TrackStore.get(Robolectric.buildActivity(LoginActivity.class).get());
        Track track = new Track("abc", "Tên bài", "Ca sĩ", "https://example.com/a.jpg", 200);
        assertTrue(store.toggleFavorite(track));
        assertTrue(store.isFavorite("abc"));
        Track restored = Track.fromMediaItem(track.toMediaItem());
        assertEquals("Tên bài", restored.title);
        assertEquals(200, restored.durationSeconds);
        assertFalse(store.toggleFavorite(track));
    }

    @Test
    public void readsWholeSongAcrossChunks() throws Exception {
        assumeTrue(Boolean.getBoolean("live"));
        YoutubeDataSource source = (YoutubeDataSource) new YoutubeDataSource.Factory().createDataSource();
        long started = System.nanoTime();
        long length = source.open(new DataSpec(YoutubeDataSource.uriFor("L9igl6Q7LM4")));
        byte[] song = new byte[(int) length];
        byte[] buffer = new byte[65536];
        int total = 0;
        int count;
        while ((count = source.read(buffer, 0, buffer.length)) != C.RESULT_END_OF_INPUT) {
            System.arraycopy(buffer, 0, song, total, count);
            total += count;
        }
        source.close();
        assertEquals(length, total);
        System.out.println("Tải trọn " + total + " byte trong "
                + (System.nanoTime() - started) / 1_000_000 + " ms");

        // Tua vào giữa bài phải cho đúng dữ liệu
        long middle = length / 2;
        assertEquals(length - middle, source.open(new DataSpec.Builder()
                .setUri(YoutubeDataSource.uriFor("L9igl6Q7LM4")).setPosition(middle).build()));
        count = source.read(buffer, 0, 1000);
        for (int i = 0; i < count; i++) {
            assertEquals(song[(int) middle + i], buffer[i]);
        }
        source.close();
    }
}
