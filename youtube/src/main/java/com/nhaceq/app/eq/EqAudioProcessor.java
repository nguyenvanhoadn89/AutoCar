package com.nhaceq.app.eq;

import androidx.media3.common.C;
import androidx.media3.common.audio.BaseAudioProcessor;
import androidx.media3.common.util.UnstableApi;

import java.nio.ByteBuffer;

/** Gắn {@link EqEngine} vào đường âm thanh PCM 16-bit của ExoPlayer. */
@UnstableApi
public final class EqAudioProcessor extends BaseAudioProcessor {
    private volatile EqConfig config = EqConfig.flat();
    private EqEngine engine;
    private final Spectrum spectrum = new Spectrum();

    public void setConfig(EqConfig value) {
        config = value;
    }

    @Override
    protected AudioFormat onConfigure(AudioFormat input) throws UnhandledAudioFormatException {
        if (input.encoding != C.ENCODING_PCM_16BIT) {
            throw new UnhandledAudioFormatException(input);
        }
        return input;
    }

    @Override
    protected void onFlush() {
        engine = new EqEngine(inputAudioFormat.sampleRate, inputAudioFormat.channelCount);
        Spectrum.clear(); // tua hoặc đổi bài: bỏ phần tiếng chưa kịp phát
    }

    @Override
    protected void onReset() {
        engine = null;
    }

    @Override
    public void queueInput(ByteBuffer input) {
        int size = input.remaining();
        if (size == 0) {
            return;
        }
        ByteBuffer output = replaceOutputBuffer(size);
        EqConfig current = config;
        if (!current.enabled) {
            output.put(input);
        } else {
            engine.setConfig(current);
            float[] frame = engine.frame();
            while (input.hasRemaining()) {
                for (int ch = 0; ch < frame.length; ch++) {
                    frame[ch] = input.getShort() / 32768f;
                }
                engine.process(frame);
                for (float sample : frame) {
                    output.putShort((short) Math.round(sample * 32767f));
                }
            }
        }
        output.flip();
        if (Spectrum.active) {
            int channels = inputAudioFormat.channelCount;
            for (int at = 0; at + channels * 2 <= size; at += channels * 2) {
                float sum = 0;
                for (int ch = 0; ch < channels; ch++) {
                    sum += output.getShort(at + ch * 2);
                }
                spectrum.add(sum / channels / 32768f, inputAudioFormat.sampleRate);
            }
        }
    }
}