package com.nhaceq.app;

import android.content.Context;

import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaController;

import java.util.ArrayList;
import java.util.List;

/** Phát các bài trong ổ đĩa bằng {@link PlayerService}, nhờ vậy dùng chung EQ và chạy nền được. */
@OptIn(markerClass = UnstableApi.class)
public final class LocalPlayer {
    private final PlayerConnection connection;
    @Nullable
    private MediaController controller;
    /** Lệnh phát bấm trước khi kết nối xong. */
    @Nullable
    private Runnable waiting;

    public LocalPlayer(Context context) {
        connection = new PlayerConnection(context, new PlayerConnection.Callback() {
            @Override
            public void onConnected(MediaController connected) {
                controller = connected;
                if (waiting != null) {
                    waiting.run();
                    waiting = null;
                }
            }

            @Override
            public void onPlayerChanged() {
            }
        });
    }

    public void start() {
        connection.start();
    }

    public void stop() {
        controller = null;
        connection.stop();
    }

    public void play(List<Track> tracks, int index) {
        waiting = () -> {
            List<MediaItem> items = new ArrayList<>(tracks.size());
            for (Track track : tracks) {
                items.add(track.toMediaItem());
            }
            controller.setMediaItems(items, index, C.TIME_UNSET);
            controller.prepare();
            controller.play();
        };
        if (controller != null) {
            waiting.run();
            waiting = null;
        }
    }
}
