package com.nhaceq.app.eq;

/** Các mẫu EQ dựng sẵn, thứ tự băng theo {@link EqConfig#FREQUENCIES}. */
public final class EqPresets {
    public static final String[] NAMES = {
            "Phẳng", "Bass mạnh", "Treble sáng", "Pop", "Rock", "Ballad / Bolero",
            "EDM", "Hip-hop", "Jazz", "Cổ điển", "Giọng hát", "Loa nhỏ"
    };

    private static final float[][] GAINS = {
            {0, 0, 0, 0, 0, 0, 0, 0, 0, 0},
            {7, 6, 5, 3, 1, 0, 0, 0, 0, 0},
            {0, 0, 0, 0, 0, 1, 2, 4, 5, 6},
            {-1, 0, 2, 3, 4, 3, 1, 0, 0, 1},
            {5, 4, 3, 1, -1, -1, 1, 3, 4, 4},
            {1, 2, 2, 1, 0, 1, 3, 2, 1, 1},
            {6, 5, 3, 0, -2, 0, 1, 3, 4, 5},
            {6, 5, 3, 2, -1, -1, 1, 1, 2, 3},
            {3, 2, 1, 2, -1, -1, 0, 1, 2, 3},
            {4, 3, 2, 1, -1, -1, 0, 2, 3, 3},
            {-3, -2, -1, 1, 3, 4, 4, 3, 1, 0},
            {-6, -3, 3, 4, 2, 0, 1, 2, 3, 2},
    };

    private EqPresets() {
    }

    public static float[] gains(int preset) {
        return GAINS[preset].clone();
    }

    /** Trả về chỉ số mẫu khớp với cấu hình, hoặc -1 nếu là tuỳ chỉnh. */
    public static int match(EqConfig config) {
        for (int i = 0; i < GAINS.length; i++) {
            if (config.sameGains(GAINS[i])) {
                return i;
            }
        }
        return -1;
    }
}