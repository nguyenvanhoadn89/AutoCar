package com.nhaceq.app;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ImageButton;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaController;

/** Tên bài, thanh tua và các nút điều khiển, dùng chung cho màn hình đang phát và toàn màn hình. */
@OptIn(markerClass = UnstableApi.class)
final class PlayerControls {
    private final PlayerScreen screen;
    private final SeekBar seek;
    private final TextView position;
    private final TextView duration;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            updatePosition();
            handler.postDelayed(this, 500);
        }
    };
    private boolean dragging;

    PlayerControls(PlayerScreen screen) {
        this.screen = screen;
        seek = screen.findViewById(R.id.seek);
        position = screen.findViewById(R.id.position);
        duration = screen.findViewById(R.id.duration);
        screen.findViewById(R.id.eq_button).setOnClickListener(
                v -> AppScreens.open(screen, AppScreens.EQ));
        screen.findViewById(R.id.play).setOnClickListener(v -> screen.togglePlay());
        onClick(R.id.next, Player::seekToNext);
        onClick(R.id.previous, Player::seekToPrevious);
        onClick(R.id.shuffle, c -> c.setShuffleModeEnabled(!c.getShuffleModeEnabled()));
        onClick(R.id.repeat, c -> {
            int mode = c.getRepeatMode();
            c.setRepeatMode(mode == Player.REPEAT_MODE_OFF ? Player.REPEAT_MODE_ALL
                    : mode == Player.REPEAT_MODE_ALL ? Player.REPEAT_MODE_ONE
                    : Player.REPEAT_MODE_OFF);
        });
        onClick(R.id.favorite, c -> {
            MediaItem item = c.getCurrentMediaItem();
            if (item != null) {
                TrackStore.get(screen).toggleFavorite(Track.fromMediaItem(item));
                update();
            }
        });
        onClick(R.id.download, c -> {
            MediaItem item = c.getCurrentMediaItem();
            if (item != null) {
                screen.download(Track.fromMediaItem(item));
            }
        });
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser) {
                    position.setText(Track.formatTime(progress / 1000));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
                dragging = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                dragging = false;
                if (screen.controller != null) {
                    screen.controller.seekTo(bar.getProgress());
                }
            }
        });
    }

    private interface Action {
        void run(MediaController controller);
    }

    private void onClick(int id, Action action) {
        screen.findViewById(id).setOnClickListener(v -> {
            if (screen.controller != null) {
                action.run(screen.controller);
            }
        });
    }

    void start() {
        handler.post(tick);
    }

    void stop() {
        handler.removeCallbacks(tick);
    }

    boolean isDragging() {
        return dragging;
    }

    void update() {
        MediaController controller = screen.controller;
        MediaItem item = controller == null ? null : controller.getCurrentMediaItem();
        if (item == null) {
            return;
        }
        Track track = Track.fromMediaItem(item);
        ((TextView) screen.findViewById(R.id.title)).setText(track.title);
        ((TextView) screen.findViewById(R.id.artist)).setText(track.artist);

        boolean pause = screen.showsPause();
        ImageButton play = screen.findViewById(R.id.play);
        play.setImageResource(pause ? R.drawable.yt_ic_pause : R.drawable.yt_ic_play);
        play.setContentDescription(screen.getString(pause ? R.string.yt_pause : R.string.yt_play));
        screen.findViewById(R.id.buffering).setVisibility(
                controller.getPlaybackState() == Player.STATE_BUFFERING && pause
                        ? View.VISIBLE : View.INVISIBLE);

        boolean favorite = TrackStore.get(screen).isFavorite(track.id);
        ImageButton heart = screen.findViewById(R.id.favorite);
        heart.setImageResource(favorite ? R.drawable.yt_ic_heart : R.drawable.yt_ic_heart_outline);
        heart.setActivated(favorite);
        heart.setContentDescription(screen.getString(
                favorite ? R.string.yt_remove_favorite : R.string.yt_add_favorite));

        screen.findViewById(R.id.shuffle).setActivated(controller.getShuffleModeEnabled());
        ImageButton repeat = screen.findViewById(R.id.repeat);
        int mode = controller.getRepeatMode();
        repeat.setActivated(mode != Player.REPEAT_MODE_OFF);
        repeat.setImageResource(mode == Player.REPEAT_MODE_ONE
                ? R.drawable.yt_ic_repeat_one : R.drawable.yt_ic_repeat);
        updatePosition();
    }

    private void updatePosition() {
        MediaController controller = screen.controller;
        if (controller == null || dragging) {
            return;
        }
        long total = controller.getDuration();
        if (total == C.TIME_UNSET) {
            // Chưa mở được luồng: dùng thời lượng từ kết quả tìm kiếm
            MediaItem item = controller.getCurrentMediaItem();
            total = item == null ? 0 : Track.fromMediaItem(item).durationSeconds * 1000;
        }
        long now = Math.max(0, controller.getCurrentPosition());
        seek.setMax((int) total);
        seek.setProgress((int) now);
        seek.setSecondaryProgress((int) controller.getBufferedPosition());
        position.setText(Track.formatTime(now / 1000));
        duration.setText(Track.formatTime(total / 1000));
    }
}