package com.nhaceq.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;

import com.nhaceq.app.yt.HttpDownloader;
import com.nhaceq.app.yt.Youtube;

import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Bài YouTube bị lỗi hoặc quay vòng quá lâu: xin địa chỉ mới, đổi cách tải rồi phát tiếp; hết cách thì dừng và báo rõ. */
@UnstableApi
final class Rescue implements Player.Listener {
    static final long STUCK_MS = 40_000;
    private static final long CHECK_MS = 5_000;
    private static final int MAX_ATTEMPTS = 3;
    /** Lỗi cách nhau xa thì coi là chuyện khác, ví dụ xe vừa đổi trạm sóng. */
    private static final long WINDOW_MS = 180_000;

    /** Các bài đang tải theo khúc thay cho HLS. */
    private static final Set<String> PROGRESSIVE = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private static volatile String retrying = "";

    private final Context context;
    private final Player player;
    private final Runnable reload;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable check = this::check;
    private String id = "";
    private int attempts;
    private long startedAt;
    private long progress = -1;
    private long progressAt;

    Rescue(Context context, Player player, Runnable reload) {
        this.context = context;
        this.player = player;
        this.reload = reload;
    }

    static boolean usesHls(String id) {
        return !PROGRESSIVE.contains(id);
    }

    /** Đang tự thử lại nên chưa phải lúc báo lỗi cho người dùng. */
    static boolean isRetrying(String id) {
        return retrying.equals(id);
    }

    void release() {
        main.removeCallbacksAndMessages(null);
        retrying = "";
    }

    @Nullable
    private String currentId() {
        MediaItem item = player.getCurrentMediaItem();
        return item == null || Track.isLocal(item.mediaId) ? null : item.mediaId;
    }

    /** false nếu đã hết cách. */
    boolean recover(String why) {
        String current = currentId();
        if (current == null) {
            return false;
        }
        long now = SystemClock.elapsedRealtime();
        if (!current.equals(id) || now - startedAt > WINDOW_MS) {
            id = current;
            attempts = 0;
            startedAt = now;
        }
        if (++attempts > MAX_ATTEMPTS) {
            attempts = 0; // người dùng bấm phát lại thì được thử từ đầu
            retrying = "";
            return false;
        }
        retrying = current;
        Youtube.forget(current);
        // Lần lượt đủ bốn cách: đổi IPv4/IPv6, rồi đổi cách tải, rồi đổi lại IPv4/IPv6
        if (attempts != 2) {
            HttpDownloader.switchIpFamily();
        } else if (!PROGRESSIVE.remove(current)) {
            PROGRESSIVE.add(current);
        }
        Diag.note("thử lại lần " + attempts + " bằng " + (usesHls(current) ? "HLS" : "tải theo khúc") + ": " + why);
        progress = -1;
        reload.run();
        return true;
    }

    @Override
    public void onIsPlayingChanged(boolean isPlaying) {
        if (isPlaying) {
            retrying = "";
        }
    }

    @Override
    public void onEvents(@NonNull Player from, @NonNull Player.Events events) {
        if (events.containsAny(Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED,
                Player.EVENT_MEDIA_ITEM_TRANSITION)) {
            progress = -1;
            check();
        }
    }

    private void check() {
        main.removeCallbacks(check);
        if (player.getPlaybackState() != Player.STATE_BUFFERING || !player.getPlayWhenReady() || currentId() == null) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        long reached = player.getCurrentPosition() + player.getTotalBufferedDuration();
        if (reached != progress) {
            progress = reached;
            progressAt = now;
        }
        if (now - progressAt >= STUCK_MS && !recover("quay vòng quá " + STUCK_MS / 1000 + " giây")) {
            Diag.note("dừng vì không tải được bài");
            player.stop();
            Toast.makeText(context, R.string.yt_error_playback, Toast.LENGTH_LONG).show();
            return;
        }
        main.postDelayed(check, CHECK_MS);
    }
}
