package com.nhaceq.app;

import android.annotation.SuppressLint;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.ui.PlayerView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.nhaceq.app.yt.Youtube;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Xem video toàn màn hình. Chạm để hiện hoặc ẩn thanh công cụ; vuốt lên để hiện thêm video gợi ý,
 * vuốt xuống để ẩn.
 */
@OptIn(markerClass = UnstableApi.class)
public final class VideoActivity extends PlayerScreen {
    private static final long HIDE_DELAY_MS = 4000;
    private static final int SWIPE_DP = 40;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable autoHide = this::hideWhenIdle;
    private PlayerControls controls;
    private PlayerView video;
    private View toolbar;
    private View suggestions;
    private View loading;
    private View error;
    private RecyclerView list;
    private TrackAdapter adapter;

    /** Bài mà danh sách gợi ý đang hiển thị được lấy theo. */
    private String suggestedFor = "";
    @Nullable
    private Youtube.Source source;
    private boolean busy;

    private final OnBackPressedCallback closeSuggestions = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            showSuggestions(false);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        // Thanh công cụ nằm trên nền video nên ban ngày cũng giữ màu tối
        getDelegate().setLocalNightMode(AppCompatDelegate.MODE_NIGHT_YES);
        super.onCreate(state);
        setContentView(R.layout.yt_activity_video);
        controls = new PlayerControls(this);
        video = findViewById(R.id.video);
        video.setKeepScreenOn(true);
        toolbar = findViewById(R.id.toolbar);
        suggestions = findViewById(R.id.suggestions);
        loading = findViewById(R.id.suggestions_loading);
        error = findViewById(R.id.suggestions_error);
        findViewById(R.id.back).setOnClickListener(v -> finish());
        findViewById(R.id.exit_fullscreen).setOnClickListener(v -> finish());
        error.setOnClickListener(v -> loadSuggestions(suggestedFor));
        getOnBackPressedDispatcher().addCallback(this, closeSuggestions);

