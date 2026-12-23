package com.nhaceq.app.yt;

import com.nhaceq.app.Track;
import com.nhaceq.app.time.NetworkTime;

import org.schabi.newpipe.extractor.Image;
import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.InfoItemsCollector;
import org.schabi.newpipe.extractor.ListExtractor;
import org.schabi.newpipe.extractor.MediaFormat;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.Page;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException;
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException;
import org.schabi.newpipe.extractor.localization.ContentCountry;
import org.schabi.newpipe.extractor.localization.Localization;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.extractor.stream.DeliveryMethod;
import org.schabi.newpipe.extractor.stream.StreamExtractor;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.extractor.stream.StreamType;
import org.schabi.newpipe.extractor.stream.VideoStream;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/** Tìm kiếm và lấy địa chỉ luồng âm thanh. Mọi hàm đều gọi mạng, không dùng trên luồng giao diện. */
public final class Youtube {
    public static final String FILTER_SONGS = "music_songs";
    public static final String FILTER_VIDEOS = "videos";

    /** Số trang Mix tối đa phải đọc để tìm được bài mới. */
    private static final int MIX_PAGES = 3;
    private static final String CHART_VIETNAM = "PL4fGSI1pDJn4bRKr6tjRWaGlqRg_zY_is";
    private static final String CHART_GLOBAL = "PL4fGSI1pDJn6puJdseH2Rt9sMvt9E2M4i";

    // Địa chỉ luồng của YouTube sống khoảng 6 giờ
    private static final long URL_TTL_NANOS = TimeUnit.HOURS.toNanos(4);
    private static final Map<String, Streams> STREAMS = new ConcurrentHashMap<>();

    static {
        NewPipe.init(new HttpDownloader(), new Localization("vi", "VN"), new ContentCountry("VN"));
    }

    private Youtube() {
    }

    /** Bài hát không thể phát. ExoPlayer không thử lại với FileNotFoundException. */
    public static class UnavailableException extends FileNotFoundException {
        UnavailableException(String message, Throwable cause) {
            super(message);
            initCause(cause);
        }
    }

    /** YouTube đòi đăng nhập để xác nhận không phải máy tự động: phải phát bằng trình phát nhúng chính thức. */
    public static final class BlockedException extends UnavailableException {
        BlockedException(Throwable cause) {
            super("YouTube chặn lấy luồng trên mạng này", cause);
        }
    }

    /** Các bài vừa bị chặn. Lỗi đi qua MediaController mất nguyên nhân gốc nên phải nhớ ở đây. */
    private static final Set<String> BLOCKED = Collections.newSetFromMap(new ConcurrentHashMap<>());

    public static boolean isBlocked(String videoId) {
        return BLOCKED.contains(videoId);
    }

    private static final class Streams {
        /** Danh sách phát HLS, null nếu video không có. */
        final String hls;
        /** Null nếu không có luồng tải theo khúc. */
        final String audio;
        /** Luồng AAC dùng để tải về, null nếu video không có. */
        final String m4a;
        final List<VideoStream> videos;
        final long createdAt = System.nanoTime();

        Streams(String hls, String audio, String m4a, List<VideoStream> videos) {
            this.hls = hls;
            this.audio = audio;
            this.m4a = m4a;
            this.videos = videos;
        }
    }

    /** Danh sách bài nhạc tải dần từng trang. */
    public interface Source {
        List<Track> nextPage() throws IOException, ExtractionException;

        boolean hasMore();
    }

    /**
     * Danh sách gợi ý: lấy các bài trong Mix của những bài đã nghe, rồi lan tiếp từ chính các
     * gợi ý đó. Khi chưa nghe bài nào thì bắt đầu bằng nhạc Việt đang được tìm nhiều.
     */
    public static final class Suggestions implements Source {
        private static final int MAX_ATTEMPTS = 3;

        private final Deque<String> seeds = new ArrayDeque<>();
        private final Set<String> seen = new HashSet<>();
        private boolean started;

        public Suggestions(List<String> recentIds) {
            seeds.addAll(recentIds);
            seen.addAll(recentIds);
        }

