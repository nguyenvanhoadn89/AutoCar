package com.nhaceq.app;

import android.net.Uri;
import android.os.Bundle;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;

import org.json.JSONException;
import org.json.JSONObject;

/** Một bài nhạc trên YouTube (id là mã video) hoặc trong ổ đĩa (id là địa chỉ file://). */
public final class Track {
    private static final String EXTRA_MIX = "mix";

    public final String id;
    public final String title;
    public final String artist;
    public final String thumbnail;
    public final long durationSeconds;

    public Track(String id, String title, String artist, String thumbnail, long durationSeconds) {
        this.id = id;
        this.title = title;
        this.artist = artist;
        this.thumbnail = thumbnail;
        this.durationSeconds = durationSeconds;
    }

    public boolean isLocal() {
        return isLocal(id);
    }

    static boolean isLocal(String id) {
        return id.startsWith("file:");
    }

    public MediaItem toMediaItem() {
        MediaMetadata.Builder metadata = new MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setIsPlayable(true)
                .setIsBrowsable(false);
        if (durationSeconds > 0) {
            metadata.setDurationMs(durationSeconds * 1000);
        }
        if (!thumbnail.isEmpty()) {
            metadata.setArtworkUri(Uri.parse(thumbnail));
        }
        return new MediaItem.Builder().setMediaId(id).setMediaMetadata(metadata.build()).build();
    }

    /** Như {@link #toMediaItem()}, nhưng hết bài sẽ tự phát tiếp các bài liên quan. */
    public MediaItem toMixItem() {
        MediaItem item = toMediaItem();
        Bundle extras = new Bundle();
        extras.putBoolean(EXTRA_MIX, true);
        return item.buildUpon().setMediaMetadata(
                item.mediaMetadata.buildUpon().setExtras(extras).build()).build();
    }

    static boolean isMixItem(MediaItem item) {
        return item.mediaMetadata.extras != null && item.mediaMetadata.extras.getBoolean(EXTRA_MIX);
    }

    public static Track fromMediaItem(MediaItem item) {
        MediaMetadata m = item.mediaMetadata;
        return new Track(item.mediaId,
                m.title == null ? "" : m.title.toString(),
                m.artist == null ? "" : m.artist.toString(),
                m.artworkUri == null ? "" : m.artworkUri.toString(),
                m.durationMs == null ? 0 : m.durationMs / 1000);
    }

    JSONObject toJson() throws JSONException {
        return new JSONObject().put("id", id).put("title", title).put("artist", artist)
                .put("thumbnail", thumbnail).put("duration", durationSeconds);
    }

    static Track fromJson(JSONObject o) {
        return new Track(o.optString("id"), o.optString("title"), o.optString("artist"),
                o.optString("thumbnail"), o.optLong("duration"));
    }

    public static String formatTime(long seconds) {
        long h = seconds / 3600;
        long m = seconds / 60 % 60;
        long s = seconds % 60;
        return h > 0 ? String.format(java.util.Locale.ROOT, "%d:%02d:%02d", h, m, s)
                : String.format(java.util.Locale.ROOT, "%d:%02d", m, s);
    }
}