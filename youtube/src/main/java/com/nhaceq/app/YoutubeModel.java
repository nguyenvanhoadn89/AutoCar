package com.nhaceq.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.Nullable;

import com.nhaceq.app.yt.GoogleAccount;
import com.nhaceq.app.yt.Youtube;

import org.schabi.newpipe.extractor.exceptions.ReCaptchaException;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Các danh sách tải từ mạng và trang đang mở của tab YouTube. Sống theo tiến trình vì màn hình được tạo lại mỗi khi
 * đổi giao diện ngày và đêm. Chỉ dùng từ luồng giao diện.
 */
final class YoutubeModel {
    enum Page { HOME, SEARCH, SUGGESTIONS, TRENDING, PLAYLISTS, PLAYLIST, RECENT, FAVORITES, QUEUE }

    /** Danh sách tải dần. loadId tăng mỗi lượt để bỏ qua kết quả cũ. */
    static final class Feed {
        private volatile int loadId;
        /** Cách tải lại từ đầu, và số lần tự tải lại đã hỏng liên tiếp. */
        @Nullable
        private SourceFactory factory;
        private int failures;
        private long loadedAt;
        @Nullable
        private Youtube.Source source;
        boolean loading;
        boolean failed;
        /** Lý do cụ thể của Google; null thì coi là lỗi mạng. */
        @Nullable
        String reason;
        List<Track> tracks = new ArrayList<>();

        void clear() {
            loadId++;
            source = null;
            loading = false;
            failed = false;
            tracks = new ArrayList<>();
        }

        boolean isUntouched() {
            return source == null && !loading && !failed;
        }
    }

    interface Listener {
        /** added là các bài vừa nối thêm vào cuối, null nếu cả danh sách đã đổi. */
        void onFeedChanged(Feed feed, @Nullable List<Track> added);

        void onLoadMoreFailed();
    }

    interface SourceFactory {
        Youtube.Source create() throws Exception;
    }

    /** Đầu xe có thể chạy nhiều ngày liền: gợi ý và bảng xếp hạng cũ hơn mức này thì tải lại khi mở tab. */
    private static final long STALE_MS = 3 * 60 * 60 * 1000;
    /** Mạng trên xe chập chờn và YouTube đôi khi trả trang lỗi: thử lại ngay vài lần trước khi báo lỗi. */
    private static final long[] QUICK_RETRY_MS = {1_000, 3_000};
    /** Đã báo lỗi thì vẫn tự thử lại, thưa dần, khi màn hình còn mở. */
    private static final long[] SLOW_RETRY_MS = {10_000, 20_000, 40_000, 60_000};
    /** YouTube đang chặn vì quá nhiều yêu cầu thì đừng hỏi dồn. */
    private static final long BLOCKED_RETRY_MS = 5 * 60_000;
    @Nullable
    private static YoutubeModel instance;

    final Feed suggestions = new Feed();
    final Feed trending = new Feed();
    final Feed playlists = new Feed();
    final Feed playlist = new Feed();
    final Feed search = new Feed();
    final GoogleAccount account;
    final TrackStore store;

    Page page = Page.HOME;
    boolean vietnam = true;
    /** Từ khoá đang tìm. */
    String query = "";
    @Nullable
    Track openPlaylist;
    @Nullable
    Listener listener;

    private final ExecutorService executor = Executors.newFixedThreadPool(4);
    private final Handler main = new Handler(Looper.getMainLooper());

    private YoutubeModel(Context context) {
        account = GoogleAccount.get(context);
        store = TrackStore.get(context);
    }

    static YoutubeModel get(Context context) {
        if (instance == null) {
            instance = new YoutubeModel(context.getApplicationContext());
        }
        return instance;
    }

    /** Tải những hàng của trang đầu chưa có hoặc đã cũ. */
    void refreshHome() {
        long now = SystemClock.elapsedRealtime();
        if (needsLoad(suggestions, now)) {
            loadSuggestions();
        }
        if (needsLoad(trending, now)) {
            loadTrending();
        }
        if (!account.isSignedIn()) {
            playlists.clear();
            playlist.clear();
            openPlaylist = null;
            if (page == Page.PLAYLIST) {
                page = Page.HOME;
            }
        } else if (needsLoad(playlists, now)) {
            loadPlaylists();
        }
        for (Feed feed : new Feed[]{playlist, search}) {
            if (feed.failed && !feed.loading && feed.factory != null) {
                load(feed, feed.factory, true);
            }
        }
    }

    private static boolean needsLoad(Feed feed, long now) {
        return feed.isUntouched() || feed.failed && !feed.loading || feed.source != null && !feed.loading && now - feed.loadedAt > STALE_MS;
    }

