package com.nhaceq.app;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.C;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaController;
import androidx.media3.ui.PlayerView;

/** Màn hình có kết nối tới {@link PlayerService} trong lúc đang hiển thị. */
@OptIn(markerClass = UnstableApi.class)
public abstract class PlayerScreen extends AppCompatActivity {
    /** Null khi chưa kết nối xong. */
    @Nullable
    protected MediaController controller;
    private final DownloadPermission downloads = new DownloadPermission(this);
    private boolean resumed;

    private final PlayerConnection connection =
            new PlayerConnection(this, new PlayerConnection.Callback() {
                @Override
                public void onConnected(MediaController connected) {
                    controller = connected;
                    attachVideo();
                }

                @Override
                public void onPlayerChanged() {
                    PlayerScreen.this.onPlayerChanged();
                }
            });

    protected void download(Track track) {
        downloads.download(track);
    }

    @Override
    public void onRequestPermissionsResult(int request, @NonNull String[] permissions,
            @NonNull int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        downloads.onResult(request, results);
    }

    /** Khung hiển thị video của màn hình này, null nếu không có. */
    @Nullable
    protected PlayerView videoView() {
        return null;
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        attachVideo();
    }

    @Override
    protected void onPause() {
        // Nhả khung hình ở onPause để màn hình kế tiếp nhận được ngay, không giành nhau
        resumed = false;
        if (videoView() != null) {
            videoView().setPlayer(null);
            setVideoEnabled(false);
        }
        super.onPause();
    }

    private void attachVideo() {
        if (resumed && controller != null && videoView() != null) {
            videoView().setPlayer(controller);
            setVideoEnabled(true);
        }
    }

    private void setVideoEnabled(boolean enabled) {
        if (controller != null) {
            controller.setTrackSelectionParameters(controller.getTrackSelectionParameters()
                    .buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !enabled).build());
        }
    }

    /** Cập nhật giao diện theo trạng thái trình phát. */
    protected abstract void onPlayerChanged();

    @Override
    protected void onStart() {
        super.onStart();
        connection.start();
    }

    @Override
    protected void onStop() {
        controller = null;
        connection.stop();
        super.onStop();
    }

    protected void togglePlay() {
        PlayerConnection.toggle(controller);
    }

    protected boolean showsPause() {
        return PlayerConnection.showsPause(controller);
    }
}
