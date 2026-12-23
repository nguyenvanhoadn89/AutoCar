package com.nhaceq.app.download;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ShortBuffer;

import de.sciss.jump3r.mp3.BitStream;
import de.sciss.jump3r.mp3.GainAnalysis;
import de.sciss.jump3r.mp3.ID3Tag;
import de.sciss.jump3r.mp3.Lame;
import de.sciss.jump3r.mp3.LameGlobalFlags;
import de.sciss.jump3r.mp3.MPEGMode;
import de.sciss.jump3r.mp3.Presets;
import de.sciss.jump3r.mp3.Quantize;
import de.sciss.jump3r.mp3.QuantizePVT;
import de.sciss.jump3r.mp3.Reservoir;
import de.sciss.jump3r.mp3.Takehiro;
import de.sciss.jump3r.mp3.VBRTag;
import de.sciss.jump3r.mp3.VbrMode;
import de.sciss.jump3r.mp3.Version;
import de.sciss.jump3r.mpg.Common;
import de.sciss.jump3r.mpg.Interface;
import de.sciss.jump3r.mpg.MPGLib;

/**
 * Mã hoá PCM 16-bit thành MP3 192 kbps. Gọi thẳng phần lõi của jump3r vì lớp LameEncoder có sẵn dùng
 * javax.sound, thứ không có trên Android.
 */
final class Mp3Encoder {
    private static final int BITRATE_KBPS = 192;
    /** Thang của LAME từ 0 (chậm, kỹ nhất) tới 9; 7 đủ tốt và nhanh trên máy yếu. */
    private static final int QUALITY = 7;
    private static final int BLOCK = 1152;

    private final Lame lame = new Lame();
    private final LameGlobalFlags flags;
    private final OutputStream output;
    private final int channels;
    private final int[] left = new int[BLOCK];
    private final int[] right = new int[BLOCK];
    private final byte[] mp3 = new byte[BLOCK * 5 / 4 + 7200];
    private int filled;

    Mp3Encoder(int sampleRate, int channels, OutputStream output) throws IOException {
        this.channels = channels;
        this.output = output;
        GainAnalysis gain = new GainAnalysis();
        BitStream bits = new BitStream();
        Presets presets = new Presets();
        QuantizePVT quantizePvt = new QuantizePVT();
        Quantize quantize = new Quantize();
        VBRTag vbr = new VBRTag();
        Version version = new Version();
        ID3Tag id3 = new ID3Tag();
        Reservoir reservoir = new Reservoir();
        Takehiro takehiro = new Takehiro();
        MPGLib mpg = new MPGLib();
        Interface decoder = new Interface();
        Common common = new Common();
        lame.setModules(gain, bits, presets, quantizePvt, quantize, vbr, version, id3, mpg);
        bits.setModules(gain, mpg, version, vbr);
        id3.setModules(bits, version);
        presets.setModules(lame);
        quantize.setModules(bits, reservoir, quantizePvt, takehiro);
        quantizePvt.setModules(takehiro, reservoir, lame.enc.psy);
        reservoir.setModules(bits);
        takehiro.setModules(quantizePvt);
        vbr.setModules(lame, bits, version);
        mpg.setModules(decoder, common);
        decoder.setModules(vbr, common);

        flags = lame.lame_init();
        flags.num_channels = Math.min(channels, 2);
        flags.in_samplerate = sampleRate;
        flags.mode = channels == 1 ? MPEGMode.MONO : MPEGMode.JOINT_STEREO;
        flags.VBR = VbrMode.vbr_off;
        flags.brate = BITRATE_KBPS;
        flags.quality = QUALITY;
        flags.bWriteVbrTag = false;
        flags.write_id3tag_automatic = false;
        id3.id3tag_init(flags);
        if (lame.lame_init_params(flags) < 0) {
            throw new IOException("Không mã hoá được MP3 " + sampleRate + " Hz");
        }
    }

    /** Mẫu đan xen theo kênh; từ kênh thứ ba trở đi bị bỏ qua. */
    void write(ShortBuffer pcm) throws IOException {
        while (pcm.remaining() >= channels) {
            // LAME nhận mẫu nguyên 32-bit
            left[filled] = pcm.get() << 16;
            right[filled] = channels > 1 ? pcm.get() << 16 : left[filled];
            for (int extra = 2; extra < channels; extra++) {
                pcm.get();
            }
            if (++filled == BLOCK) {
                encodeBlock();
            }
        }
    }

    void finish() throws IOException {
        encodeBlock();
        check(lame.lame_encode_flush(flags, mp3, 0, mp3.length));
        lame.lame_close(flags);
    }

    private void encodeBlock() throws IOException {
        check(lame.lame_encode_buffer_int(flags, left, right, filled, mp3, 0, mp3.length));
        filled = 0;
    }

    private void check(int size) throws IOException {
        if (size < 0) {
            throw new IOException("Lỗi mã hoá MP3: " + size);
        }
        output.write(mp3, 0, size);
    }
}