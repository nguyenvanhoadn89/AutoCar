package com.nhaceq.app.yt;

import android.content.Context;
import android.content.SharedPreferences;

import com.nhaceq.app.BuildConfig;
import com.nhaceq.app.Track;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import okhttp3.FormBody;
import okhttp3.HttpUrl;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Đăng nhập Google theo kiểu thiết bị (nhập mã tại google.com/device) và đọc playlist qua YouTube
 * Data API với quyền chỉ đọc. Trừ các hàm kiểm tra trạng thái, mọi hàm đều gọi mạng.
 */
public final class GoogleAccount {
    private static final String SCOPE = "https://www.googleapis.com/auth/youtube.readonly";
    private static final String DEVICE_GRANT = "urn:ietf:params:oauth:grant-type:device_code";
    /** Playlist đặc biệt chứa các video đã bấm thích. */
    private static final String LIKED_PLAYLIST = "LL";
    private static GoogleAccount instance;

    private final SharedPreferences prefs;
    private final String clientId;
    private final String clientSecret;
    private final HttpUrl authBase;
    private final HttpUrl apiBase;
    private String accessToken;
    private long accessTokenExpiresAt;

    GoogleAccount(Context context, String clientId, String clientSecret,
            HttpUrl authBase, HttpUrl apiBase) {
        prefs = context.getSharedPreferences("account", Context.MODE_PRIVATE);
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.authBase = authBase;
        this.apiBase = apiBase;
    }

    public static synchronized GoogleAccount get(Context context) {
        if (instance == null) {
            instance = new GoogleAccount(context.getApplicationContext(),
                    BuildConfig.OAUTH_CLIENT_ID, BuildConfig.OAUTH_CLIENT_SECRET,
                    HttpUrl.get("https://oauth2.googleapis.com/"),
                    HttpUrl.get("https://www.googleapis.com/youtube/v3/"));
        }
        return instance;
    }

    /** Phiên đăng nhập đã hết hạn hoặc bị thu hồi. */
    public static final class SignedOutException extends IOException {
        SignedOutException() {
            super("Cần đăng nhập lại Google");
        }
    }

    /** Mã người dùng cần nhập trên trang của Google. */
    public static final class DeviceCode {
        public final String userCode;
        public final String verificationUrl;
        public final long expiresInSeconds;
        private final String deviceCode;
        private int intervalSeconds;

        DeviceCode(JSONObject o) throws JSONException {
            userCode = o.getString("user_code");
            verificationUrl = o.getString("verification_url");
            expiresInSeconds = o.getLong("expires_in");
            deviceCode = o.getString("device_code");
            intervalSeconds = o.optInt("interval", 5);
        }

        /** Số giây phải chờ giữa hai lần hỏi. */
        public int intervalSeconds() {
            return intervalSeconds;
        }
    }

    public enum PollResult { PENDING, SIGNED_IN, DENIED, EXPIRED }

    private static final class Reply {
        final int code;
        final JSONObject json;

        Reply(int code, JSONObject json) {
            this.code = code;
            this.json = json;
        }
    }

    /** App đã được khai báo mã OAuth lúc build hay chưa. */
    public boolean isConfigured() {
        return !clientId.isEmpty() && !clientSecret.isEmpty();
    }

    public boolean isSignedIn() {
        return prefs.contains("refresh_token");
    }

