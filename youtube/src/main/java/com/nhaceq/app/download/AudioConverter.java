package com.nhaceq.app.download;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Chuyển tệp AAC tải từ YouTube thành MP3, hoặc đóng gói lại thành M4A thông thường. */
final class AudioConverter {
    interface Progress {
        /** Phần đã xong, từ 0 tới 1. */
        void onProgress(float fraction);
    }

    private static final long TIMEOUT_US = 10_000;

    private AudioConverter() {
    }

    static void toMp3(File input, OutputStream output, Progress progress) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec decoder = null;
        try {
            MediaFormat format = open(extractor, input);
            long duration = duration(format);
            decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
            decoder.configure(format, null, null, 0);
            decoder.start();
            Mp3Encoder encoder = null;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inputDone = false;
            boolean outputDone = false;
            while (!outputDone) {
                checkCancelled();
                if (!inputDone) {
                    int index = decoder.dequeueInputBuffer(TIMEOUT_US);
                    if (index >= 0) {
                        int size = extractor.readSampleData(decoder.getInputBuffer(index), 0);
                        if (size < 0) {
                            decoder.queueInputBuffer(index, 0, 0, 0,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            decoder.queueInputBuffer(index, 0, size, extractor.getSampleTime(), 0);
                            extractor.advance();
                        }
                    }
                }
                int index = decoder.dequeueOutputBuffer(info, TIMEOUT_US);
                if (index < 0) {
                    continue; // chưa có dữ liệu, hoặc báo đổi định dạng (đọc lại ở dưới)
                }
                if (info.size > 0) {
                    if (encoder == null) {
                        MediaFormat pcm = decoder.getOutputFormat();
                        encoder = new Mp3Encoder(pcm.getInteger(MediaFormat.KEY_SAMPLE_RATE),
                                pcm.getInteger(MediaFormat.KEY_CHANNEL_COUNT), output);
                    }
                    ByteBuffer buffer = decoder.getOutputBuffer(index);
                    buffer.position(info.offset);
                    buffer.limit(info.offset + info.size);
                    encoder.write(buffer.order(ByteOrder.nativeOrder()).asShortBuffer());
                    report(progress, info.presentationTimeUs, duration);
                }
                decoder.releaseOutputBuffer(index, false);
                outputDone = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
            }
            if (encoder == null) {
                throw new IOException("Tệp không có âm thanh");
            }
            encoder.finish();
        } catch (IllegalStateException e) {
            throw new IOException("Máy không giải mã được tệp", e);
        } finally {
            if (decoder != null) {
                decoder.release();
            }
            extractor.release();
        }
    }

    /** YouTube trả về MP4 phân mảnh mà nhiều trình phát không đọc được thời lượng, nên cần gói lại. */
    static void toM4a(File input, File output, Progress progress) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        MediaMuxer muxer = null;
        try {
            MediaFormat format = open(extractor, input);
            long duration = duration(format);
            muxer = new MediaMuxer(output.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int track = muxer.addTrack(format);
            muxer.start();
            ByteBuffer buffer = ByteBuffer.allocateDirect(256 * 1024);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            while (true) {
                checkCancelled();
                info.size = extractor.readSampleData(buffer, 0);
                if (info.size < 0) {
                    break;
                }
                info.presentationTimeUs = extractor.getSampleTime();
                info.flags = MediaCodec.BUFFER_FLAG_KEY_FRAME;
                muxer.writeSampleData(track, buffer, info);
                report(progress, info.presentationTimeUs, duration);
                extractor.advance();
            }
            muxer.stop();
        } catch (IllegalStateException e) {
            throw new IOException("Không đóng gói được tệp M4A", e);
        } finally {
            if (muxer != null) {
                muxer.release();
            }
            extractor.release();
        }
    }

    private static MediaFormat open(MediaExtractor extractor, File input) throws IOException {
        extractor.setDataSource(input.getPath());
        for (int i = 0; i < extractor.getTrackCount(); i++) {
            MediaFormat format = extractor.getTrackFormat(i);
            if (format.getString(MediaFormat.KEY_MIME).startsWith("audio/")) {
                extractor.selectTrack(i);
                return format;
            }
        }
        throw new IOException("Tệp không có âm thanh");
    }

    private static long duration(MediaFormat format) {
        return format.containsKey(MediaFormat.KEY_DURATION)
                ? format.getLong(MediaFormat.KEY_DURATION) : 0;
    }

    private static void report(Progress progress, long time, long duration) {
        if (duration > 0) {
            progress.onProgress(Math.min(1f, time / (float) duration));
        }
    }

    private static void checkCancelled() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedIOException();
        }
    }
}