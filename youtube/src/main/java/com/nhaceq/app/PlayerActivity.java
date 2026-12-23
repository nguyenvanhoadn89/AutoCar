package com.nhaceq.app;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;

import androidx.annotation.OptIn;
import androidx.media3.common.MediaItem;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.ui.PlayerView;

import com.bumptech.glide.Glide;
import com.google.android.material.chip.ChipGroup;

/** Màn hình đang phát. */
@OptIn(markerClass = UnstableApi.class)
public final class PlayerActivity extends PlayerScreen {
    private PlayerControls controls;
    private PlayerView video;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.yt_activity_player);
        controls = new PlayerControls(this);
        video = findViewById(R.id.video);
        ChipGroup modes = findViewById(R.id.modes);
        modes.check(PlaybackSettings.isVideo(this) ? R.id.mode_video : R.id.mode_audio);
        modes.setOnCheckedStateChangeListener((group, ids) -> {
            PlaybackSettings.setVideo(this, group.getCheckedChipId() == R.id.mode_video);
            showMode();
        });
        findViewById(R.id.fullscreen).setOnClickListener(
                v -> startActivity(new Intent(this, VideoActivity.class)));
        findViewById(R.id.back).setOnClickListener(v -> finish());
        showMode();
    }

    @Override
    protected PlayerView videoView() {
        return video;
    }

    private void showMode() {
        boolean isVideo = PlaybackSettings.isVideo(this);
        findViewById(R.id.video_frame).setVisibility(isVideo ? View.VISIBLE : View.GONE);
        findViewById(R.id.artwork).setVisibility(isVideo ? View.GONE : View.VISIBLE);
        video.setKeepScreenOn(isVideo);
    }

    @Override
    protected void onStart() {
        super.onStart();
        controls.start();
    }

    @Override
    protected void onStop() {
        controls.stop();
        super.onStop();
    }

    @Override
    protected void onPlayerChanged() {
        controls.update();
        MediaItem item = controller == null ? null : controller.getCurrentMediaItem();
        if (item != null) {
            Glide.with(this).load(Track.fromMediaItem(item).thumbnail).fitCenter()
                    .placeholder(R.drawable.yt_artwork_placeholder)
                    .error(R.drawable.yt_artwork_placeholder)
                    .into((ImageView) findViewById(R.id.artwork));
        }
    }
}