        adapter = new TrackAdapter(R.layout.yt_item_suggestion, new TrackAdapter.Listener() {
            @Override
            public void onClick(int position) {
                play(adapter.tracks().get(position));
            }

            @Override
            public void onMenu(View anchor, int position) {
                // thẻ gợi ý không có menu
            }
        });
        LinearLayoutManager layout =
                new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false);
        list = findViewById(R.id.suggestions_list);
        list.setLayoutManager(layout);
        list.setAdapter(adapter);
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView view, int dx, int dy) {
                if (dx > 0 && source != null && !busy && source.hasMore()
                        && layout.findLastVisibleItemPosition() >= adapter.getItemCount() - 4) {
                    loadPage(suggestedFor, source);
                }
            }
        });
        listenToGestures();
        showToolbar(true);
    }

    @SuppressLint("ClickableViewAccessibility")
    private void listenToGestures() {
        float threshold = SWIPE_DP * getResources().getDisplayMetrics().density;
        GestureDetector detector = new GestureDetector(this,
                new GestureDetector.SimpleOnGestureListener() {
                    private boolean handled;

                    @Override
                    public boolean onDown(@NonNull MotionEvent event) {
                        handled = false;
                        return true;
                    }

                    @Override
                    public boolean onScroll(@Nullable MotionEvent down, @NonNull MotionEvent move,
                            float dx, float dy) {
                        if (handled || down == null) {
                            return true;
                        }
                        float up = down.getY() - move.getY();
                        if (Math.abs(up) > threshold
                                && Math.abs(up) > Math.abs(down.getX() - move.getX())) {
                            handled = true;
                            if (up > 0) {
                                showSuggestions(true);
                            } else {
                                showToolbar(false);
                            }
                        }
                        return true;
                    }

                    @Override
                    public boolean onSingleTapUp(@NonNull MotionEvent event) {
                        toggleToolbar();
                        return true;
                    }
                });
        View touch = findViewById(R.id.touch);
        touch.setOnTouchListener((v, event) -> detector.onTouchEvent(event));
        touch.setOnClickListener(v -> toggleToolbar()); // cho trình đọc màn hình
    }

    private void toggleToolbar() {
        showToolbar(toolbar.getVisibility() != View.VISIBLE);
    }

    // --- Hiện và ẩn ---

    private void showToolbar(boolean show) {
        toolbar.setVisibility(show ? View.VISIBLE : View.GONE);
        findViewById(R.id.back).setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) {
            suggestions.setVisibility(View.GONE);
            closeSuggestions.setEnabled(false);
        }
        scheduleHide();
    }

    private void showSuggestions(boolean show) {
        showToolbar(true);
        suggestions.setVisibility(show ? View.VISIBLE : View.GONE);
        closeSuggestions.setEnabled(show);
        if (show) {
            refreshSuggestions();
        }
    }

    private void scheduleHide() {
        main.removeCallbacks(autoHide);
        main.postDelayed(autoHide, HIDE_DELAY_MS);
    }

    /** Tự ẩn thanh công cụ, trừ khi đang tạm dừng, đang tua hoặc đang xem gợi ý. */
    private void hideWhenIdle() {
        if (suggestions.getVisibility() == View.VISIBLE || controls.isDragging() || !showsPause()) {
            scheduleHide();
        } else {
            showToolbar(false);
        }
    }

    @Override
    public void onUserInteraction() {
        super.onUserInteraction();
        scheduleHide();
    }

    // --- Gợi ý ---

    private void refreshSuggestions() {
        MediaItem item = controller == null ? null : controller.getCurrentMediaItem();
        if (item != null && !item.mediaId.equals(suggestedFor)) {
            loadSuggestions(item.mediaId);
        }
    }

    private void loadSuggestions(String id) {
        suggestedFor = id;
        source = null;
        adapter.set(Collections.emptyList());
        loadPage(id, new Youtube.Suggestions(Collections.singletonList(id)));
    }

    private void loadPage(String id, Youtube.Source from) {
        busy = true;
        error.setVisibility(View.GONE);
        loading.setVisibility(adapter.getItemCount() == 0 ? View.VISIBLE : View.GONE);
        executor.execute(() -> {
            List<Track> page;
            try {
                page = from.nextPage();
            } catch (Exception e) {
                android.util.Log.e("VideoActivity", "Không tải được gợi ý", e);
                page = null;
            }
            List<Track> result = page;
            main.post(() -> onPage(id, from, result));
        });
    }

    private void onPage(String id, Youtube.Source from, @Nullable List<Track> page) {
        if (!id.equals(suggestedFor)) {
            return; // đã chuyển sang bài khác
        }
        busy = false;
        loading.setVisibility(View.GONE);
        if (page != null) {
            source = from;
            adapter.append(page);
        }
        error.setVisibility(adapter.getItemCount() == 0 ? View.VISIBLE : View.GONE);
    }

    /** Phát ngay video được chọn, giữ nguyên phần còn lại của hàng đợi. */
    private void play(Track track) {
        if (controller == null) {
            return;
        }
        int index = controller.getMediaItemCount() == 0
                ? 0 : controller.getCurrentMediaItemIndex() + 1;
        controller.addMediaItem(index, track.toMediaItem());
        controller.seekTo(index, C.TIME_UNSET);
        controller.prepare();
        controller.play();
        showSuggestions(false);
    }

    // --- Vòng đời ---

    @Override
    protected void onStart() {
        super.onStart();
        controls.start();
    }

    @Override
    protected void onStop() {
        controls.stop();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) {
            WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
            WindowInsetsControllerCompat bars =
                    WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
            bars.setSystemBarsBehavior(
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            bars.hide(WindowInsetsCompat.Type.systemBars());
        }
    }

    @Override
    protected PlayerView videoView() {
        return video;
    }

    @Override
    protected void onPlayerChanged() {
        controls.update();
        if (suggestions.getVisibility() == View.VISIBLE) {
            refreshSuggestions();
        }
    }
}