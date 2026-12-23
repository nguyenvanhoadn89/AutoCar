package com.nhaceq.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.List;

/** Lưu danh sách yêu thích và nghe gần đây trên máy. Chỉ dùng từ luồng giao diện. */
public final class TrackStore {
    private static final int MAX_RECENT = 100;
    private static TrackStore instance;

    private final SharedPreferences prefs;
    private final List<Track> favorites;
    private final List<Track> recent;

    private TrackStore(Context context) {
        prefs = context.getSharedPreferences("library", Context.MODE_PRIVATE);
        favorites = load("favorites");
        recent = load("recent");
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