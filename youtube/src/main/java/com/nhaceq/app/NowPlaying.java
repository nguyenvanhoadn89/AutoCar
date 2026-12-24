package com.nhaceq.app;

import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;

import com.bumptech.glide.Glide;

/** Bài đang mở trong trình phát của app (YouTube hoặc ổ đĩa), cho Trang chính, trang Nhạc và phím vô lăng của AutoCar. Chỉ dùng từ luồng giao diện. */
@OptIn(markerClass = UnstableApi.class)
public final class NowPlaying {
    @Nullable
    private static Player player;
    @Nullable
    private static Runnable listener;

    private static final Player.Listener EVENTS = new Player.Listener() {
        @Override
        public void onEvents(@NonNull Player from, @NonNull Player.Events events) {
            changed();
        }
    };

    /** Trình phát nhúng của YouTube, dùng khi YouTube chặn lấy luồng. Hàng đợi vẫn nằm ở {@link PlayerService}. */
    interface Embed {
        boolean isPlaying();

        long positionMs();

        long durationMs();

        void play();

        void pause();
    }

    @Nullable
    private static Embed embed;

    private NowPlaying() {
    }

    static void setEmbed(@Nullable Embed value) {
        embed = value;
        changed();
    }

    /** Ghi thẳng vào trình phát: lệnh qua MediaController bị bỏ nếu ngắt kết nối ngay sau đó. */
    static void remember(long positionMs) {
        if (player != null) {
            player.seekTo(positionMs);
        }
    }

    /**
     * Bật hoặc tắt phần hình. Ghi thẳng vào trình phát: lệnh qua MediaController tới sau lúc khung hình đã bị gỡ,
     * bộ giải mã còn chạy mà mất khung hình.
     */
    static void showVideo(boolean show) {
        if (player != null) {
            player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !show).build());
        }
    }

    /** Tiếng đi thẳng ra Android nên phải chỉnh bằng EQ hệ thống, không phải EQ trong trình phát. */
    public static boolean usesSystemEq() {
        return embed != null;
    }

    /** Hạ tiếng nhạc trong lúc đọc chỉ đường. Trình phát nhúng không chỉnh được nên giữ nguyên. */
    public static void duck(boolean on) {
        if (player != null) {
            player.setVolume(on ? 0.25f : 1f);
        }
    }

    /** {@link PlayerService} gọi khi tạo và khi huỷ (null) trình phát. */
    static void attach(@Nullable Player value) {
        if (player != null) {
            player.removeListener(EVENTS);
        }
        player = value;
        if (value != null) {
            value.addListener(EVENTS);
        }
        changed();
    }

    public static void setListener(@Nullable Runnable value) {
        listener = value;
    }

    static void changed() {
        if (listener != null) {
            listener.run();
        }
    }

    @Nullable
    public static Track track() {
        MediaItem item = player == null ? null : player.getCurrentMediaItem();
        return item == null ? null : Track.fromMediaItem(item);
    }

    /** Đặt ảnh bìa bài đang mở; bài không có ảnh thì để trống. */
    public static void showArt(ImageView view) {
        Track track = track();
        if (track == null || track.thumbnail.isEmpty()) {
            Glide.with(view.getContext().getApplicationContext()).clear(view);
            return;
        }
        Glide.with(view.getContext().getApplicationContext()).load(track.thumbnail).centerCrop().into(view);
    }

    /** Đang phát hoặc đang tải đệm để phát. */
    public static boolean isPlaying() {
        return embed != null ? embed.isPlaying() : PlayerConnection.showsPause(player);
    }

    public static long positionMs() {
        if (embed != null) {
            return embed.positionMs();
        }
        return player == null ? 0 : Math.max(0, player.getCurrentPosition());
    }

    public static long durationMs() {
        if (embed != null && embed.durationMs() > 0) {
            return embed.durationMs();
        }
        if (player == null) {
            return 0;
        }
        long duration = player.getDuration();
        Track track = track();
        // Chưa mở được luồng: dùng thời lượng từ kết quả tìm kiếm
        return duration != C.TIME_UNSET ? duration : track == null ? 0 : track.durationSeconds * 1000;
    }

    public static void toggle() {
        if (embed == null) {
            PlayerConnection.toggle(player);
        } else if (embed.isPlaying()) {
            embed.pause();
        } else {
            embed.play();
        }
    }

    public static void play() {
        if (!isPlaying()) {
            toggle();
        }
    }

    public static void pause() {
        if (embed != null) {
            embed.pause();
        } else if (player != null) {
            player.pause();
        }
    }

    public static void next() {
        if (player != null) {
            player.seekToNext();
        }
    }

    public static void previous() {
        if (player != null && embed != null) {
            player.seekToPreviousMediaItem();
        } else if (player != null) {
            player.seekToPrevious();
        }
    }
}
