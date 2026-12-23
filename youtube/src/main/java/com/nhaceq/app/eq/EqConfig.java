package com.nhaceq.app.eq;

import java.util.Arrays;

/** Cấu hình EQ bất biến, an toàn khi chuyển giữa luồng giao diện và luồng âm thanh. */
public final class EqConfig {
    public static final int[] FREQUENCIES = {31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000};
    public static final int BANDS = FREQUENCIES.length;
    /** Biên độ tối đa mỗi băng, dB. */
    public static final float MAX_GAIN = 12f;

    public final boolean enabled;
    private final float[] gains;
    /** Khuếch đại chung, -12..12 dB. */
    public final float preamp;
    /** Tăng trầm (low-shelf 100 Hz), 0..12 dB. */
    public final float bass;
    /** Tăng giảm cao (high-shelf 6 kHz), -12..12 dB. */
    public final float treble;
    /** Mở rộng âm trường stereo, 0..1. */
    public final float width;

    public EqConfig(boolean enabled, float[] gains, float preamp, float bass, float treble,
            float width) {
        if (gains.length != BANDS) {
            throw new IllegalArgumentException("Cần " + BANDS + " băng tần");
        }
        this.enabled = enabled;
        this.gains = new float[BANDS];
        for (int i = 0; i < BANDS; i++) {
            this.gains[i] = clamp(gains[i], -MAX_GAIN, MAX_GAIN);
        }
        this.preamp = clamp(preamp, -MAX_GAIN, MAX_GAIN);
        this.bass = clamp(bass, 0, MAX_GAIN);
        this.treble = clamp(treble, -MAX_GAIN, MAX_GAIN);
        this.width = clamp(width, 0, 1);
    }

    public static EqConfig flat() {
        return new EqConfig(true, new float[BANDS], 0, 0, 0, 0);
    }

    public float gain(int band) {
        return gains[band];
    }

    public float[] gains() {
        return gains.clone();
    }

    public boolean sameGains(float[] other) {
        return Arrays.equals(gains, other);
    }

    public EqConfig withEnabled(boolean value) {
        return new EqConfig(value, gains, preamp, bass, treble, width);
    }

    public EqConfig withGains(float[] value) {
        return new EqConfig(enabled, value, preamp, bass, treble, width);
    }

    public EqConfig withPreamp(float value) {
        return new EqConfig(enabled, gains, value, bass, treble, width);
    }

    public EqConfig withBass(float value) {
        return new EqConfig(enabled, gains, preamp, value, treble, width);
    }

    public EqConfig withTreble(float value) {
        return new EqConfig(enabled, gains, preamp, bass, value, width);
    }

    public EqConfig withWidth(float value) {
        return new EqConfig(enabled, gains, preamp, bass, treble, value);
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}