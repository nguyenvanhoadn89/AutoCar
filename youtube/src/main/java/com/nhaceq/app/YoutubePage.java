package com.nhaceq.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.ContextThemeWrapper;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaController;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.google.android.material.chip.ChipGroup;
import com.nhaceq.app.YoutubeModel.Feed;
import com.nhaceq.app.YoutubeModel.Page;
import com.nhaceq.app.yt.Youtube;

import java.util.ArrayList;
import java.util.List;

/**
 * Tab YouTube: trang đầu là các hàng ngang (gợi ý, thịnh hành, playlist, nghe gần đây, yêu thích), "Tất cả" hoặc tìm
 * kiếm thì mở danh sách dọc. Nằm trong Activity thường của AutoCar nên tự mang theme của Material.
 */
@OptIn(markerClass = UnstableApi.class)
public final class YoutubePage implements YoutubeModel.Listener {
    private static final int MENU_PLAY_NEXT = 1;
    private static final int MENU_ADD_QUEUE = 2;
    private static final int MENU_FAVORITE = 3;
    private static final int MENU_REMOVE = 4;
    private static final int MENU_DOWNLOAD = 5;

    private static final Page[] ROWS =
            {Page.SUGGESTIONS, Page.TRENDING, Page.PLAYLISTS, Page.RECENT, Page.FAVORITES};

    private final Activity activity;
    private final View root;
    private final YoutubeModel model;
    private final DownloadPermission downloads;
    private final PlayerConnection connection;
    private final EditText input;
    private final LayoutInflater inflater;
    /** Người dùng đã sửa chữ từ lúc chạm vào ô: lọc từ khoá theo chữ đó, còn không thì hiện hết. */
    private boolean typed;
    private final ChipGroup filters;
    private final RecyclerView list;
    private final TrackAdapter adapter;
    private final List<Row> rows = new ArrayList<>();
    private String playingId = "";
    @Nullable
    MediaController controller;

    /** Một hàng ngang ở trang đầu. */
    private final class Row {
        final Page page;
        final View view;
        final TrackAdapter adapter;

        Row(LayoutInflater inflater, ViewGroup parent, Page page) {
            this.page = page;
            view = inflater.inflate(R.layout.yt_row, parent, false);
            parent.addView(view);
            view.<TextView>findViewById(R.id.yt_row_title).setText(title(page));
            view.findViewById(R.id.yt_row_all).setOnClickListener(v -> show(page));
            adapter = new TrackAdapter(R.layout.yt_item_card, listener(page));
            adapter.setMenuVisible(page != Page.PLAYLISTS);
            setUp(view.findViewById(R.id.yt_row_list), LinearLayoutManager.HORIZONTAL, adapter, page);
        }

        void render() {
            List<Track> tracks = tracks(page);
            adapter.set(tracks);
            // Chưa nghe hoặc chưa thích bài nào thì khỏi hiện hàng trống
            view.setVisibility(feed(page) == null && tracks.isEmpty() ? View.GONE : View.VISIBLE);
            view.findViewById(R.id.yt_row_all).setVisibility(tracks.isEmpty() ? View.GONE : View.VISIBLE);
            renderStatus(view.findViewById(R.id.yt_row_status), page, tracks);
        }
    }

    /** Giao diện sáng hay tối cho các màn hình riêng của tab này (đang phát, đăng nhập). */
    public static void setNight(boolean night) {
        AppCompatDelegate.setDefaultNightMode(
                night ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO);
    }