        @Override
        public List<Track> nextPage() throws IOException, ExtractionException {
            List<Track> page = new ArrayList<>();
            if (!started && seeds.isEmpty()) {
                add(page, popular());
            }
            ExtractionException failure = null;
            for (int i = 0; i < MAX_ATTEMPTS && page.isEmpty() && !seeds.isEmpty(); i++) {
                String seed = seeds.removeFirst();
                try {
                    // Đọc Mix trước: trang xem video hay bị YouTube chặn, Mix thì không
                    add(page, mix(seed, seen));
                } catch (IOException e) {
                    seeds.addFirst(seed); // mất mạng, lần sau dùng lại bài này
                    throw e;
                } catch (ExtractionException e) {
                    failure = e; // bài gốc có thể đã bị xoá, thử bài khác
                }
            }
            if (page.isEmpty() && failure != null) {
                add(page, popular());
                if (page.isEmpty()) {
                    throw failure;
                }
            }
            started = true;
            return page;
        }

        /** Nhạc Việt đang được tìm nhiều. */
        private static List<Track> popular() throws IOException, ExtractionException {
            Calendar today = Calendar.getInstance();
            today.setTimeInMillis(NetworkTime.isClockImpossible()
                    ? NetworkTime.require() : NetworkTime.now());
            return search("nhạc trẻ hot nhất " + today.get(Calendar.YEAR), FILTER_VIDEOS).nextPage();
        }

        private void add(List<Track> page, List<Track> found) {
            for (Track track : found) {
                if (seen.add(track.id)) {
                    page.add(track);
                    seeds.addLast(track.id);
                }
            }
        }

        @Override
        public boolean hasMore() {
            return !started || !seeds.isEmpty();
        }
    }

    /** Đọc dần từng trang của một danh sách trên YouTube. */
    private static final class Paged implements Source {
        private final ListExtractor<? extends InfoItem> extractor;
        private Page next;
        private boolean started;

        Paged(ListExtractor<? extends InfoItem> extractor) {
            this.extractor = extractor;
        }

        @Override
        public List<Track> nextPage() throws IOException, ExtractionException {
            ListExtractor.InfoItemsPage<? extends InfoItem> page;
            if (!started) {
                extractor.fetchPage();
                page = extractor.getInitialPage();
                started = true;
            } else if (Page.isValid(next)) {
                page = extractor.getPage(next);
            } else {
                return Collections.emptyList();
            }
            next = page.getNextPage();
            return toTracks(page.getItems());
        }

        @Override
        public boolean hasMore() {
            return !started || Page.isValid(next);
        }
    }

    // Mọi nguồn đều tạo qua hàm tĩnh để chắc chắn NewPipe đã được khởi tạo

    public static Source search(String query, String filter) throws ExtractionException {
        return new Paged(ServiceList.YouTube.getSearchExtractor(query,
                Collections.singletonList(filter), ""));
    }

    /** Bảng xếp hạng 100 bài của YouTube Music. */
    public static Source chart(boolean vietnam) throws ExtractionException {
        return new Paged(ServiceList.YouTube.getPlaylistExtractor(
                "https://www.youtube.com/playlist?list=" + (vietnam ? CHART_VIETNAM : CHART_GLOBAL)));
    }

    /** Các bài liên quan theo danh sách Mix của YouTube, bỏ những bài trong exclude. */
    public static List<Track> mix(String videoId, Set<String> exclude)
            throws IOException, ExtractionException {
        List<Track> fresh = new ArrayList<>();
        try {
            Source source = new Paged(ServiceList.YouTube.getPlaylistExtractor(
                    "https://www.youtube.com/watch?v=" + videoId + "&list=RD" + videoId));
            for (int page = 0; page < MIX_PAGES && fresh.isEmpty() && source.hasMore(); page++) {
                addNew(fresh, source.nextPage(), exclude);
            }
        } catch (ExtractionException e) {
            android.util.Log.w("Youtube", "Không có Mix cho " + videoId, e);
        }
        if (fresh.isEmpty()) { // video không phải nhạc thường không có Mix
            addNew(fresh, related(videoId), exclude);
        }
        return fresh;
    }

    private static void addNew(List<Track> target, List<Track> found, Set<String> exclude) {
        for (Track track : found) {
            if (!exclude.contains(track.id)) {
                target.add(track);
            }
        }
    }

    private static List<Track> related(String videoId) throws IOException, ExtractionException {
        StreamExtractor extractor = fetch(videoId);
        InfoItemsCollector<? extends InfoItem, ?> items = extractor.getRelatedItems();
        return items == null ? Collections.emptyList() : toTracks(items.getItems());
    }

    /** YouTube thỉnh thoảng trả về trang lỗi thay cho dữ liệu, nên thử lại một lần. */
    private static StreamExtractor fetch(String videoId) throws IOException, ExtractionException {
        try {
            return fetchOnce(videoId);
        } catch (ContentNotAvailableException | ReCaptchaException | SignInConfirmNotBotException e) {
            throw e; // thử lại cũng vô ích
        } catch (ExtractionException e) {
            try {
                Thread.sleep(1000);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException();
            }
            return fetchOnce(videoId);
        }
    }

