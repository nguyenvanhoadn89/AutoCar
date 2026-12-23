package com.nhaceq.app.download;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.Manifest;
import android.app.Application;
import android.net.Uri;
import android.os.Environment;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.ShortBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

import javazoom.jl.decoder.Bitstream;
import javazoom.jl.decoder.Decoder;
import javazoom.jl.decoder.Header;
import javazoom.jl.decoder.SampleBuffer;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 23)
public class DownloadTest {
    private static final int RATE = 44100;

    /** Mã hoá hai tần số khác nhau ở hai kênh rồi giải mã bằng thư viện khác để đối chiếu. */
    @Test
    public void mp3KeepsPitchLevelAndChannels() throws Exception {
        int seconds = 20;
        short[] pcm = new short[RATE * seconds * 2];
        for (int i = 0; i < pcm.length / 2; i++) {
            pcm[i * 2] = (short) (8000 * Math.sin(2 * Math.PI * 440 * i / RATE));
            pcm[i * 2 + 1] = (short) (8000 * Math.sin(2 * Math.PI * 1000 * i / RATE));
        }
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        file.write(Id3.create("Lạc Trôi", "Sơn Tùng", new byte[]{(byte) 0xFF, (byte) 0xD8, 1}));
        long started = System.nanoTime();
        Mp3Encoder encoder = new Mp3Encoder(RATE, 2, file);
        ShortBuffer buffer = ShortBuffer.wrap(pcm);
        while (buffer.hasRemaining()) { // chia khúc lẻ như bộ giải mã thật
            int size = Math.min(2048, buffer.remaining());
            ShortBuffer part = buffer.slice();
            part.limit(size);
            encoder.write(part);
            buffer.position(buffer.position() + size);
        }
        encoder.finish();
        double took = (System.nanoTime() - started) / 1e9;
        System.out.printf("mã hoá nhanh gấp %.0f lần thời gian thực%n", seconds / took);

        Bitstream bits = new Bitstream(new ByteArrayInputStream(file.toByteArray()));
        Decoder decoder = new Decoder();
        double[] left = new double[2];
        double[] right = new double[2];
        int samples = 0;
        int used = 0;
        for (Header header = bits.readFrame(); header != null; header = bits.readFrame()) {
            assertEquals(192000, header.bitrate());
            assertEquals(RATE, header.frequency());
            SampleBuffer out = (SampleBuffer) decoder.decodeFrame(header, bits);
            short[] data = out.getBuffer();
            for (int i = 0; i < out.getBufferLength() / 2; i++, samples++) {
                if (samples >= RATE && samples < RATE * 2) {
                    double t = 2 * Math.PI * samples / RATE;
                    left[0] += data[i * 2] * Math.sin(440 * t);
                    left[1] += data[i * 2] * Math.cos(440 * t);
                    right[0] += data[i * 2 + 1] * Math.sin(1000 * t);
                    right[1] += data[i * 2 + 1] * Math.cos(1000 * t);
                    used++;
                }
            }
            bits.closeFrame();
        }
        assertEquals(seconds, samples / (double) RATE, 0.1);
        assertEquals(8000, 2 * Math.hypot(left[0], left[1]) / used, 300);
        assertEquals(8000, 2 * Math.hypot(right[0], right[1]) / used, 300);
    }

    @Test
    public void id3HoldsVietnameseTitle() {
        byte[] tag = Id3.create("Lạc Trôi", "Sơn Tùng", null);
        assertArrayEquals(new byte[]{'I', 'D', '3', 3, 0, 0}, Arrays.copyOf(tag, 6));
        int size = tag[6] << 21 | tag[7] << 14 | tag[8] << 7 | tag[9];
        assertEquals(tag.length - 10, size);
        assertTrue(new String(tag, 23, 16, StandardCharsets.UTF_16LE).equals("Lạc Trôi"));
    }

    @Test
    public void fileNamesAreSafe() {
        assertEquals("AC DC Live - Ca sĩ", DownloadStorage.fileName("AC/DC: \"Live\"?", "Ca sĩ"));
        assertEquals("audio", DownloadStorage.fileName("???", ""));
        assertTrue(DownloadStorage.fileName(new String(new char[300]).replace('\0', 'a'), "").length() <= 100);
    }

    @Test
    public void savesMp3ToMusicFolderByDefaultWithoutOverwriting() throws Exception {
        Application app = ApplicationProvider.getApplicationContext();
        assertEquals("mp3", DownloadStorage.format(app));
        assertTrue(DownloadStorage.needsPermission(app));
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE);
        assertFalse(DownloadStorage.needsPermission(app));
        assertEquals("Bộ nhớ trong/Music/Nhac Youtube EQ", DownloadStorage.folderName(app));

        File source = File.createTempFile("test", ".mp3");
        Files.write(source.toPath(), new byte[]{1, 2, 3});
        DownloadStorage.save(app, source, "Bài", "mp3");
        DownloadStorage.save(app, source, "Bài", "mp3");
        File folder = new File(Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_MUSIC), "Nhac Youtube EQ");
        assertArrayEquals(new byte[]{1, 2, 3}, Files.readAllBytes(new File(folder, "Bài.mp3").toPath()));
        assertTrue(new File(folder, "Bài (1).mp3").exists());
    }

    @Test
    public void remembersChosenFolder() {
        Application app = ApplicationProvider.getApplicationContext();
        DownloadStorage.setFolder(app, Uri.parse(
                "content://com.android.externalstorage.documents/tree/1A2B-3C4D%3ANh%E1%BA%A1c"));
        assertEquals("Thẻ nhớ/Nhạc", DownloadStorage.folderName(app));
        assertFalse(DownloadStorage.needsPermission(app)); // thư mục tự chọn không cần quyền bộ nhớ
        DownloadStorage.setFolder(app, null);
        assertTrue(DownloadStorage.folderName(app).startsWith("Bộ nhớ trong/"));
    }

    @Test
    public void fetchesRealM4a() throws Exception {
        assumeTrue(Boolean.getBoolean("live"));
        File file = File.createTempFile("test", ".m4a");
        float[] last = new float[1];
        DownloadService.fetch("KIvToUOc2Tc", file, f -> last[0] = f);
        byte[] data = Files.readAllBytes(file.toPath());
        assertEquals("ftyp", new String(data, 4, 4, StandardCharsets.US_ASCII));
        assertEquals(1f, last[0], 0);
        System.out.println("m4a " + data.length + " byte");
    }
}