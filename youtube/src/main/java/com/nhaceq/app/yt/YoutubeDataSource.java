package com.nhaceq.app.yt;

import android.net.Uri;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.BaseDataSource;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSourceException;
import androidx.media3.datasource.DataSpec;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;

import okhttp3.Request;
import okhttp3.Response;

/**
 * Đọc luồng tiếng từ địa chỉ {@code nhaceq:VIDEO_ID}, luồng hình từ {@code nhaceq:VIDEO_ID#480}
 * (số sau dấu # là chiều cao tối đa).
 *
 * <p>Địa chỉ thật chỉ được lấy khi bắt đầu phát, nhờ vậy hàng đợi dài vẫn mở tức thì. Dữ liệu được
 * tải theo từng khúc bằng header Range vì YouTube bóp băng thông và ngắt kết nối khi tải cả tệp.
 */
@UnstableApi
public final class YoutubeDataSource extends BaseDataSource {
    public static final String SCHEME = "nhaceq";
    private static final long CHUNK = 1024 * 1024;
    /**
     * Khoảng 1/5 số địa chỉ YouTube cấp chỉ tải được chừng 1 MB đầu rồi luôn trả về 403. Lấy địa chỉ
     * khác thì thường được. Địa chỉ hỏng hay dồn cục khi xin dồn dập nên cần nghỉ giữa các lần.
     */
    private static final int MAX_URLS = 10;
    private static final long RETRY_DELAY_MS = 400;
    private static final String M4A = "m4a";

    public static final class Factory implements DataSource.Factory {
        @Override
        public DataSource createDataSource() {
            return new YoutubeDataSource();
        }
    }

    private DataSpec spec;
    private String videoId;
    /** Địa chỉ thật của lần tải gần nhất. */
    private String url;
    private Response response;
    private InputStream stream;
    private long position;
    private long chunkRemaining;
    /** Vị trí kết thúc (không bao gồm) của vùng cần đọc. */
    private long end;
    private boolean opened;

    private YoutubeDataSource() {
        super(true);
    }

    public static Uri uriFor(String videoId) {
        return Uri.fromParts(SCHEME, videoId, null);
    }

    public static Uri m4aUriFor(String videoId) {
        return Uri.fromParts(SCHEME, videoId, M4A);
    }

    public static Uri videoUriFor(String videoId, int maxHeight) {
        return Uri.fromParts(SCHEME, videoId, String.valueOf(maxHeight));
    }

    @Override
    public long open(DataSpec dataSpec) throws IOException {
        spec = dataSpec;
        videoId = dataSpec.uri.getSchemeSpecificPart();
        position = dataSpec.position;
        end = dataSpec.length == C.LENGTH_UNSET ? Long.MAX_VALUE : position + dataSpec.length;
        transferInitializing(dataSpec);
        long total = openChunk();
        end = Math.min(end, total);
        opened = true;
        transferStarted(dataSpec);
        return end - position;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        if (length == 0) {
            return 0;
        }
        if (position >= end) {
            return C.RESULT_END_OF_INPUT;
        }
        if (chunkRemaining == 0) {
            openChunk();
        }
        int count = stream.read(buffer, offset, (int) Math.min(length, chunkRemaining));
        if (count < 0) {
            throw new EOFException("Kết nối bị ngắt giữa chừng");
        }
        position += count;
        chunkRemaining -= count;
        bytesTransferred(count);
        return count;
    }

    /** Mở khúc bắt đầu từ {@link #position}, trả về tổng kích thước tệp. */
    private long openChunk() throws IOException {
        int code = request();
        for (int i = 1; i < MAX_URLS && (code == 403 || code == 404 || code == 410); i++) {
            Youtube.forgetUrl(videoId, url);
            closeResponse();
            if (i > 1) {
                pause((i - 1) * RETRY_DELAY_MS);
            }
            code = request();
        }
        if (code == 416) {
            closeResponse();
            throw new DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE);
        }
        String range = response.header("Content-Range");
        if (code != 206 || range == null) {
            closeResponse();
            throw new IOException("YouTube trả về HTTP " + code);
        }
        // Dạng "bytes 0-1048575/3456789"
        long last = Long.parseLong(range.substring(range.indexOf('-') + 1, range.indexOf('/')));
        chunkRemaining = last + 1 - position;
        stream = response.body().byteStream();
        return Long.parseLong(range.substring(range.indexOf('/') + 1));
    }

    private static void pause(long millis) throws InterruptedIOException {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException();
        }
    }

    private int request() throws IOException {
        closeResponse();
        String variant = spec.uri.getFragment();
        url = variant == null ? Youtube.audioUrl(videoId)
                : variant.equals(M4A) ? Youtube.m4aUrl(videoId)
                : Youtube.videoUrl(videoId, Integer.parseInt(variant));
        long last = Math.min(position + CHUNK, end) - 1;
        response = HttpDownloader.CLIENT.newCall(new Request.Builder()
                .url(url)
                .header("User-Agent", HttpDownloader.USER_AGENT)
                .header("Range", "bytes=" + position + "-" + last)
                .build()).execute();
        if (response.code() != 206) {
            com.nhaceq.app.Diag.note("YouTube: máy chủ nhạc trả HTTP " + response.code()
                    + (url.contains("ip=") && url.contains("%3A") ? " (IPv6)" : " (IPv4)"));
        }
        return response.code();
    }

    @Nullable
    @Override
    public Uri getUri() {
        return spec == null ? null : spec.uri;
    }

    @Override
    public void close() {
        closeResponse();
        spec = null;
        if (opened) {
            opened = false;
            transferEnded();
        }
    }

    private void closeResponse() {
        if (response != null) {
            response.close();
            response = null;
            stream = null;
        }
        chunkRemaining = 0;
    }
}