    private static StreamExtractor fetchOnce(String videoId)
            throws IOException, ExtractionException {
        StreamExtractor extractor = ServiceList.YouTube.getStreamExtractor(
                "https://www.youtube.com/watch?v=" + videoId);
        extractor.fetchPage();
        return extractor;
    }

    /** Giữ lại các video thường, bỏ kênh, danh sách phát và phát trực tiếp. */
    private static List<Track> toTracks(List<? extends InfoItem> items) {
        List<Track> tracks = new ArrayList<>();
        for (InfoItem item : items) {
            if (item instanceof StreamInfoItem
                    && ((StreamInfoItem) item).getStreamType() == StreamType.VIDEO_STREAM) {
                try {
                    tracks.add(toTrack((StreamInfoItem) item));
                } catch (ExtractionException | RuntimeException e) { // một mục lạ không được làm hỏng cả danh sách
                    android.util.Log.w("Youtube", "Bỏ qua " + item.getUrl(), e);
                }
            }
        }
        return tracks;
    }

    private static Track toTrack(StreamInfoItem item) throws ExtractionException {
        String id = ServiceList.YouTube.getStreamLHFactory().getId(item.getUrl());
        String artist = item.getUploaderName() == null ? "" : item.getUploaderName();
        return new Track(id, item.getName().trim(), artist, thumbnail(item.getThumbnails()),
                Math.max(0, item.getDuration()));
    }

    private static String thumbnail(List<Image> images) {
        Image best = null;
        for (Image image : images) {
            if (best == null || image.getWidth() > best.getWidth()) {
                best = image;
            }
        }
        // Ảnh bìa của YouTube Music mặc định rất nhỏ, xin bản lớn hơn
        return best == null ? "" : best.getUrl().replaceFirst("=w\\d+-h\\d+", "=w544-h544");
    }

    /** Danh sách phát HLS. */
    static String hlsUrl(String videoId) throws IOException {
        String url = streams(videoId).hls;
        if (url == null) {
            throw new IOException("YouTube không cấp HLS cho " + videoId);
        }
        return url;
    }

    /** Địa chỉ luồng âm thanh có chất lượng cao nhất. */
    public static String audioUrl(String videoId) throws IOException {
        String url = streams(videoId).audio;
        if (url == null) {
            throw new UnavailableException("Không có luồng âm thanh cho " + videoId, null);
        }
        return url;
    }

    /** Lần sau phải xin địa chỉ mới: địa chỉ cũ hỏng, hoặc xe vừa đổi sang mạng khác. */
    public static void forget(String videoId) {
        STREAMS.remove(videoId);
    }

    /** Địa chỉ luồng AAC, định dạng mà mọi máy Android đều giải mã được. */
    static String m4aUrl(String videoId) throws IOException {
        String url = streams(videoId).m4a;
        if (url == null) {
            throw new UnavailableException("Không có luồng AAC cho " + videoId, null);
        }
        return url;
    }

    /**
     * Địa chỉ luồng hình (không tiếng) nét nhất không vượt quá chiều cao cho trước. Ưu tiên H.264 vì
     * máy đời cũ giải mã được bằng phần cứng.
     */
    public static String videoUrl(String videoId, int maxHeight) throws IOException {
        VideoStream best = null;
        for (VideoStream stream : streams(videoId).videos) {
            if (best == null || score(stream, maxHeight) > score(best, maxHeight)) {
                best = stream;
            }
        }
        if (best == null) {
            throw new UnavailableException("Không có luồng hình cho " + videoId, null);
        }
        return best.getContent();
    }

    private static int score(VideoStream stream, int maxHeight) {
        return score(height(stream), stream.getFps(), stream.getCodec(), maxHeight);
    }

    static int score(int height, int fps, String codec, int maxHeight) {
        // Vừa giới hạn thì càng nét càng tốt; vượt giới hạn thì càng gần càng tốt
        int score = height <= maxHeight ? height : -height;
        if (fps > 30) {
            score -= 10_000; // 60 hình/giây quá sức nhiều đầu xe
        }
        if (codec != null && codec.startsWith("avc1")) {
            score += 100_000;
        } else if (codec != null && codec.startsWith("av01")) {
            score -= 100_000; // Android 6 không có bộ giải mã AV1
        }
        return score;
    }

