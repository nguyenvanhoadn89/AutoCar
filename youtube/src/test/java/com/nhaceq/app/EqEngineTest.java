package com.nhaceq.app;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import androidx.media3.common.C;
import androidx.media3.common.audio.AudioProcessor;

import com.nhaceq.app.eq.EqAudioProcessor;
import com.nhaceq.app.eq.EqConfig;
import com.nhaceq.app.eq.EqEngine;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public class EqEngineTest {
    private static final int RATE = 48000;

    /** Đo mức khuếch đại thực tế của một sóng sin đi qua bộ xử lý. */
    private static double measureDb(EqConfig config, double hz) {
        EqEngine engine = new EqEngine(RATE, 2);
        engine.setConfig(config);
        double in = 0, out = 0;
        for (int i = 0; i < RATE * 2; i++) {
            float x = (float) (0.05 * Math.sin(2 * Math.PI * hz * i / RATE));
            float[] y = engine.process(new float[]{x, x});
            if (i >= RATE) {
                in += x * x;
                out += y[0] * y[0];
            }
        }
        return 10 * Math.log10(out / in);
    }

    @Test
    public void flatIsTransparent() {
        for (int hz : EqConfig.FREQUENCIES) {
            assertEquals(0, measureDb(EqConfig.flat(), hz), 0.001);
        }
    }

    @Test
    public void eachBandBoostsAndCutsItsOwnFrequency() {
        for (int band = 0; band < EqConfig.BANDS; band++) {
            for (float gain : new float[]{12, -12}) {
                float[] gains = new float[EqConfig.BANDS];
                gains[band] = gain;
                EqConfig config = EqConfig.flat().withGains(gains);
                assertEquals(gain, measureDb(config, EqConfig.FREQUENCIES[band]), 0.1);
                int far = (band + 5) % EqConfig.BANDS;
                assertEquals(0, measureDb(config, EqConfig.FREQUENCIES[far]), 0.5);
            }
        }
    }

    @Test
    public void measuredResponseMatchesFormula() {
        EqConfig config = EqConfig.flat()
                .withGains(new float[]{6, 5, 3, 0, -2, 0, 1, 3, 4, 5}).withBass(6).withTreble(-5).withPreamp(-3);
        EqEngine engine = new EqEngine(RATE, 2);
        engine.setConfig(config);
        for (double hz : new double[]{40, 90, 440, 1500, 7000, 15000}) {
            assertEquals(engine.responseDb(hz), measureDb(config, hz), 0.1);
        }
    }

    @Test
    public void bassBoostRaisesLowsOnly() {
        EqConfig config = EqConfig.flat().withBass(12);
        assertEquals(12, measureDb(config, 25), 0.5);
        assertEquals(0, measureDb(config, 2000), 0.1);
    }

    @Test
    public void trebleRaisesAndCutsHighsOnly() {
        for (float gain : new float[]{12, -12}) {
            EqConfig config = EqConfig.flat().withTreble(gain);
            assertEquals(gain, measureDb(config, 18000), 0.5);
            assertEquals(gain / 2, measureDb(config, 6000), 0.2);
            assertEquals(0, measureDb(config, 500), 0.1);
        }
    }

    @Test
    public void extremeSettingsNeverClip() {
        float[] gains = new float[EqConfig.BANDS];
        java.util.Arrays.fill(gains, 12);
        EqEngine engine = new EqEngine(RATE, 2);
        engine.setConfig(new EqConfig(true, gains, 12, 12, 12, 1));
        java.util.Random random = new java.util.Random(1);
        for (int i = 0; i < RATE * 3; i++) {
            float[] y = engine.process(new float[]{random.nextFloat() * 2 - 1, random.nextFloat() * 2 - 1});
            assertTrue(Math.abs(y[0]) <= 1 && Math.abs(y[1]) <= 1);
        }
    }

    @Test
    public void lowSampleRateIsStable() {
        float[] gains = new float[EqConfig.BANDS];
        java.util.Arrays.fill(gains, 12);
        EqEngine engine = new EqEngine(22050, 1);
        engine.setConfig(EqConfig.flat().withGains(gains).withTreble(12));
        for (int i = 0; i < 22050; i++) {
            float y = engine.process(new float[]{i == 0 ? 1 : 0})[0];
            assertTrue(!Float.isNaN(y) && Math.abs(y) <= 1);
        }
        assertTrue(Math.abs(engine.process(new float[]{0})[0]) < 1e-4);
    }

    @Test
    public void processorPassesThroughWhenDisabledAndFiltersWhenEnabled() throws Exception {
        EqAudioProcessor processor = new EqAudioProcessor();
        processor.configure(new AudioProcessor.AudioFormat(RATE, 2, C.ENCODING_PCM_16BIT));
        processor.flush();
        assertTrue(processor.isActive());
        short[] input = new short[9600];
        for (int i = 0; i < input.length; i++) {
            input[i] = (short) (3000 * Math.sin(2 * Math.PI * 1000 * (i / 2) / RATE));
        }
        float[] gains = new float[EqConfig.BANDS];
        gains[5] = 12;
        EqConfig boost = EqConfig.flat().withGains(gains);
        processor.setConfig(boost.withEnabled(false));
        assertArrayEquals(input, run(processor, input));
        processor.setConfig(boost);
        short[] louder = run(processor, input);
        int max = 0;
        for (int i = louder.length / 2; i < louder.length; i++) {
            max = Math.max(max, Math.abs(louder[i]));
        }
        assertEquals(3000 * Math.pow(10, 12 / 20.0), max, 150);
    }

    private static short[] run(EqAudioProcessor processor, short[] input) {
        ByteBuffer buffer = ByteBuffer.allocateDirect(input.length * 2).order(ByteOrder.nativeOrder());
        buffer.asShortBuffer().put(input);
        processor.queueInput(buffer);
        short[] output = new short[input.length];
        processor.getOutput().asShortBuffer().get(output);
        return output;
    }
}