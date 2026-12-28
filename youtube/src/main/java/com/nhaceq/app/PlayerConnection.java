package com.nhaceq.app;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.core.content.ContextCompat;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;

import com.google.common.util.concurrent.ListenableFuture;

import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;

/** Kết nối tới {@link PlayerService} trong lúc màn hình đang hiển thị. */
@OptIn(markerClass = UnstableApi.class)
final class PlayerConnection {
    interface Callback {
        void onConnected(MediaController controller);

        void onPlayerChanged();
    }

    private final Context context;
    private final Callback callback;
    @Nullable
    private MediaController controller;
    @Nullable
    private ListenableFuture<MediaController> pending;

    private final Player.Listener listener = new Player.Listener() {
        @Override
        public void onEvents(@NonNull Player player, @NonNull Player.Events events) {
            callback.onPlayerChanged();
        }

        @Override
        public void onPlayerError(@NonNull PlaybackException error) {
            MediaItem item = controller == null ? null : controller.getCurrentMediaItem();
            if (item != null && !Track.isLocal(item.mediaId)) {
                // Bài YouTube: Rescue còn đang tự thử lại thì chờ, chưa phải lúc dùng trình nhúng
                if (Rescue.isRetrying(item.mediaId)) {
                    return;
                }
                // Bị chặn bot, hoặc phát trực tiếp đã hết cách (thường 403 googlevideo):
                // mở trình phát chính thức của YouTube, vượt được chặn luồng
                if (context instanceof EmbedPlayer.Host) {
                    ((EmbedPlayer.Host) context).openEmbed();
                } else {
                    // Chỉ tới đây khi app đang hiện trên màn hình, nên không che mất app bản đồ
                    context.startActivity(new Intent(context, EmbedActivity.class)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                }
                return;
            }
            Toast.makeText(context, R.string.yt_error_playback, Toast.LENGTH_LONG).show();
        }
    };

    PlayerConnection(Context context, Callback callback) {
        this.context = context;
        this.callback = callback;
    }

    void start() {
        ListenableFuture<MediaController> future = new MediaController.Builder(context,
                new SessionToken(context, new ComponentName(context, PlayerService.class))).buildAsync();
        pending = future;
        future.addListener(() -> {
            if (pending != future) {
                return;
            }
            try {
                controller = future.get();
                controller.addListener(listener);
                callback.onConnected(controller);
                callback.onPlayerChanged();
            } catch (ExecutionException | InterruptedException | CancellationException e) {
                android.util.Log.e("PlayerConnection", "Không kết nối được trình phát", e);
            }
        }, ContextCompat.getMainExecutor(context));
    }

    void stop() {
        if (controller != null) {
            controller.removeListener(listener);
            controller = null;
        }
        if (pending != null) {
            MediaController.releaseFuture(pending);
            pending = null;
        }
    }

    static void toggle(@Nullable Player player) {
        if (player == null) {
            return;
        }
        if (showsPause(player)) {
            player.pause();
            return;
        }
        if (player.getPlaybackState() == Player.STATE_IDLE) {
            player.prepare(); // sau khi gặp lỗi mạng
        } else if (player.getPlaybackState() == Player.STATE_ENDED) {
            player.seekToDefaultPosition();
        }
        player.play();
    }

    /** Nút phát hiển thị "tạm dừng" cả khi đang tải đệm. */
    static boolean showsPause(@Nullable Player player) {
        return player != null && player.getPlayWhenReady()
                && player.getPlaybackState() != Player.STATE_IDLE
                && player.getPlaybackState() != Player.STATE_ENDED;
    }
}
