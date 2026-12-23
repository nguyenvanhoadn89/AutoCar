package com.nhaceq.app;

import android.content.Context;
import android.content.SharedPreferences;

/** Chế độ phát (video hoặc chỉ nghe nhạc) và chất lượng video. */
public final class PlaybackSettings {
    public static final int[] QUALITIES = {240, 360, 480, 720};
    private static final int DEFAULT_QUALITY = 360;

    private PlaybackSettings() {
    }

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("playback", Context.MODE_PRIVATE);
    }

    public static boolean isVideo(Context context) {
        return prefs(context).getBoolean("video", false);
    }

    public static void setVideo(Context context, boolean video) {
        prefs(context).edit().putBoolean("video", video).apply();
    }

    /** Chiều cao video tối đa, tính bằng điểm ảnh. */
    public static int quality(Context context) {
        return prefs(context).getInt("quality", DEFAULT_QUALITY);
    }

    public static void setQuality(Context context, int quality) {
        prefs(context).edit().putInt("quality", quality).apply();
    }

    /** Hạ một bậc khi máy hoặc mạng không theo kịp; false nếu đã ở mức thấp nhất. */
    static boolean lowerQuality(Context context) {
        int current = quality(context);
        for (int i = QUALITIES.length - 1; i >= 0; i--) {
            if (QUALITIES[i] < current) {
                setQuality(context, QUALITIES[i]);
                return true;
            }
        }
        return false;
    }
}
