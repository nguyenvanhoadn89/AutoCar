package com.nhaceq.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.media3.common.C;
import androidx.media3.common.audio.AudioProcessor;

import com.nhaceq.app.eq.EqAudioProcessor;
import com.nhaceq.app.eq.Spectrum;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public class SpectrumTest {
    private static float[] tone(double hz, double volume) {
        float[] mono = new float[Spectrum.SIZE];
        for (int i = 0; i < mono.length; i++) {
            mono[i] = (float) (volume * Math.sin(2 * Math.PI * hz * i / 44_100));
        }
        return mono;
    }

    private static int highest(float[] bars) {
        int best = 0;
        for (int i = 0; i < bars.length; i++) {
            if (bars[i] > bars[best]) {
                best = i;
            }
        }
        return best;
    }

    @Test
    public void eachToneRaisesItsOwnBar() {
        Spectrum spectrum = new Spectrum();
        int last = -1;
        for (int hz : new int[]{70, 200, 500, 1_200, 3_000, 9_000}) {
            int bar = highest(spectrum.levels(tone(hz, 0.05), 44_100));
            assertEquals("tiếng " + hz + " Hz", (int) (Math.log(hz / 50.0) / Math.log(280) * Spectrum.BARS), bar, 1);
            assertTrue(bar > last);
            last = bar;
        }
    }

    @Test
    public void louderIsHigherAndSilenceIsFlat() {
        Spectrum spectrum = new Spectrum();
        float quiet = spectrum.levels(tone(500, 0.02), 44_100)[6];
        float loud = spectrum.levels(tone(500, 0.1), 44_100)[6];
        assertTrue(quiet > 0 && loud > quiet + 0.2 && loud <= 1);
        for (float bar : spectrum.levels(new float[Spectrum.SIZE], 44_100)) {
            assertEquals(0, bar, 0);
        }
    }

    @Test
    public void barsWaitForTheSpeaker() throws Exception {
        Spectrum.active = true;
        Spectrum.delayMs = 400;
        EqAudioProcessor processor = new EqAudioProcessor();
        processor.configure(new AudioProcessor.AudioFormat(44_100, 2, C.ENCODING_PCM_16BIT));
        processor.flush();
        ByteBuffer pcm = ByteBuffer.allocateDirect(Spectrum.SIZE * 4).order(ByteOrder.nativeOrder());
        for (float sample : tone(500, 0.2)) {
            pcm.putShort((short) (sample * 32_767)).putShort((short) (sample * 32_767));
        }
        pcm.flip();
        long now = System.nanoTime() / 1_000_000;
        processor.queueInput(pcm);
        assertEquals("tiếng vẫn ra đủ", Spectrum.SIZE * 4, processor.getOutput().remaining());
        assertNull("loa chưa phát tới", Spectrum.heard(now + 300));
        assertNotNull(Spectrum.heard(now + 450));
        assertNull("hết tiếng thì hết cột", Spectrum.heard(now + 2_000));
        Spectrum.active = false;
    }
}