    void loadSuggestions() {
        List<String> ids = new ArrayList<>();
        for (Track track : store.recent()) {
            ids.add(track.id);
        }
        load(suggestions, () -> new Youtube.Suggestions(ids), true);
    }

    void loadTrending() {
        loadTrending(true);
    }

    /** keepOld là false khi vừa đổi sang bảng xếp hạng khác. */
    void loadTrending(boolean keepOld) {
        boolean chart = vietnam;
        load(trending, () -> Youtube.chart(chart), keepOld);
    }

    void loadPlaylists() {
        load(playlists, account::playlists, true);
    }

    void loadPlaylist() {
        if (openPlaylist != null) {
            String id = openPlaylist.id;
            load(playlist, () -> account.playlistItems(id), false);
        }
    }

    void loadSearch(String text, String filter) {
        query = text;
        load(search, () -> Youtube.search(text, filter), false);
    }

    /** keepOld: vẫn hiện danh sách cũ cho tới khi có danh sách mới. */
    void load(Feed feed, SourceFactory factory, boolean keepOld) {
        feed.failures = 0;
        reload(feed, factory, keepOld);
    }

    private void reload(Feed feed, SourceFactory factory, boolean keepOld) {
        if (keepOld && !feed.tracks.isEmpty()) {
            feed.loadId++;
        } else {
            feed.clear();
        }
        feed.factory = factory;
        feed.loading = true;
        if (feed.tracks.isEmpty()) {
            notifyChanged(feed, null);
        }
        fetch(feed, factory, true);
    }

    void loadMore(Feed feed) {
        Youtube.Source source = feed.source;
        if (source == null || feed.loading || !source.hasMore()) {
            return;
        }
        feed.loading = true;
        fetch(feed, () -> source, false);
    }

    private void fetch(Feed feed, SourceFactory factory, boolean first) {
        int id = feed.loadId;
        executor.execute(() -> {
            for (int attempt = 0; id == feed.loadId; attempt++) {
                try {
                    Youtube.Source source = factory.create();
                    List<Track> page = source.nextPage();
                    main.post(() -> onPage(feed, id, source, page, first));
                    return;
                } catch (Exception | LinkageError e) {
                    if (attempt >= QUICK_RETRY_MS.length || !worthQuickRetry(e)) {
                        main.post(() -> onFailed(feed, id, e, first));
                        return;
                    }
                    android.util.Log.w("YoutubeModel", "Tải danh sách hỏng, thử lại", e);
                    SystemClock.sleep(QUICK_RETRY_MS[attempt]);
                }
            }
        });
    }

    private static boolean worthQuickRetry(Throwable e) {
        return e instanceof Exception && !(e instanceof ReCaptchaException)
                && !(e instanceof GoogleAccount.SignedOutException) && !(e instanceof GoogleAccount.ApiException);
    }

    private void onPage(Feed feed, int id, Youtube.Source source, List<Track> page, boolean first) {
        if (id != feed.loadId) {
            return;
        }
        feed.source = source;
        feed.loading = false;
        feed.failures = 0;
        if (first) {
            feed.loadedAt = SystemClock.elapsedRealtime();
            feed.tracks = new ArrayList<>(page);
        } else {
            feed.tracks.addAll(page);
        }
        notifyChanged(feed, first ? null : page);
    }

    private void onFailed(Feed feed, int id, Throwable e, boolean first) {
        if (id != feed.loadId) {
            return;
        }
        android.util.Log.e("YoutubeModel", "Không tải được danh sách", e);
        Diag.note("không tải được danh sách YouTube", e);
        feed.loading = false;
        if (!first) {
            if (listener != null) {
                listener.onLoadMoreFailed();
            }
            return;
        }
        if (feed.tracks.isEmpty()) {
            feed.failed = true;
            feed.reason = e instanceof GoogleAccount.ApiException ? e.getMessage() : null;
            notifyChanged(feed, null);
        }
        if (e instanceof LinkageError || e instanceof GoogleAccount.SignedOutException) {
            return; // tự thử lại cũng vô ích
        }
        long delay = e instanceof ReCaptchaException ? BLOCKED_RETRY_MS
                : SLOW_RETRY_MS[Math.min(feed.failures, SLOW_RETRY_MS.length - 1)];
        feed.failures++;
        main.postDelayed(() -> {
            // Màn hình đã đóng thì thôi, lúc mở lại refreshHome() sẽ tải
            if (id == feed.loadId && !feed.loading && listener != null) {
                reload(feed, feed.factory, true);
            }
        }, delay);
    }
    private void notifyChanged(Feed feed, @Nullable List<Track> added) {
        if (listener != null) {
            listener.onFeedChanged(feed, added);
        }
    }
}