    /** Đọc chiều cao từ chuỗi dạng "720p" hoặc "720p60". */
    private static int height(VideoStream stream) {
        String resolution = stream.getResolution();
        int end = resolution.indexOf('p');
        return end > 0 ? Integer.parseInt(resolution.substring(0, end)) : 0;
    }

    private static final Object[] LOCKS = {new Object(), new Object(), new Object(), new Object()};

    /** Luồng hình và luồng tiếng mở cùng lúc: chỉ một bên đi giải mã, bên kia chờ rồi dùng chung kết quả. */
    private static Streams streams(String videoId) throws IOException {
        synchronized (LOCKS[(videoId.hashCode() & 0x7fffffff) % LOCKS.length]) {
            return loadStreams(videoId);
        }
    }

    interface Call<T> {
        T run() throws IOException, ExtractionException;
    }

    interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    private static final int MAX_BLOCKED = 4;

    /** YouTube hay từ chối nhất thời trên mạng di động ("xác nhận không phải robot"); mỗi lần thử là một phiên mới. */
    static <T> T patiently(Call<T> call, Sleeper sleeper) throws IOException, ExtractionException {
        for (int attempt = 1; ; attempt++) {
            try {
                return call.run();
            } catch (SignInConfirmNotBotException | ReCaptchaException e) {
                com.nhaceq.app.Diag.note("YouTube từ chối lần " + attempt + "/" + MAX_BLOCKED);
                if (attempt == MAX_BLOCKED) {
                    throw e;
                }
                try {
                    sleeper.sleep(attempt * 1000L);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new InterruptedIOException();
                }
            }
        }
    }

    private static Streams loadStreams(String videoId) throws IOException {
        Streams cached = STREAMS.get(videoId);
        if (cached != null && System.nanoTime() - cached.createdAt < URL_TTL_NANOS) {
            return cached;
        }
        try {
            StreamExtractor extractor = patiently(() -> HttpDownloader.streamsOnly(() -> fetch(videoId)), Thread::sleep);
            AudioStream audio = null;
            AudioStream m4a = null;
            for (AudioStream stream : extractor.getAudioStreams()) {
                if (!stream.isUrl() || stream.getDeliveryMethod() != DeliveryMethod.PROGRESSIVE_HTTP) {
                    continue;
                }
                if (audio == null || stream.getAverageBitrate() > audio.getAverageBitrate()) {
                    audio = stream;
                }
                if (stream.getFormat() == MediaFormat.M4A
                        && (m4a == null || stream.getAverageBitrate() > m4a.getAverageBitrate())) {
                    m4a = stream;
                }
            }
            String hls = extractor.getHlsUrl();
            hls = hls == null || hls.isEmpty() ? null : hls;
            if (audio == null && hls == null) {
                throw new UnavailableException("Không có luồng âm thanh cho " + videoId, null);
            }
            List<VideoStream> videos = new ArrayList<>();
            for (VideoStream stream : extractor.getVideoOnlyStreams()) {
                if (stream.isUrl() && stream.getDeliveryMethod() == DeliveryMethod.PROGRESSIVE_HTTP) {
                    videos.add(stream);
                }
            }
            Streams streams = new Streams(hls, audio == null ? null : audio.getContent(),
                    m4a == null ? null : m4a.getContent(), videos);
            STREAMS.put(videoId, streams);
            BLOCKED.remove(videoId);
            return streams;
        } catch (LinkageError e) { // đầu xe thiếu một lớp Java: báo lỗi thay vì làm văng app
            throw new IOException("Đầu xe không chạy được phần giải mã YouTube: " + e, e);
        } catch (SignInConfirmNotBotException | ReCaptchaException e) {
            BLOCKED.add(videoId);
            throw new BlockedException(e);
        } catch (ContentNotAvailableException e) {
            throw new UnavailableException(e.getMessage(), e);
        } catch (ExtractionException e) {
            throw new IOException("Không đọc được dữ liệu YouTube: " + e.getMessage(), e);
        }
    }

    /** Bỏ địa chỉ hỏng, trừ khi luồng khác (hình hoặc tiếng) đã kịp lấy địa chỉ mới. */
    static void forgetUrl(String videoId, String failedUrl) {
        Streams cached = STREAMS.get(videoId);
        if (cached == null) {
            return;
        }
        boolean current = failedUrl.equals(cached.audio) || failedUrl.equals(cached.m4a);
        for (VideoStream stream : cached.videos) {
            current |= stream.getContent().equals(failedUrl);
        }
        if (current) {
            STREAMS.remove(videoId, cached);
        }
    }
}