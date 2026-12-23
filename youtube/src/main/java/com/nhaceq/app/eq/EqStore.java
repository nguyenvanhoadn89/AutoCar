package com.nhaceq.app.eq;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;

/** Cấu hình EQ duy nhất của cả app: nhạc điện thoại và YouTube cùng dùng. Lưu xuống máy và áp dụng ngay vào bộ xử lý âm thanh. */
@OptIn(markerClass = UnstableApi.class)
public final class EqStore {
    private static EqStore instance;

    private final SharedPreferences prefs;
    private final EqAudioProcessor processor = new EqAudioProcessor();
    private EqConfig config;

    private EqStore(Context context) {
        prefs = context.getSharedPreferences("eq", Context.MODE_PRIVATE);
        float[] gains = new float[EqConfig.BANDS];
        for (int i = 0; i < gains.length; i++) {
            gains[i] = prefs.getFloat("band" + i, 0);
        }
        config = new EqConfig(prefs.getBoolean("enabled", true), gains,
                prefs.getFloat("preamp", 0), prefs.getFloat("bass", 0),
                prefs.getFloat("treble", 0), prefs.getFloat("width", 0));
        processor.setConfig(config);
    }

    public static synchronized EqStore get(Context context) {
        if (instance == null) {
            instance = new EqStore(context.getApplicationContext());
        }
        return instance;
    }

    public EqAudioProcessor processor() {
        return processor;
    }

    public EqConfig config() {
        return config;
    }

    public void update(EqConfig value) {
        config = value;
        processor.setConfig(value);
        SharedPreferences.Editor editor = prefs.edit()
                .putBoolean("enabled", value.enabled)
                .putFloat("preamp", value.preamp)
                .putFloat("bass", value.bass)
                .putFloat("treble", value.treble)
                .putFloat("width", value.width);
        for (int i = 0; i < EqConfig.BANDS; i++) {
            editor.putFloat("band" + i, value.gain(i));
        }
        editor.apply();
    }
}