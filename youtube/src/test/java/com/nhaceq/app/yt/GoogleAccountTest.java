package com.nhaceq.app.yt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import androidx.test.core.app.ApplicationProvider;

import com.nhaceq.app.Track;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.List;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;

/** Kiểm tra đăng nhập và đọc playlist với máy chủ Google giả lập. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 23)
public class GoogleAccountTest {
    private final MockWebServer server = new MockWebServer();
    private GoogleAccount account;

    @Before
    public void start() throws Exception {
        server.start();
        account = open();
    }

    @After
    public void stop() throws Exception {
        server.shutdown();
    }

    private GoogleAccount open() {
        return new GoogleAccount(ApplicationProvider.getApplicationContext(), "id", "secret",
                server.url("/auth/"), server.url("/api/"));
    }

    private void reply(int code, String json) {
        server.enqueue(new MockResponse().setResponseCode(code).setBody(json));
    }

    private void signIn() throws Exception {
        reply(200, "{'device_code':'dev','user_code':'ABCD-EFGH','verification_url':'https://www.google.com/device','expires_in':1800,'interval':5}");
        GoogleAccount.DeviceCode code = account.requestCode();
        assertEquals("ABCD-EFGH", code.userCode);
        assertTrue(server.takeRequest().getBody().readUtf8().contains("youtube.readonly"));

        reply(428, "{'error':'authorization_pending'}");
        assertEquals(GoogleAccount.PollResult.PENDING, account.poll(code));
        reply(403, "{'error':'slow_down'}");
        assertEquals(GoogleAccount.PollResult.PENDING, account.poll(code));
        assertEquals(10, code.intervalSeconds());
        assertFalse(account.isSignedIn());

        reply(200, "{'access_token':'at1','refresh_token':'rt','expires_in':3600}");
        assertEquals(GoogleAccount.PollResult.SIGNED_IN, account.poll(code));
        assertTrue(account.isSignedIn());
        for (int i = 0; i < 3; i++) {
            server.takeRequest();
        }
    }

    @Test
    public void readsPlaylistsAndSkipsDeletedVideos() throws Exception {
        signIn();
        reply(200, "{'items':[{'id':'PL1','snippet':{'title':'Nhạc chill','thumbnails':{'medium':{'url':'https://i/1.jpg'}}},'contentDetails':{'itemCount':7}}]}");
        Youtube.Source playlists = account.playlists();
        List<Track> found = playlists.nextPage();
        assertEquals("Bearer at1", server.takeRequest().getHeader("Authorization"));
        assertEquals(2, found.size());
        assertEquals("LL", found.get(0).id);
        assertEquals("Nhạc chill", found.get(1).title);
        assertEquals("7 bài", found.get(1).artist);
        assertFalse(playlists.hasMore());

        reply(200, "{'nextPageToken':'p2','items':[{'snippet':{'title':'Deleted video','resourceId':{'videoId':'x'}}}]}");
        reply(200, "{'items':[{'snippet':{'title':'Lạc Trôi','videoOwnerChannelTitle':'Sơn Tùng M-TP - Topic','resourceId':{'videoId':'v1'}}}]}");
        List<Track> items = account.playlistItems("PL1").nextPage();
        assertTrue(server.takeRequest().getPath().contains("playlistId=PL1"));
        assertTrue(server.takeRequest().getPath().contains("pageToken=p2"));
        assertEquals(1, items.size());
        assertEquals("v1", items.get(0).id);
        assertEquals("Sơn Tùng M-TP", items.get(0).artist);
    }

    @Test
    public void refreshesAfterRestartAndSignsOutWhenRevoked() throws Exception {
        signIn();
        account = open(); // mở lại app: chỉ còn refresh token
        reply(200, "{'access_token':'at2','expires_in':3600}");
        reply(200, "{'items':[]}");
        account.playlists().nextPage();
        assertTrue(server.takeRequest().getBody().readUtf8().contains("refresh_token=rt"));
        assertEquals("Bearer at2", server.takeRequest().getHeader("Authorization"));

        account = open();
        reply(400, "{'error':'invalid_grant'}");
        assertThrows(GoogleAccount.SignedOutException.class, () -> account.playlists().nextPage());
        assertFalse(account.isSignedIn());
    }

    @Test
    public void explainsWhyGoogleRefused() throws Exception {
        String[][] cases = {
                {"{'error':{'code':403,'errors':[{'reason':'accessNotConfigured'}],'details':[{'reason':'SERVICE_DISABLED'}]}}", "YouTube Data API v3"},
                {"{'error':{'code':403,'errors':[{'reason':'insufficientPermissions'}],'details':[{'reason':'ACCESS_TOKEN_SCOPE_INSUFFICIENT'}]}}", "đánh dấu"},
                {"{'error':{'code':403,'errors':[{'reason':'quotaExceeded'}]}}", "ngày mai"},
                {"{'error':{'code':500,'message':'Backend'}}", "Backend"}};
        signIn();
        for (String[] each : cases) {
            reply(403, each[0]);
            Exception e = assertThrows(GoogleAccount.ApiException.class, () -> account.playlists().nextPage());
            assertTrue(e.getMessage(), e.getMessage().contains(each[1]));
            assertTrue("vẫn còn đăng nhập", account.isSignedIn());
        }
    }

    @Test
    public void asksToSignInAgainWhenTheClientIdChanged() throws Exception {
        signIn();
        account = open();
        reply(401, "{'error':'unauthorized_client'}");
        assertThrows(GoogleAccount.SignedOutException.class, () -> account.playlists().nextPage());
        assertFalse(account.isSignedIn());
    }

    @Test
    public void expiredTokenIsRenewedInsteadOfSigningOut() throws Exception {
        signIn();
        reply(401, "{}"); // đầu xe ngủ lâu, mã đã hết hạn
        reply(200, "{'access_token':'at2','expires_in':3600}");
        reply(200, "{'items':[]}");
        assertEquals(1, account.playlists().nextPage().size());
        assertTrue(account.isSignedIn());
        assertEquals("Bearer at1", server.takeRequest().getHeader("Authorization"));
        server.takeRequest();
        assertEquals("Bearer at2", server.takeRequest().getHeader("Authorization"));
    }

    @Test
    public void signOutRevokesToken() throws Exception {
        signIn();
        reply(200, "");
        account.signOut();
        assertFalse(account.isSignedIn());
        assertTrue(server.takeRequest().getBody().readUtf8().contains("token=rt"));
    }
}