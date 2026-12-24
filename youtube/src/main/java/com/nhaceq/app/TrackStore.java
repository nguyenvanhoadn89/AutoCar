package com.nhaceq.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Lưu danh sách yêu thích, nghe gần đây và từ khoá đã tìm trên máy. Chỉ dùng từ luồng giao diện. */
public final class TrackStore {
    private static final int MAX_RECENT = 100;
    private static final int MAX_SEARCHES = 50;
    private static TrackStore instance;

    private final SharedPreferences prefs;
    private final List<Track> favorites;
    private final List<Track> recent;
    private final List<String> searches = new ArrayList<>();

    private TrackStore(Context context) {
        prefs = context.getSharedPreferences("library", Context.MODE_PRIVATE);
        favorites = load("favorites");
        recent = load("recent");
        try {
            JSONArray array = new JSONArray(prefs.getString("searches", "[]"));
            for (int i = 0; i < array.length(); i++) {
                searches.add(array.getString(i));
            }
        } catch (JSONException e) {
            android.util.Log.e("TrackStore", "Dữ liệu từ khoá bị hỏng", e);
        }
    }

    public static TrackStore get(Context context) {
        if (instance == null) {
            instance = new TrackStore(context.getApplicationContext());
        }
        return instance;
    }

    public List<Track> favorites() {
        return new ArrayList<>(favorites);
    }

    public List<Track> recent() {
        return new ArrayList<>(recent);
    }

    public boolean isFavorite(String id) {
        return indexOf(favorites, id) >= 0;
    }

    /** Trả về true nếu bài vừa được thêm vào yêu thích. */
    public boolean toggleFavorite(Track track) {
        int index = indexOf(favorites, track.id);
        if (index >= 0) {
            favorites.remove(index);
        } else {
            favorites.add(0, track);
        }
        save("favorites", favorites);
        return index < 0;
    }

    public void addRecent(Track track) {
        int index = indexOf(recent, track.id);
        if (index >= 0) {
            recent.remove(index);
        }
        recent.add(0, track);
        while (recent.size() > MAX_RECENT) {
            recent.remove(recent.size() - 1);
        }
        save("recent", recent);
    }

    /** Từ khoá đã tìm có chứa [typed], mới nhất trước. Không phân biệt hoa thường và dấu: "lac troi" ra "Lạc trôi". */
    public List<String> searches(String typed) {
        String wanted = plain(typed);
        List<String> result = new ArrayList<>();
        for (String search : searches) {
            if (plain(search).contains(wanted)) {
                result.add(search);
            }
        }
        return result;
    }

    public void addSearch(String text) {
        for (int i = searches.size() - 1; i >= 0; i--) {
            if (searches.get(i).equalsIgnoreCase(text)) {
                searches.remove(i);
            }
        }
        searches.add(0, text);
        while (searches.size() > MAX_SEARCHES) {
            searches.remove(searches.size() - 1);
        }
        saveSearches();
    }

    public void removeSearch(String text) {
        searches.remove(text);
        saveSearches();
    }

    public void clearSearches() {
        searches.clear();
        saveSearches();
    }

    private void saveSearches() {
        prefs.edit().putString("searches", new JSONArray(searches).toString()).apply();
    }

    private static String plain(String text) {
        return Normalizer.normalize(text.trim().toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").replace('đ', 'd');
    }

    private static int indexOf(List<Track> list, String id) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(id)) {
                return i;
            }
        }
        return -1;
    }

    private List<Track> load(String key) {
        List<Track> result = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(prefs.getString(key, "[]"));
            for (int i = 0; i < array.length(); i++) {
                result.add(Track.fromJson(array.getJSONObject(i)));
            }
        } catch (JSONException e) {
            android.util.Log.e("TrackStore", "Dữ liệu " + key + " bị hỏng", e);
        }
        return result;
    }

    private void save(String key, List<Track> list) {
        JSONArray array = new JSONArray();
        try {
            for (Track track : list) {
                array.put(track.toJson());
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        prefs.edit().putString(key, array.toString()).apply();
    }
}