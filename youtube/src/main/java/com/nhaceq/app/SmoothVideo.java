package com.nhaceq.app;

import android.content.Context;
import android.os.SystemClock;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.media3.common.C;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.analytics.AnalyticsListener;

/** Theo dõi video bị giật hoặc phải dừng chờ mạng, rồi tự hạ độ nét một bậc. */
@UnstableApi
final class SmoothVideo implements AnalyticsListener {
    /** Bỏ hơn 1/5 số hình (tính theo 30 hình/giây) là thấy giật rõ. */
    private static final double MAX_DROPPED_PER_SECOND = 6;
    private static final int MAX_STALLS = 2;
    private static final long STALL_WINDOW_MS = 60_000;
    /** Vừa mở bài hoặc vừa tua thì chờ là bình thường. */
    private static final long SETTLE_MS = 5_000;

    private final Context context;
    private final Player player;
    private long settledAt;
    private long firstStallAt;
    private int stalls;
    private boolean wasPlaying;

    SmoothVideo(Context context, Player player) {
        this.context = context;
        this.player = player;
        restart();
    }

    private void restart() {
        settledAt = SystemClock.elapsedRealtime() + SETTLE_MS;
        stalls = 0;
        wasPlaying = false;
    }

    private boolean watching() {
        return PlaybackSettings.isVideo(context) && SystemClock.elapsedRealtime() >= settledAt
                && !player.getTrackSelectionParameters().disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO);
    }

    @Override
    public void onDroppedVideoFrames(@NonNull EventTime time, int dropped, long elapsedMs) {
        if (watching() && elapsedMs > 0 && dropped * 1000.0 / elapsedMs > MAX_DROPPED_PER_SECOND) {
            lower();
        }
    }

    @Override
    public void onPositionDiscontinuity(@NonNull EventTime time, @NonNull Player.PositionInfo from,
            @NonNull Player.PositionInfo to, int reason) {
        restart();
    }

    @Override
    public void onPlaybackStateChanged(@NonNull EventTime time, int state) {
        if (state == Player.STATE_READY) {
            wasPlaying = true;
        } else if (state == Player.STATE_BUFFERING && wasPlaying && watching()) {
            wasPlaying = false;
            long now = SystemClock.elapsedRealtime();
            if (stalls == 0 || now - firstStallAt > STALL_WINDOW_MS) {
                stalls = 0;
                firstStallAt = now;
            }
            if (++stalls >= MAX_STALLS) {
                lower();
            }
        }
    }

    @Override
    public void onAudioSinkError(@NonNull EventTime time, @NonNull Exception e) {
        Diag.note("loa của Android báo lỗi", e);
    }

    private void lower() {
        restart();
        // PlayerService tự mở lại bài ở đúng vị trí khi độ nét đổi
        if (PlaybackSettings.lowerQuality(context)) {
            Toast.makeText(context, context.getString(R.string.yt_quality_lowered,
                    PlaybackSettings.quality(context)), Toast.LENGTH_LONG).show();
        }
    }
}
