package com.nhaceq.app;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaController;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

/**
 * Trình phát nhúng chính thức của YouTube, dùng khi YouTube chặn lấy luồng trên mạng đang dùng. Hàng đợi vẫn là của
 * {@link PlayerService}. Chỉ phát khi màn hình chứa nó đang hiện.
 */
@OptIn(markerClass = UnstableApi.class)
public final class EmbedPlayer implements NowPlaying.Embed {
    /** Ảnh bìa video mặc định, 1x1, để tránh lỗi getWidth() trên ảnh rỗng của WebView Android 5/6. */
    static final Bitmap BLANK_POSTER = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);

    /** Màn hình tự có chỗ đặt trình phát nhúng nên không cần mở {@link EmbedActivity}. */
    public interface Host {
        void openEmbed();
    }

    private static final long LOAD_TIMEOUT_MS = 30_000;
    /** Trang đã mở mà bài vẫn không chạy. */
    private static final long START_TIMEOUT_MS = 25_000;
    private static final int MAX_ERRORS = 3;
    // Trạng thái của IFrame API
    private static final int ENDED = 0;
    private static final int PLAYING = 1;
    private static final int PAUSED = 2;
    private static final int BUFFERING = 3;

    private final Activity activity;
    private final ViewGroup container;
    private final Runnable onClosed;
    private final PlayerConnection connection;
    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaController controller;
    private WebView web;
    private boolean ready;
    private boolean closed;
    private boolean resumeOnStart;
    private String loadedId = "";
    private int state = BUFFERING;
    private long positionMs;
    private long durationMs;
    private int errors;

    /** onClosed được gọi khi trình phát tự đóng: hết bài, lỗi, hoặc đã chuyển sang nhạc trong ổ đĩa. */
    public EmbedPlayer(Activity activity, ViewGroup container, Runnable onClosed) {
        this.activity = activity;
        this.container = container;
        this.onClosed = onClosed;
        // Giữ kết nối suốt đời trình phát để hàng đợi không mất khi màn hình bị che
        connection = new PlayerConnection(activity, new PlayerConnection.Callback() {
            @Override
            public void onConnected(MediaController connected) {
                controller = connected;
            }

            @Override
            public void onPlayerChanged() {
                loadCurrent();
            }
        });
        connection.start();
        NowPlaying.setEmbed(this);
        try {
            openPage();
        } catch (RuntimeException | IOException e) { // đầu xe bị hãng bỏ mất WebView
            android.util.Log.e("EmbedPlayer", "Không mở được WebView", e);
            main.post(() -> fail(R.string.yt_embed_failed));
        }
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    private void openPage() throws IOException {
        web = new WebView(activity);
        web.setBackgroundColor(0xFF000000);
        web.setKeepScreenOn(true);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        web.setWebViewClient(new WebViewClient() {
            @Override
            @SuppressWarnings("deprecation")
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return true; // không rời khỏi trình phát
            }
        });
        Diag.note("YouTube chặn lấy luồng, mở trình phát chính thức; WebView "
                + settings.getUserAgentString().replaceFirst(".*(Chrome/[\\d.]+).*", "$1"));
        web.setWebChromeClient(new WebChromeClient() {
            // Android 5/6: video không có ảnh bìa thì khung WebView gọi getWidth() trên ảnh rỗng rồi văng cả app.
            // Trả một ảnh 1x1 để nó không bao giờ rỗng. Đây là lỗi của WebView, không phải của trình phát.
            @Override
            public Bitmap getDefaultVideoPoster() {
                return BLANK_POSTER;
            }

            @Override
            public boolean onConsoleMessage(ConsoleMessage message) {
                if (message.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                    Diag.note("WebView: " + message.message().substring(0, Math.min(160, message.message().length())));
                }
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(), "App");
        container.addView(web, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // YouTube yêu cầu app tự xưng danh bằng địa chỉ dạng https://<mã app>
        web.loadDataWithBaseURL("https://" + activity.getPackageName(), page(), "text/html", "utf-8", null);
        main.postDelayed(() -> {
            if (!ready) {
                Diag.note("trình phát chính thức không tải xong sau 30 giây");
                fail(R.string.yt_embed_failed);
            }
        }, LOAD_TIMEOUT_MS);
    }

    private String page() throws IOException {
        try (InputStream in = activity.getAssets().open("yt_embed.html")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            for (int n; (n = in.read(buffer)) > 0; ) {
                out.write(buffer, 0, n);
            }
            return out.toString("UTF-8");
        }
    }

    /** Trang web gọi từ luồng riêng. Chỉ nhận trạng thái phát, không cho trang làm gì khác. */
    private final class Bridge {
        @JavascriptInterface
        public void onReady() {
            main.post(EmbedPlayer.this::onReady);
        }

        @JavascriptInterface
        public void onState(int value, double position, double duration) {
            main.post(() -> EmbedPlayer.this.onState(value, position, duration));
        }

        @JavascriptInterface
        public void onError(int code) {
            main.post(() -> EmbedPlayer.this.onError(code));
        }
    }

    private final Runnable notStarted = () -> {
        Diag.note("trình phát chính thức mở được nhưng bài không chạy, trạng thái " + this.state);
        fail(R.string.yt_embed_failed);
    };

    void onReady() {
        ready = true;
        loadCurrent();
    }

    void onState(int value, double position, double duration) {
        if (closed) {
            return;
        }
        boolean ended = value == ENDED && state != ENDED;
        state = value;
        positionMs = (long) (position * 1000);
        durationMs = (long) (duration * 1000);
        if (value == PLAYING) {
            main.removeCallbacks(notStarted);
            errors = 0;
        }
        NowPlaying.changed();
        if (ended && !next()) {
            positionMs = 0;
            closeItself();
        }
    }

    /** Bài đã xoá hoặc chủ kênh không cho phát ngoài YouTube. */
    void onError(int code) {
        if (closed) {
            return;
        }
        Diag.note("trình phát chính thức báo lỗi " + code + " với " + loadedId);
        if (++errors >= MAX_ERRORS || !next()) {
            fail(R.string.yt_embed_not_allowed);
        }
    }

    private boolean next() {
        if (controller == null || !controller.hasNextMediaItem()) {
            return false;
        }
        controller.seekToNextMediaItem();
        return true;
    }

    private void fail(int message) {
        if (!closed) {
            Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
            closeItself();
        }
    }

    private void closeItself() {
        close();
        onClosed.run();
    }

    /** Mở bài hiện tại của hàng đợi nếu chưa mở, hoặc mở lại nếu người dùng vừa ra lệnh phát trong app. */
    private void loadCurrent() {
        MediaItem item = closed || controller == null ? null : controller.getCurrentMediaItem();
        if (item == null) {
            return;
        }
        if (Track.isLocal(item.mediaId)) {
            closeItself(); // người dùng đã chuyển sang nhạc trong ổ đĩa
            return;
        }
        if (!ready || item.mediaId.equals(loadedId) && !controller.getPlayWhenReady()) {
            return;
        }
        loadedId = item.mediaId;
        state = BUFFERING;
        positionMs = controller.getCurrentPosition();
        durationMs = 0;
        // Trình phát trong app nhường hẳn cho trình phát này
        controller.pause();
        if (controller.getPlaybackState() != Player.STATE_IDLE) {
            controller.stop();
        }
        TrackStore.get(activity).addRecent(Track.fromMediaItem(item));
        main.removeCallbacks(notStarted);
        main.postDelayed(notStarted, START_TIMEOUT_MS);
        run(String.format(Locale.ROOT, "load('%s', %d)", loadedId.replaceAll("[^\\w-]", ""), positionMs / 1000));
        NowPlaying.changed();
    }

    private void run(String script) {
        if (web != null && ready) {
            web.evaluateJavascript(script, null);
        }
    }

    // --- Trang chính, phím vô lăng và cuộc gọi điều khiển qua NowPlaying ---

    @Override
    public boolean isPlaying() {
        return state == PLAYING || state == BUFFERING;
    }

    @Override
    public long positionMs() {
        return positionMs;
    }

    @Override
    public long durationMs() {
        return durationMs;
    }

    @Override
    public void play() {
        run("player.playVideo()");
    }

    @Override
    public void pause() {
        main.removeCallbacks(notStarted);
        run("player.pauseVideo()");
    }

    // --- Vòng đời ---

    /** Màn hình hiện lại: phát tiếp nếu lúc bị che đang phát. */
    public void start() {
        if (web != null) {
            web.onResume();
        }
        if (resumeOnStart) {
            resumeOnStart = false;
            play();
        }
    }

    /** Màn hình bị che: trình phát nhúng không được chạy ngầm. */
    public void stop() {
        resumeOnStart = isPlaying();
        pause();
        state = PAUSED;
        if (web != null) {
            web.onPause();
        }
        NowPlaying.changed();
    }

    /** Nhớ chỗ đang nghe vào hàng đợi rồi dọn dẹp. */
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        MediaItem item = controller == null ? null : controller.getCurrentMediaItem();
        if (item != null && loadedId.equals(item.mediaId)) {
            NowPlaying.remember(positionMs);
        }
        NowPlaying.setEmbed(null);
        connection.stop();
        main.removeCallbacksAndMessages(null);
        if (web != null) {
            container.removeView(web);
            web.destroy();
            web = null;
        }
    }
}
