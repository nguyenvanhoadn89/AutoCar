package com.nhaceq.app.yt;

import android.net.Uri;

import androidx.annotation.Nullable;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.ByteArrayDataSource;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.TransferListener;
import androidx.media3.datasource.okhttp.OkHttpDataSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.Request;
import okhttp3.Response;

/**
 * Phát bằng HLS (YouTube chia bài thành nhiều đoạn nhỏ). Đo tháng 12/2026: tải theo khúc như
 * {@link YoutubeDataSource} thì khoảng 1/3 số địa chỉ bị 403 sau 1 MB đầu, còn HLS không đoạn nào lỗi.
 */
@UnstableApi
public final class YoutubeHls {
    private static final Pattern AUDIO = Pattern.compile("#EXT-X-MEDIA:.*TYPE=AUDIO.*");
    private static final Pattern SIZE = Pattern.compile("RESOLUTION=(\\d+)x(\\d+)");
    private static final Pattern FPS = Pattern.compile("FRAME-RATE=(\\d+)");

    private YoutubeHls() {
    }

    /** Địa chỉ {@code nhaceq:VIDEO_ID} trả về danh sách phát, các địa chỉ khác tải bình thường. */
    public static final class Factory implements DataSource.Factory {
        private final int maxHeight;
        private final DataSource.Factory http = new OkHttpDataSource.Factory(HttpDownloader.CLIENT)
                .setUserAgent(HttpDownloader.USER_AGENT);

        /** maxHeight 0: chỉ lấy tiếng. */
        public Factory(int maxHeight) {
            this.maxHeight = maxHeight;
        }

        @Override
        public DataSource createDataSource() {
            return new Source(http.createDataSource(), maxHeight);
        }
    }

    private static final class Source implements DataSource {
        private final DataSource http;
        private final int maxHeight;
        private DataSource current;
        @Nullable
        private Uri uri;

        Source(DataSource http, int maxHeight) {
            this.http = http;
            this.maxHeight = maxHeight;
        }

        @Override
        public void addTransferListener(TransferListener listener) {
            http.addTransferListener(listener);
        }

        @Override
        public long open(DataSpec spec) throws IOException {
            if (!YoutubeDataSource.SCHEME.equals(spec.uri.getScheme())) {
                current = http;
                uri = null;
                return http.open(spec);
            }
            String master = Youtube.hlsUrl(spec.uri.getSchemeSpecificPart());
            String text = download(master);
            String address = master;
            if (maxHeight == 0) {
                address = audioPlaylist(text);
                text = download(address);
            } else {
                text = videoPlaylist(text, maxHeight);
            }
            current = new ByteArrayDataSource(text.getBytes(StandardCharsets.UTF_8));
            uri = Uri.parse(address);
            return current.open(spec);
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            return current.read(buffer, offset, length);
        }

        @Nullable
        @Override
        public Uri getUri() {
            return uri != null ? uri : current == null ? null : current.getUri();
        }

        @Override
        public Map<String, List<String>> getResponseHeaders() {
            return current == null ? Collections.emptyMap() : current.getResponseHeaders();
        }

        @Override
        public void close() throws IOException {
            if (current != null) {
                current.close();
            }
        }
    }

    private static String download(String url) throws IOException {
        try (Response response = HttpDownloader.CLIENT.newCall(new Request.Builder().url(url)
                .header("User-Agent", HttpDownloader.USER_AGENT).build()).execute()) {
            if (response.code() != 200) {
                throw new IOException("Danh sách phát YouTube trả về HTTP " + response.code());
            }
            return response.body().string();
        }
    }

    private static String attribute(String line, String name) {
        Matcher m = Pattern.compile("[:,]" + name + "=(?:\"([^\"]*)\"|([^,]*))").matcher(line);
        return !m.find() ? "" : m.group(1) != null ? m.group(1) : m.group(2);
    }

    /** Danh sách phát chỉ có tiếng, chất lượng cao nhất, ưu tiên tiếng gốc của video. */
    static String audioPlaylist(String master) throws IOException {
        String best = null;
        int bestScore = -1;
        Matcher m = AUDIO.matcher(master);
        while (m.find()) {
            String line = m.group();
            String group = attribute(line, "GROUP-ID");
            int score = (attribute(line, "DEFAULT").equals("YES") ? 100_000 : 0)
                    + (group.matches("\\d{1,4}") ? Integer.parseInt(group) : 0);
            if (!attribute(line, "URI").isEmpty() && score > bestScore) {
                best = attribute(line, "URI");
                bestScore = score;
            }
        }
        if (best == null) {
            throw new IOException("Danh sách phát YouTube không có tiếng riêng");
        }
        return best;
    }

    /** Chỉ giữ một luồng H.264 hợp với đầu xe và phần tiếng đi kèm; bỏ phụ đề và mọi độ nét khác. */
    static String videoPlaylist(String master, int maxHeight) throws IOException {
        String[] lines = master.split("\\r?\\n");
        int best = -1;
        for (int i = 0; i + 1 < lines.length; i++) {
            if (lines[i].startsWith("#EXT-X-STREAM-INF") && lines[i].contains("avc1")
                    && (best < 0 || score(lines[i], maxHeight) > score(lines[best], maxHeight))) {
                best = i;
            }
        }
        if (best < 0) {
            throw new IOException("Danh sách phát YouTube không có hình H.264");
        }
        String group = attribute(lines[best], "AUDIO");
        StringBuilder text = new StringBuilder("#EXTM3U\n");
        for (String line : lines) {
            if (AUDIO.matcher(line).matches() && attribute(line, "GROUP-ID").equals(group)) {
                text.append(line).append('\n');
            }
        }
        return text.append(lines[best].replaceAll(",(SUBTITLES|CLOSED-CAPTIONS)=(\"[^\"]*\"|[^,]*)", ""))
                .append('\n').append(lines[best + 1]).append('\n').toString();
    }

    private static long score(String line, int maxHeight) {
        Matcher size = SIZE.matcher(line);
        Matcher fps = FPS.matcher(line);
        int height = 0;
        if (size.find()) {
            int w = Integer.parseInt(size.group(1));
            int h = Integer.parseInt(size.group(2));
            height = w >= h ? Math.max(h, w * 9 / 16) : w; // phim màn ảnh rộng "360p" chỉ cao 272 điểm ảnh
        }
        String bandwidth = attribute(line, "BANDWIDTH");
        return Youtube.score(height, fps.find() ? Integer.parseInt(fps.group(1)) : 30, "avc1", maxHeight + 8) * 100_000_000L
                + (bandwidth.matches("\\d{1,9}") ? Math.min(99_999_999, Integer.parseInt(bandwidth)) : 0);
    }
}
