package com.nhaceq.app.yt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import okhttp3.Request;
import okhttp3.Response;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 23)
public class HlsTest {
    private static String variant(String codec, String size, int fps, String group, String uri) {
        return "#EXT-X-STREAM-INF:BANDWIDTH=1000,CODECS=\"" + codec + ",mp4a.40.2\",RESOLUTION=" + size
                + ",FRAME-RATE=" + fps + ",AUDIO=\"" + group + "\",SUBTITLES=\"vtt\"\n" + uri + "\n";
    }

    private static final String MASTER = "#EXTM3U\n"
            + "#EXT-X-MEDIA:URI=\"https://a/233\",TYPE=AUDIO,GROUP-ID=\"233\",NAME=\"Default\",DEFAULT=YES\n"
            + "#EXT-X-MEDIA:URI=\"https://a/234\",TYPE=AUDIO,GROUP-ID=\"234\",NAME=\"Default\",DEFAULT=YES\n"
            + "#EXT-X-MEDIA:URI=\"https://a/dub\",TYPE=AUDIO,GROUP-ID=\"234\",NAME=\"English\",DEFAULT=NO\n"
            + "#EXT-X-MEDIA:URI=\"https://a/sub\",TYPE=SUBTITLES,GROUP-ID=\"vtt\",NAME=\"English\"\n"
            + variant("avc1.4D4015", "426x182", 24, "233", "https://v/240")
            + variant("avc1.4D401E", "640x272", 24, "234", "https://v/360")
            + variant("avc1.4D401F", "640x272", 60, "234", "https://v/360p60")
            + variant("vp09.00.21", "640x272", 24, "234", "https://v/360vp9")
            + variant("avc1.4D401F", "854x362", 24, "234", "https://v/480");

    @Test
    public void picksOneStreamTheCarCanPlay() throws Exception {
        assertEquals("https://a/234", YoutubeHls.audioPlaylist(MASTER));
        String video = YoutubeHls.videoPlaylist(MASTER, 360);
        assertTrue(video, video.endsWith("https://v/360\n"));
        assertTrue(video.contains("https://a/234"));
        assertFalse(video, video.contains("233") || video.contains("SUBTITLES") || video.contains("480"));
        assertTrue(YoutubeHls.videoPlaylist(MASTER, 240).endsWith("https://v/240\n"));
        assertThrows(IOException.class, () -> YoutubeHls.audioPlaylist("#EXTM3U\n"));
    }

    /** YouTube từ chối nhất thời thì phải thử lại chứ không bỏ cuộc ngay. */
    @Test
    public void retriesWhenYoutubeRefusesForAMoment() throws Exception {
        List<Long> waits = new ArrayList<>();
        int[] calls = {0};
        assertEquals("ok", Youtube.patiently(() -> {
            if (++calls[0] < 3) {
                throw new SignInConfirmNotBotException("bot");
            }
            return "ok";
        }, waits::add));
        assertEquals(java.util.Arrays.asList(1000L, 2000L), waits);
        calls[0] = 0;
        assertThrows(SignInConfirmNotBotException.class, () -> Youtube.patiently(() -> {
            calls[0]++;
            throw new SignInConfirmNotBotException("bot");
        }, ms -> { }));
        assertEquals(4, calls[0]);
    }

    /** Tải trọn mọi đoạn của nhiều bài, đúng cách trình phát tải. */
    @Test
    public void liveSongsDownloadCompletely() throws Exception {
        assumeTrue(Boolean.getBoolean("live"));
        int segments = 0;
        for (String id : new String[]{"L9igl6Q7LM4", "KIvToUOc2Tc", "qHpE45b4INk", "cnHHCR7EW10"}) {
            long started = System.nanoTime();
            String url = Youtube.hlsUrl(id);
            System.out.println("lấy địa chỉ " + (System.nanoTime() - started) / 1_000_000 + " ms");
            String playlist = get(YoutubeHls.audioPlaylist(get(url)));
            for (String line : playlist.split("\n")) {
                if (line.startsWith("https")) {
                    assertFalse(get(line).isEmpty());
                    segments++;
                }
            }
        }
        System.out.println("HLS: " + segments + " đoạn đều tải được");
        assertTrue(segments > 50);
    }

    private static String get(String url) throws IOException {
        try (Response response = HttpDownloader.CLIENT.newCall(new Request.Builder().url(url)
                .header("User-Agent", HttpDownloader.USER_AGENT).build()).execute()) {
            assertEquals(200, response.code());
            return response.body().string();
        }
    }
}