    public DeviceCode requestCode() throws IOException {
        Reply reply = post("device/code", new FormBody.Builder()
                .add("client_id", clientId).add("scope", SCOPE).build());
        try {
            if (reply.code != 200) {
                throw new IOException("Google từ chối: " + reply.json.optString("error"));
            }
            return new DeviceCode(reply.json);
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    public PollResult poll(DeviceCode code) throws IOException {
        Reply reply = post("token", new FormBody.Builder()
                .add("client_id", clientId).add("client_secret", clientSecret)
                .add("device_code", code.deviceCode).add("grant_type", DEVICE_GRANT).build());
        if (reply.code == 200) {
            synchronized (this) {
                saveAccessToken(reply.json);
                prefs.edit().putString("refresh_token", reply.json.optString("refresh_token")).apply();
            }
            return PollResult.SIGNED_IN;
        }
        String error = reply.json.optString("error");
        switch (error) {
            case "authorization_pending":
                return PollResult.PENDING;
            case "slow_down":
                code.intervalSeconds += 5;
                return PollResult.PENDING;
            case "access_denied":
                return PollResult.DENIED;
            case "expired_token":
            case "invalid_grant":
                return PollResult.EXPIRED;
            default:
                throw new IOException("Google từ chối: " + error);
        }
    }

    /** Xoá phiên trên máy ngay, sau đó thu hồi quyền phía Google. */
    public void signOut() throws IOException {
        String token = prefs.getString("refresh_token", null);
        forget();
        if (token != null) {
            post("revoke", new FormBody.Builder().add("token", token).build());
        }
    }

    private synchronized void forget() {
        accessToken = null;
        prefs.edit().clear().apply();
    }

    private synchronized String accessToken() throws IOException {
        if (accessToken != null && System.nanoTime() - accessTokenExpiresAt < 0) {
            return accessToken;
        }
        String refreshToken = prefs.getString("refresh_token", null);
        if (refreshToken == null) {
            throw new SignedOutException();
        }
        Reply reply = post("token", new FormBody.Builder()
                .add("client_id", clientId).add("client_secret", clientSecret)
                .add("refresh_token", refreshToken).add("grant_type", "refresh_token").build());
        if (reply.code != 200) {
            String error = reply.json.optString("error");
            // unauthorized_client: phiên cũ do client id khác cấp, app đã đổi client id nên phải đăng nhập lại
            if (error.equals("invalid_grant") || error.equals("unauthorized_client")) {
                forget();
                throw new SignedOutException();
            }
            throw new IOException("Không làm mới được phiên: " + error);
        }
        saveAccessToken(reply.json);
        return accessToken;
    }

    private void saveAccessToken(JSONObject json) {
        accessToken = json.optString("access_token");
        // Làm mới sớm một phút để không hết hạn giữa chừng
        accessTokenExpiresAt = System.nanoTime() + (json.optLong("expires_in") - 60) * 1_000_000_000L;
    }

    /** Các playlist của người dùng; mỗi mục có id là mã playlist và artist là số bài. */
    public Youtube.Source playlists() {
        return new ApiSource(apiBase.newBuilder().addPathSegment("playlists")
                .addQueryParameter("part", "snippet,contentDetails")
                .addQueryParameter("mine", "true").build()) {
            private boolean likedAdded;

            @Override
            void parse(JSONArray items, List<Track> into) throws JSONException {
                if (!likedAdded) {
                    likedAdded = true;
                    into.add(new Track(LIKED_PLAYLIST, "Video đã thích", "", "", 0));
                }
                for (int i = 0; i < items.length(); i++) {
                    JSONObject item = items.getJSONObject(i);
                    JSONObject snippet = item.getJSONObject("snippet");
                    int count = item.getJSONObject("contentDetails").optInt("itemCount");
                    into.add(new Track(item.getString("id"), snippet.getString("title"),
                            count + " bài", thumbnail(snippet), 0));
                }
            }
        };
    }

    /** Các bài trong một playlist. */
    public Youtube.Source playlistItems(String playlistId) {
        return new ApiSource(apiBase.newBuilder().addPathSegment("playlistItems")
                .addQueryParameter("part", "snippet")
                .addQueryParameter("playlistId", playlistId).build()) {
            @Override
            void parse(JSONArray items, List<Track> into) throws JSONException {
                for (int i = 0; i < items.length(); i++) {
                    JSONObject snippet = items.getJSONObject(i).getJSONObject("snippet");
                    String channel = snippet.optString("videoOwnerChannelTitle");
                    if (channel.isEmpty()) {
                        continue; // video đã xoá hoặc riêng tư
                    }
                    into.add(new Track(snippet.getJSONObject("resourceId").getString("videoId"),
                            snippet.getString("title"), channel.replaceFirst(" - Topic$", ""),
                            thumbnail(snippet), 0));
                }
            }
        };
    }

    /** Google từ chối yêu cầu; lời báo viết cho người dùng đọc. */
    public static final class ApiException extends IOException {
        ApiException(int code, JSONObject json) {
            super(explain(code, json));
        }

        private static String explain(int code, JSONObject json) {
            String all = json.toString();
            if (all.contains("SERVICE_DISABLED") || all.contains("accessNotConfigured")) {
                return "Dự án Google của app chưa bật YouTube Data API v3. Bật trong Google Cloud Console, chờ vài phút rồi thử lại.";
            }
            if (all.contains("SCOPE_INSUFFICIENT") || all.contains("insufficientPermissions")) {
                return "Tài khoản chưa cho app xem YouTube. Đăng xuất rồi đăng nhập lại, nhớ đánh dấu vào ô cho phép xem YouTube.";
            }
            if (all.contains("quotaExceeded") || all.contains("dailyLimitExceeded")) {
                return "App đã dùng hết lượt hỏi Google của hôm nay. Thử lại vào ngày mai.";
            }
            if (all.contains("youtubeSignupRequired") || all.contains("channelNotFound")) {
                return "Tài khoản này chưa có kênh YouTube nên không có playlist. Tạo kênh trên youtube.com rồi thử lại.";
            }
            JSONObject error = json.optJSONObject("error");
            return "Google từ chối (mã " + code + ")" + (error == null ? "" : ": " + error.optString("message"));
        }
    }

    private abstract class ApiSource implements Youtube.Source {
        private final HttpUrl url;
        private String nextToken = "";

        ApiSource(HttpUrl url) {
            this.url = url;
        }

        abstract void parse(JSONArray items, List<Track> into) throws JSONException;

        @Override
        public List<Track> nextPage() throws IOException {
            List<Track> tracks = new ArrayList<>();
            // Trang chỉ toàn video đã xoá thì đọc tiếp trang sau
            while (tracks.isEmpty() && hasMore()) {
                HttpUrl.Builder page = url.newBuilder().addQueryParameter("maxResults", "50");
                if (!nextToken.isEmpty()) {
                    page.addQueryParameter("pageToken", nextToken);
                }
                Reply reply = get(page.build());
                if (reply.code == 401) {
                    // Đầu xe vừa ngủ dậy: đồng hồ đếm đứng yên nên mã đã hết hạn mà không biết
                    dropAccessToken();
                    reply = get(page.build());
                }
                if (reply.code == 401) {
                    forget();
                    throw new SignedOutException();
                }
                if (reply.code != 200) {
                    throw new ApiException(reply.code, reply.json);
                }
                try {
                    parse(reply.json.getJSONArray("items"), tracks);
                } catch (JSONException e) {
                    throw new IOException(e);
                }
                nextToken = reply.json.has("nextPageToken")
                        ? reply.json.optString("nextPageToken") : null;
            }
            return tracks;
        }

        @Override
        public boolean hasMore() {
            return nextToken != null;
        }
    }

    private synchronized void dropAccessToken() {
        accessToken = null;
    }

    private Reply get(HttpUrl url) throws IOException {
        return send(new Request.Builder().url(url)
                .header("Authorization", "Bearer " + accessToken()).build());
    }

    private static String thumbnail(JSONObject snippet) {
        JSONObject all = snippet.optJSONObject("thumbnails");
        for (String size : new String[]{"high", "medium", "default"}) {
            JSONObject image = all == null ? null : all.optJSONObject(size);
            if (image != null) {
                return image.optString("url");
            }
        }
        return "";
    }

    private Reply post(String path, FormBody body) throws IOException {
        return send(new Request.Builder()
                .url(authBase.newBuilder().addPathSegments(path).build()).post(body).build());
    }

    private static Reply send(Request request) throws IOException {
        try (Response response = HttpDownloader.CLIENT.newCall(request).execute()) {
            String text = response.body().string();
            return new Reply(response.code(), text.isEmpty() ? new JSONObject() : new JSONObject(text));
        } catch (JSONException e) {
            throw new IOException("Phản hồi không hợp lệ từ Google", e);
        }
    }
}