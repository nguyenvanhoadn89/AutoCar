package com.nhaceq.app;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;
import androidx.media3.common.util.UnstableApi;

import com.nhaceq.app.yt.Youtube;
import com.nhaceq.app.yt.YoutubeDataSource;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Tự nối các bài liên quan khi hàng đợi sắp hết, giống danh sách Mix của YouTube. Chỉ áp dụng cho hàng
 * đợi bắt đầu từ một bài lẻ, xem {@link Track#toMixItem()}.
 */
@OptIn(markerClass = UnstableApi.class)
final class AutoPlay implements Player.Listener {
    interface Loader {
        /** Các bài liên quan tới id, bỏ những bài trong exclude. */
        List<Track> load(String id, Set<String> exclude) throws Exception;
    }

    /** Nối thêm khi còn ít hơn ngần này bài phía sau. */
    private static final int MIN_AHEAD = 3;
    private static final int MAX_FAILURES = 5;
    private static final long RETRY_MS = 10_000;

    private final Player player;
    private final Loader loader;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable check = this::extendIfNeeded;
    private boolean loading;
    private int failures;

    AutoPlay(Player player, Loader loader) {
        this.player = player;
        this.loader = loader;
    }

    @Override
    public void onEvents(@NonNull Player player, @NonNull Player.Events events) {
        if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
            failures = 0;
        }
        if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION,
                Player.EVENT_REPEAT_MODE_CHANGED, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)) {
            extendIfNeeded();
        }
    }

    void release() {
        executor.shutdownNow();
        main.removeCallbacksAndMessages(null);
    }

    private void extendIfNeeded() {
        main.removeCallbacks(check);
        if (loading || failures >= MAX_FAILURES || !needsMore()) {
            return;
        }
        loading = true;
        String seed = lastId();
        Set<String> queued = queuedIds();
        executor.execute(() -> {
            List<Track> found;
            try {
                found = loader.load(seed, queued);
            } catch (Exception e) {
                android.util.Log.w("AutoPlay", "Không tải được bài liên quan", e);
                found = new ArrayList<>();
            }
            List<Track> tracks = found;
            main.post(() -> onLoaded(seed, tracks));
        });
    }

    private void onLoaded(String seed, List<Track> tracks) {
        loading = false;
        if (!needsMore() || !seed.equals(lastId())) {
            extendIfNeeded(); // hàng đợi đã đổi trong lúc tải
            return;
        }
        Set<String> queued = queuedIds();
        List<MediaItem> items = new ArrayList<>();
        for (Track track : tracks) {
            if (queued.add(track.id)) {
                items.add(track.toMixItem().buildUpon()
                        .setUri(YoutubeDataSource.uriFor(track.id)).build());
            }
        }
        if (items.isEmpty()) {
            failures++;
            main.postDelayed(check, RETRY_MS);
            return;
        }
        failures = 0;
        // Bài cuối đã hết hoặc không phát được trong lúc chờ: chuyển ngay sang bài mới
        boolean stuck = player.getPlaybackState() == Player.STATE_ENDED
                || player.getPlayerError() != null
                && player.getPlayerError().getCause() instanceof Youtube.UnavailableException
                && !(player.getPlayerError().getCause() instanceof Youtube.BlockedException);
        player.addMediaItems(items);
        if (stuck && player.hasNextMediaItem()) {
            player.seekToNextMediaItem();
            player.prepare();
        }
    }

    private boolean needsMore() {
        if (player.getRepeatMode() != Player.REPEAT_MODE_OFF || !isMix()) {
            return false;
        }
        Timeline timeline = player.getCurrentTimeline();
        int index = player.getCurrentMediaItemIndex();
        for (int i = 0; i < MIN_AHEAD; i++) {
            index = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF,
                    player.getShuffleModeEnabled());
            if (index == C.INDEX_UNSET) {
                return true;
            }
        }
        return false;
    }

    private boolean isMix() {
        for (int i = 0; i < player.getMediaItemCount(); i++) {
            if (Track.isMixItem(player.getMediaItemAt(i))) {
                return true;
            }
        }
        return false;
    }

    private String lastId() {
        int count = player.getMediaItemCount();
        return count == 0 ? "" : player.getMediaItemAt(count - 1).mediaId;
    }

    private Set<String> queuedIds() {
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < player.getMediaItemCount(); i++) {
            ids.add(player.getMediaItemAt(i).mediaId);
        }
        return ids;
    }
}