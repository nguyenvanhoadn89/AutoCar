package com.nhaceq.app.eq;

import java.util.ArrayDeque;

/**
 * Đổi âm thanh thành độ cao các cột nhạc (0..1), trầm bên trái, bổng bên phải. Phần tĩnh nhận tiếng của trình phát trong
 * app: luồng âm thanh ghi vào, luồng giao diện đọc ra đúng lúc loa phát tới.
 */
public final class Spectrum {
    public static final int BARS = 16;
    public static final int SIZE = 1024;
    private static final double LOW = 50;
    private static final double HIGH = 14_000;

    private final float[] window = new float[SIZE];
    private final float[] re = new float[SIZE];
    private final float[] im = new float[SIZE];

    public Spectrum() {
        for (int i = 0; i < SIZE; i++) {
            window[i] = (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * i / SIZE));
        }
    }

    /** [mono]: {@link #SIZE} mẫu trong khoảng -1..1. */
    public float[] levels(float[] mono, int rate) {
        for (int i = 0; i < SIZE; i++) {
            re[i] = mono[i] * window[i];
            im[i] = 0;
        }
        fft();
        float[] bars = new float[BARS];
        double ratio = Math.pow(HIGH / LOW, 1.0 / BARS);
        int last = 0;
        for (int b = 0; b < BARS; b++) {
            double from = LOW * Math.pow(ratio, b);
            int first = Math.max(last + 1, (int) Math.round(from * SIZE / rate)); // hai cột trầm không dùng chung một tần số
            last = Math.min(SIZE / 2 - 1, Math.max(first, (int) Math.round(from * ratio * SIZE / rate) - 1));
            double peak = 0;
            for (int i = first; i <= last; i++) {
                peak = Math.max(peak, Math.hypot(re[i], im[i]) * 4 / SIZE); // sóng sin to nhất cho ra 1
            }
            // Tiếng bổng của nhạc luôn nhỏ hơn tiếng trầm: nâng dần để cột nào cũng nhảy
            double db = 20 * Math.log10(peak + 1e-9) + 20.0 * b / (BARS - 1);
            bars[b] = (float) Math.min(1, Math.max(0, (db + 50) / 45));
        }
        return bars;
    }

    private void fft() {
        for (int i = 1, j = 0; i < SIZE; i++) {
            int bit = SIZE >> 1;
            for (; (j & bit) != 0; bit >>= 1) {
                j ^= bit;
            }
            j ^= bit;
            if (i < j) {
                float t = re[i];
                re[i] = re[j];
                re[j] = t;
            }
        }
        for (int len = 2; len <= SIZE; len <<= 1) {
            double angle = -2 * Math.PI / len;
            for (int n = 0; n < len / 2; n++) {
                float c = (float) Math.cos(angle * n);
                float s = (float) Math.sin(angle * n);
                for (int a = n; a < SIZE; a += len) {
                    int b = a + len / 2;
                    float x = re[b] * c - im[b] * s;
                    float y = re[b] * s + im[b] * c;
                    re[b] = re[a] - x;
                    im[b] = im[a] - y;
                    re[a] += x;
                    im[a] += y;
                }
            }
        }
    }

    // --- Tiếng của trình phát trong app ---

    /** Chỉ tính khi có màn hình đang vẽ cột nhạc. */
    public static volatile boolean active;
    /** Tiếng nằm chờ trong bộ đệm của loa bao lâu mới nghe thấy. */
    public static volatile long delayMs = 250;
    private static final long STALE_MS = 300;
    private static final ArrayDeque<float[]> WAITING = new ArrayDeque<>();
    private static final ArrayDeque<Long> TIMES = new ArrayDeque<>();
    private static float[] current;
    private static long currentAt;

    private final float[] block = new float[SIZE];
    private int filled;

    /** Gọi trên luồng âm thanh, mỗi lần một mẫu đã trộn về một kênh. */
    void add(float sample, int rate) {
        block[filled++] = sample;
        if (filled == SIZE) {
            filled = 0;
            offer(levels(block, rate), System.nanoTime() / 1_000_000 + delayMs);
        }
    }

    static synchronized void offer(float[] bars, long at) {
        WAITING.add(bars);
        TIMES.add(at);
        while (WAITING.size() > 100) {
            WAITING.poll();
            TIMES.poll();
        }
    }

    /** Cột nhạc của tiếng đang nghe thấy, null nếu không có tiếng. [now]: mili giây của System.nanoTime. */
    public static synchronized float[] heard(long now) {
        while (!TIMES.isEmpty() && TIMES.peek() <= now) {
            currentAt = TIMES.poll();
            current = WAITING.poll();
        }
        return current != null && now - currentAt < STALE_MS ? current : null;
    }

    static synchronized void clear() {
        WAITING.clear();
        TIMES.clear();
        current = null;
    }
}
