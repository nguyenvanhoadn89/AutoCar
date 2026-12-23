package com.nhaceq.app.eq;

/**
 * Bộ xử lý EQ thuần Java: preamp -> low-shelf -> 10 bộ lọc peaking -> high-shelf -> mở rộng stereo -> limiter.
 * Chỉ dùng từ một luồng (luồng âm thanh).
 */
public final class EqEngine {
    private static final double PEAK_Q = 1.41; // độ rộng ~1 quãng tám
    private static final double LOW_SHELF_HZ = 100;
    private static final double HIGH_SHELF_HZ = 6000;
    private static final int FILTERS = EqConfig.BANDS + 2;
    private static final float CEILING = 0.98f;

    private final int channels;
    private final int sampleRate;
    private final float limiterRelease;

    // Hệ số đã chuẩn hoá của các bộ lọc đang dùng: b0 b1 b2 a1 a2
    private final double[] coef = new double[FILTERS * 5];
    private final boolean[] active = new boolean[FILTERS];
    // Trạng thái transposed direct form II: [filter][channel] -> z1, z2
    private final double[] state;
    private final float[] frame;

    private EqConfig config;
    private float preamp = 1f;
    private float side = 1f;
    private float limiterGain = 1f;

    public EqEngine(int sampleRate, int channels) {
        this.sampleRate = sampleRate;
        this.channels = channels;
        state = new double[FILTERS * channels * 2];
        frame = new float[channels];
        // Hồi phục limiter trong khoảng 200 ms
        limiterRelease = (float) (1 - Math.exp(-1.0 / (0.2 * sampleRate)));
        setConfig(EqConfig.flat());
    }

    public void setConfig(EqConfig c) {
        if (c == config) {
            return;
        }
        config = c;
        preamp = (float) Math.pow(10, c.preamp / 20);
        side = 1 + c.width;
        setLowShelf(0, LOW_SHELF_HZ, c.bass);
        setHighShelf(FILTERS - 1, HIGH_SHELF_HZ, c.treble);
        for (int i = 0; i < EqConfig.BANDS; i++) {
            setPeaking(i + 1, EqConfig.FREQUENCIES[i], c.gain(i));
        }
    }

    public void reset() {
        java.util.Arrays.fill(state, 0);
        limiterGain = 1f;
    }

    /** Xử lý tại chỗ một khung mẫu đan xen, giá trị trong khoảng -1..1. */
    public float[] process(float[] in) {
        for (int ch = 0; ch < channels; ch++) {
            double x = in[ch] * preamp;
            for (int f = 0; f < FILTERS; f++) {
                if (!active[f]) {
                    continue;
                }
                int k = f * 5;
                int s = (f * channels + ch) * 2;
                double y = coef[k] * x + state[s];
                state[s] = coef[k + 1] * x - coef[k + 3] * y + state[s + 1];
                state[s + 1] = coef[k + 2] * x - coef[k + 4] * y;
                x = y;
            }
            in[ch] = (float) x;
        }
        if (channels == 2 && side != 1f) {
            float mid = (in[0] + in[1]) * 0.5f;
            float diff = (in[0] - in[1]) * 0.5f * side;
            in[0] = mid + diff;
            in[1] = mid - diff;
        }
        float peak = 0;
        for (int ch = 0; ch < channels; ch++) {
            peak = Math.max(peak, Math.abs(in[ch]));
        }
        limiterGain += (1 - limiterGain) * limiterRelease;
        if (peak * limiterGain > CEILING) {
            limiterGain = CEILING / peak;
        }
        for (int ch = 0; ch < channels; ch++) {
            in[ch] *= limiterGain;
        }
        return in;
    }

    public float[] frame() {
        return frame;
    }

    /** Đáp tuyến biên độ (dB) tại một tần số, dùng để kiểm thử. */
    public double responseDb(double hz) {
        double w = 2 * Math.PI * hz / sampleRate;
        double db = 20 * Math.log10(preamp);
        for (int f = 0; f < FILTERS; f++) {
            if (!active[f]) {
                continue;
            }
            int k = f * 5;
            db += 10 * Math.log10(power(coef[k], coef[k + 1], coef[k + 2], w)
                    / power(1, coef[k + 3], coef[k + 4], w));
        }
        return db;
    }

    private static double power(double c0, double c1, double c2, double w) {
        double re = c0 + c1 * Math.cos(w) + c2 * Math.cos(2 * w);
        double im = c1 * Math.sin(w) + c2 * Math.sin(2 * w);
        return re * re + im * im;
    }

    private void setPeaking(int f, double hz, double db) {
        if (skip(f, hz, db)) {
            return;
        }
        double a = Math.pow(10, db / 40);
        double w = 2 * Math.PI * hz / sampleRate;
        double alpha = Math.sin(w) / (2 * PEAK_Q);
        double cos = Math.cos(w);
        store(f, 1 + alpha * a, -2 * cos, 1 - alpha * a, 1 + alpha / a, -2 * cos, 1 - alpha / a);
    }

    private void setLowShelf(int f, double hz, double db) {
        if (skip(f, hz, db)) {
            return;
        }
        double a = Math.pow(10, db / 40);
        double w = 2 * Math.PI * hz / sampleRate;
        double cos = Math.cos(w);
        double beta = 2 * Math.sqrt(a) * Math.sin(w) / Math.sqrt(2);
        store(f,
                a * ((a + 1) - (a - 1) * cos + beta),
                2 * a * ((a - 1) - (a + 1) * cos),
                a * ((a + 1) - (a - 1) * cos - beta),
                (a + 1) + (a - 1) * cos + beta,
                -2 * ((a - 1) + (a + 1) * cos),
                (a + 1) + (a - 1) * cos - beta);
    }

    private void setHighShelf(int f, double hz, double db) {
        if (skip(f, hz, db)) {
            return;
        }
        double a = Math.pow(10, db / 40);
        double w = 2 * Math.PI * hz / sampleRate;
        double cos = Math.cos(w);
        double beta = 2 * Math.sqrt(a) * Math.sin(w) / Math.sqrt(2);
        store(f,
                a * ((a + 1) + (a - 1) * cos + beta),
                -2 * a * ((a - 1) + (a + 1) * cos),
                a * ((a + 1) + (a - 1) * cos - beta),
                (a + 1) - (a - 1) * cos + beta,
                2 * ((a - 1) - (a + 1) * cos),
                (a + 1) - (a - 1) * cos - beta);
    }

    /** Bỏ qua băng phẳng hoặc quá gần tần số Nyquist. */
    private boolean skip(int f, double hz, double db) {
        boolean use = Math.abs(db) > 0.01 && hz < sampleRate * 0.45;
        if (!use || !active[f]) {
            java.util.Arrays.fill(state, f * channels * 2, (f + 1) * channels * 2, 0);
        }
        active[f] = use;
        return !use;
    }

    private void store(int f, double b0, double b1, double b2, double a0, double a1, double a2) {
        int k = f * 5;
        coef[k] = b0 / a0;
        coef[k + 1] = b1 / a0;
        coef[k + 2] = b2 / a0;
        coef[k + 3] = a1 / a0;
        coef[k + 4] = a2 / a0;
    }
}