    public YoutubePage(Activity activity, ViewGroup container) {
        this.activity = activity;
        model = YoutubeModel.get(activity);
        downloads = new DownloadPermission(activity);
        connection = new PlayerConnection(activity, new PlayerConnection.Callback() {
            @Override
            public void onConnected(MediaController connected) {
                controller = connected;
            }

            @Override
            public void onPlayerChanged() {
                YoutubePage.this.onPlayerChanged();
            }
        });
        inflater = LayoutInflater.from(new ContextThemeWrapper(activity, R.style.yt_AppTheme));
        root = inflater.inflate(R.layout.yt_page, container, false);
        container.addView(root);

        ViewGroup parent = root.findViewById(R.id.yt_rows);
        for (Page page : ROWS) {
            rows.add(new Row(inflater, parent, page));
        }
        ChipGroup charts = row(Page.TRENDING).view.findViewById(R.id.yt_charts);
        charts.setVisibility(View.VISIBLE);
        charts.check(model.vietnam ? R.id.yt_chart_vietnam : R.id.yt_chart_global);
        charts.setOnCheckedStateChangeListener((group, ids) -> {
            boolean vietnam = group.getCheckedChipId() == R.id.yt_chart_vietnam;
            if (vietnam != model.vietnam) {
                model.vietnam = vietnam;
                model.loadTrending(false);
            }
        });

        list = root.findViewById(R.id.yt_list);
        adapter = new TrackAdapter(R.layout.yt_item_track, listener(null));
        setUp(list, LinearLayoutManager.VERTICAL, adapter, null);

        input = root.findViewById(R.id.yt_input);
        input.setText(model.query);
        filters = root.findViewById(R.id.yt_filters);
        filters.check(R.id.yt_filter_songs);
        filters.setOnCheckedStateChangeListener((group, ids) -> {
            if (model.page == Page.SEARCH) {
                startSearch();
            }
        });
        input.setOnEditorActionListener((v, action, event) -> {
            boolean enter = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_DOWN;
            if (action == EditorInfo.IME_ACTION_SEARCH || enter) {
                startSearch();
                return true;
            }
            return false;
        });
        input.setOnFocusChangeListener((v, focused) -> {
            typed = false;
            renderSearches();
        });
        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence text, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable text) {
                typed = true;
                renderSearches();
            }
        });
        onClick(R.id.yt_search_clear, () -> {
            model.store.clearSearches();
            renderSearches();
        });
        onClick(R.id.yt_go, this::startSearch);
        onClick(R.id.yt_search, this::openSearch);
        onClick(R.id.yt_back, this::back);
        onClick(R.id.yt_queue, () -> show(Page.QUEUE));
        onClick(R.id.yt_eq, () -> AppScreens.open(activity, AppScreens.EQ));
        onClick(R.id.yt_settings, () -> AppScreens.open(activity, AppScreens.SETTINGS));
        // Chạm tên tab ở trang đầu: làm mới gợi ý và bảng xếp hạng
        onClick(R.id.yt_heading, () -> {
            if (model.page == Page.HOME) {
                model.loadSuggestions();
                model.loadTrending();
            }
        });
        onClick(R.id.yt_mini, () -> open(PlayerActivity.class));
        onClick(R.id.yt_mini_play, NowPlaying::toggle);
        onClick(R.id.yt_mini_next, NowPlaying::next);
        onClick(R.id.yt_mini_previous, NowPlaying::previous);
    }

    private void onClick(int id, Runnable run) {
        root.findViewById(id).setOnClickListener(v -> run.run());
    }

    private void open(Class<? extends Activity> screen) {
        activity.startActivity(new Intent(activity, screen));
    }

    /** page là null với danh sách dọc, vốn đổi nội dung theo trang đang mở. */
    private void setUp(RecyclerView view, int orientation, TrackAdapter items, @Nullable Page page) {
        LinearLayoutManager layout = new LinearLayoutManager(activity, orientation, false);
        view.setLayoutManager(layout);
        view.setAdapter(items);
        view.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView scrolled, int dx, int dy) {
                Feed feed = feed(page == null ? model.page : page);
                if (dx + dy > 0 && feed != null
                        && layout.findLastVisibleItemPosition() >= items.getItemCount() - 5) {
                    model.loadMore(feed);
                }
            }
        });
    }

    // --- Vòng đời, do MainActivity của AutoCar gọi ---

    public void start() {
        model.listener = this;
        connection.start();
        refresh();
    }

    public void stop() {
        if (model.listener == this) {
            model.listener = null;
        }
        controller = null;
        connection.stop();
    }

    /** Gọi mỗi khi tab được mở. */
    public void refresh() {
        model.refreshHome();
        render();
    }

    /** Trả về false nếu đang ở trang đầu, để AutoCar tự xử lý nút quay lại. */
    public boolean back() {
        if (model.page == Page.HOME) {
            return false;
        }
        show(model.page == Page.PLAYLIST ? Page.PLAYLISTS : Page.HOME);
        return true;
    }

    public void onRequestPermissionsResult(int request, @NonNull int[] results) {
        downloads.onResult(request, results);
    }

    // --- Tìm kiếm ---

    private void openSearch() {
        show(Page.SEARCH);
        input.requestFocus();
        keyboard().showSoftInput(input, 0);
    }

    /** Từ khoá đã tìm, chỉ hiện khi đang ở trong ô tìm kiếm. */
    private void renderSearches() {
        boolean active = model.page == Page.SEARCH && input.hasFocus();
        List<String> searches = active
                ? model.store.searches(typed ? input.getText().toString() : "") : new ArrayList<>();
        setVisible(R.id.yt_searches, !searches.isEmpty());
        ViewGroup items = root.findViewById(R.id.yt_search_items);
        items.removeAllViews();
        for (String search : searches) {
            View item = inflater.inflate(R.layout.yt_item_search, items, false);
            item.<TextView>findViewById(R.id.yt_search_text).setText(search);
            item.setOnClickListener(v -> {
                input.setText(search);
                startSearch();
            });
            View remove = item.findViewById(R.id.yt_search_remove);
            remove.setContentDescription(activity.getString(R.string.yt_search_remove, search));
            remove.setOnClickListener(v -> {
                model.store.removeSearch(search);
                renderSearches();
            });
            items.addView(item);
        }
    }

    private void startSearch() {
        String query = input.getText().toString().trim();
        if (query.isEmpty()) {
            return;
        }
        model.store.addSearch(query);
        hideKeyboard();
        model.loadSearch(query, filters.getCheckedChipId() == R.id.yt_filter_videos
                ? Youtube.FILTER_VIDEOS : Youtube.FILTER_SONGS);
    }

    private InputMethodManager keyboard() {
        return (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
    }

    private void hideKeyboard() {
        keyboard().hideSoftInputFromWindow(input.getWindowToken(), 0);
        input.clearFocus();
    }

    // --- Hiển thị ---

    void show(Page page) {
        if (page != Page.SEARCH) {
            hideKeyboard();
        }
        model.page = page;
        render();
        list.scrollToPosition(0);
    }

    private Row row(Page page) {
        for (Row row : rows) {
            if (row.page == page) {
                return row;
            }
        }
        throw new IllegalArgumentException(page.name());
    }

    /** Danh sách mạng của một trang, null nếu trang đó lấy dữ liệu trên máy. */
    @Nullable
    private Feed feed(Page page) {
        switch (page) {
            case SEARCH: return model.search;
            case SUGGESTIONS: return model.suggestions;
            case TRENDING: return model.trending;
            case PLAYLISTS: return model.playlists;
            case PLAYLIST: return model.playlist;
            default: return null;
        }
    }

    private List<Track> tracks(Page page) {
        Feed feed = feed(page);
        if (feed != null) {
            return feed.tracks;
        }
        return page == Page.RECENT ? model.store.recent()
                : page == Page.FAVORITES ? model.store.favorites()
                : page == Page.QUEUE ? queue() : new ArrayList<>();
    }

    private List<Track> queue() {
        List<Track> tracks = new ArrayList<>();
        if (controller != null) {
            for (int i = 0; i < controller.getMediaItemCount(); i++) {
                tracks.add(Track.fromMediaItem(controller.getMediaItemAt(i)));
            }
        }
        return tracks;
    }

    private String title(Page page) {
        if (page == Page.PLAYLIST && model.openPlaylist != null) {
            return model.openPlaylist.title;
        }
        return activity.getString(page == Page.HOME ? R.string.yt_title
                : page == Page.SEARCH ? R.string.yt_search
                : page == Page.SUGGESTIONS ? R.string.yt_suggestions
                : page == Page.TRENDING ? R.string.yt_tab_trending
                : page == Page.RECENT ? R.string.yt_recent
                : page == Page.FAVORITES ? R.string.yt_favorites
                : page == Page.QUEUE ? R.string.yt_tab_queue : R.string.yt_playlists);
    }

    private void setVisible(int id, boolean visible) {
        root.findViewById(id).setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    private void render() {
        boolean home = model.page == Page.HOME;
        root.<TextView>findViewById(R.id.yt_heading).setText(title(model.page));
        setVisible(R.id.yt_back, !home);
        setVisible(R.id.yt_search, model.page != Page.SEARCH);
        setVisible(R.id.yt_search_bar, model.page == Page.SEARCH);
        setVisible(R.id.yt_home, home);
        setVisible(R.id.yt_list, !home);
        setVisible(R.id.yt_status, !home);
        renderSearches();
        if (home) {
            for (Row row : rows) {
                row.render();
            }
        } else {
            renderList();
        }
    }

    private void renderList() {
        List<Track> tracks = tracks(model.page);
        adapter.setMenuVisible(model.page != Page.PLAYLISTS);
        adapter.set(tracks);
        renderStatus(root.findViewById(R.id.yt_status), model.page, tracks);
    }

    private void renderStatus(View status, Page page, List<Track> tracks) {
        Feed feed = feed(page);
        boolean busy = feed != null && feed.loading;
        boolean failed = feed != null && feed.failed;
        boolean signIn = page == Page.PLAYLISTS && !model.account.isSignedIn();
        // Mới mở ô tìm kiếm, chưa tìm gì
        boolean idle = page == Page.SEARCH && feed.isUntouched();
        status.setVisibility(tracks.isEmpty() && !idle ? View.VISIBLE : View.GONE);
        status.findViewById(R.id.yt_progress).setVisibility(busy ? View.VISIBLE : View.GONE);
        TextView message = status.findViewById(R.id.yt_message);
        message.setVisibility(busy ? View.GONE : View.VISIBLE);
        message.setText(failed && feed.reason != null ? feed.reason : activity.getString(failed ? R.string.yt_error_load
                : signIn ? R.string.yt_playlists_sign_in : emptyText(page)));
        Button action = status.findViewById(R.id.yt_action);
        action.setVisibility(failed || signIn ? View.VISIBLE : View.GONE);
        action.setText(signIn ? R.string.yt_sign_in : R.string.yt_retry);
        action.setOnClickListener(v -> {
            if (signIn) {
                open(LoginActivity.class);
            } else {
                retry(page);
            }
        });
    }

    private static int emptyText(Page page) {
        switch (page) {
            case SEARCH: return R.string.yt_empty_search;
            case TRENDING: return R.string.yt_empty_trending;
            case PLAYLISTS: return R.string.yt_empty_playlists;
            case PLAYLIST: return R.string.yt_empty_playlist;
            case RECENT: return R.string.yt_empty_recent;
            case FAVORITES: return R.string.yt_empty_favorites;
            case QUEUE: return R.string.yt_empty_queue;
            default: return R.string.yt_empty_suggestions;
        }
    }

    private void retry(Page page) {
        switch (page) {
            case SEARCH: startSearch(); break;
            case TRENDING: model.loadTrending(); break;
            case PLAYLISTS: model.loadPlaylists(); break;
            case PLAYLIST: model.loadPlaylist(); break;
            default: model.loadSuggestions(); break;
        }
    }

    @Override
    public void onFeedChanged(Feed feed, @Nullable List<Track> added) {
        for (Row row : rows) {
            if (feed(row.page) == feed) {
                if (added == null) {
                    row.render();
                    row.view.<RecyclerView>findViewById(R.id.yt_row_list).scrollToPosition(0);
                } else {
                    row.adapter.append(added);
                }
            }
        }
        if (feed(model.page) == feed) {
            if (added == null) {
                renderList();
                list.scrollToPosition(0);
            } else {
                adapter.append(added);
            }
        }
    }

    @Override
    public void onLoadMoreFailed() {
        Toast.makeText(activity, R.string.yt_error_load_more, Toast.LENGTH_SHORT).show();
    }

    /** Trạng thái phát còn đổi khi trình phát nhúng đang chạy, nên AutoCar cũng gọi hàm này. */
    public void renderPlayButton() {
        boolean pause = NowPlaying.isPlaying();
        ImageButton play = root.findViewById(R.id.yt_mini_play);
        play.setImageResource(pause ? R.drawable.yt_ic_pause : R.drawable.yt_ic_play);
        play.setContentDescription(activity.getString(pause ? R.string.yt_pause : R.string.yt_play));
    }

    private void onPlayerChanged() {
        MediaItem item = controller == null ? null : controller.getCurrentMediaItem();
        setVisible(R.id.yt_mini, item != null);
        String id = item == null ? "" : item.mediaId;
        adapter.setPlaying(id);
        for (Row row : rows) {
            row.adapter.setPlaying(id);
        }
        if (model.page == Page.QUEUE && queueChanged()) {
            renderList();
        }
        renderPlayButton();
        if (item == null || id.equals(playingId)) {
            return;
        }
        playingId = id;
        Track track = Track.fromMediaItem(item);
        root.<TextView>findViewById(R.id.yt_mini_title).setText(track.title);
        root.<TextView>findViewById(R.id.yt_mini_artist).setText(track.artist);
        Glide.with(root).load(track.thumbnail).centerCrop()
                .placeholder(R.drawable.yt_artwork_placeholder).error(R.drawable.yt_artwork_placeholder)
                .into(root.<ImageView>findViewById(R.id.yt_mini_image));
        if (model.page == Page.HOME) {
            row(Page.RECENT).render();
        }
    }

    private boolean queueChanged() {
        List<Track> shown = adapter.tracks();
        List<Track> queue = queue();
        if (shown.size() != queue.size()) {
            return true;
        }
        for (int i = 0; i < shown.size(); i++) {
            if (!shown.get(i).id.equals(queue.get(i).id)) {
                return true;
            }
        }
        return false;
    }

    // --- Thao tác với bài nhạc ---

    /** page là null với danh sách dọc. */
    private TrackAdapter.Listener listener(@Nullable Page page) {
        return new TrackAdapter.Listener() {
            @Override
            public void onClick(int position) {
                YoutubePage.this.onClick(page == null ? model.page : page, position);
            }

            @Override
            public void onMenu(View anchor, int position) {
                YoutubePage.this.onMenu(page == null ? model.page : page, anchor, position);
            }
        };
    }

    void onClick(Page page, int position) {
        List<Track> tracks = page == model.page ? adapter.tracks() : row(page).adapter.tracks();
        Track track = tracks.get(position);
        if (page == Page.PLAYLISTS) {
            model.openPlaylist = track;
            show(Page.PLAYLIST);
            model.loadPlaylist();
            return;
        }
        if (controller == null) {
            return;
        }
        if (page == Page.QUEUE) {
            controller.seekTo(position, C.TIME_UNSET);
        } else if (page == Page.SEARCH || page == Page.SUGGESTIONS) {
            // Phát bài này rồi tới các bài liên quan, không theo danh sách đang hiện
            controller.setMediaItem(track.toMixItem());
        } else {
            List<MediaItem> items = new ArrayList<>(tracks.size());
            for (Track each : tracks) {
                items.add(each.toMediaItem());
            }
            controller.setMediaItems(items, position, C.TIME_UNSET);
        }
        controller.prepare();
        controller.play();
        if (PlaybackSettings.isVideo(activity)) {
            open(VideoActivity.class);
        }
    }

    private void onMenu(Page page, View anchor, int position) {
        if (page == Page.PLAYLISTS) {
            return;
        }
        Track track = (page == model.page ? adapter : row(page).adapter).tracks().get(position);
        PopupMenu popup = new PopupMenu(anchor.getContext(), anchor);
        if (page == Page.QUEUE) {
            popup.getMenu().add(0, MENU_REMOVE, 0, R.string.yt_remove_from_queue);
        } else {
            popup.getMenu().add(0, MENU_PLAY_NEXT, 0, R.string.yt_play_next);
            popup.getMenu().add(0, MENU_ADD_QUEUE, 1, R.string.yt_add_to_queue);
        }
        popup.getMenu().add(0, MENU_FAVORITE, 2, model.store.isFavorite(track.id)
                ? R.string.yt_remove_favorite : R.string.yt_add_favorite);
        popup.getMenu().add(0, MENU_DOWNLOAD, 3, R.string.yt_download);
        popup.setOnMenuItemClickListener(item -> {
            onMenuAction(item.getItemId(), track, position);
            return true;
        });
        popup.show();
    }

    private void onMenuAction(int action, Track track, int position) {
        if (action == MENU_DOWNLOAD) {
            downloads.download(track);
            return;
        }
        if (action == MENU_FAVORITE) {
            model.store.toggleFavorite(track);
            render();
            return;
        }
        if (controller == null) {
            return;
        }
        if (action == MENU_REMOVE) {
            if (position < controller.getMediaItemCount()
                    && controller.getMediaItemAt(position).mediaId.equals(track.id)) {
                controller.removeMediaItem(position);
            }
            return;
        }
        boolean wasEmpty = controller.getMediaItemCount() == 0;
        int index = action == MENU_PLAY_NEXT && !wasEmpty
                ? controller.getCurrentMediaItemIndex() + 1 : controller.getMediaItemCount();
        controller.addMediaItem(index, track.toMediaItem());
        if (wasEmpty) {
            controller.prepare();
            controller.play();
        }
        Toast.makeText(activity, R.string.yt_added_to_queue, Toast.LENGTH_SHORT).show();
    }
}
