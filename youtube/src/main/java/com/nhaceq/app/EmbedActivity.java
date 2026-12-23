package com.nhaceq.app;

import android.os.Bundle;
import android.widget.TextView;

import androidx.annotation.OptIn;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.media3.common.util.UnstableApi;

/** {@link EmbedPlayer} toàn màn hình, thay cho màn hình video của app khi YouTube chặn lấy luồng. */
@OptIn(markerClass = UnstableApi.class)
public final class EmbedActivity extends PlayerScreen {
    EmbedPlayer player;

    @Override
    protected void onCreate(Bundle saved) {
        getDelegate().setLocalNightMode(AppCompatDelegate.MODE_NIGHT_YES);
        super.onCreate(saved);
        setContentView(R.layout.yt_activity_embed);
        findViewById(R.id.yt_embed_close).setOnClickListener(v -> finish());
        findViewById(R.id.yt_embed_next).setOnClickListener(v -> NowPlaying.next());
        findViewById(R.id.yt_embed_previous).setOnClickListener(v -> NowPlaying.previous());
        player = new EmbedPlayer(this, findViewById(R.id.yt_embed), this::finish);
    }

    @Override
    protected void onPlayerChanged() {
        Track track = NowPlaying.track();
        if (track != null) {
            this.<TextView>findViewById(R.id.yt_embed_title).setText(track.title);
        }
    }

    @Override
    protected void onStop() {
        player.close();
        finish();
        super.onStop();
    }
}
