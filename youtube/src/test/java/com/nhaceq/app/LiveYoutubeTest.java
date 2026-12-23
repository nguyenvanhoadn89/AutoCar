package com.nhaceq.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import com.nhaceq.app.yt.HttpDownloader;
import com.nhaceq.app.yt.Youtube;

import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import okhttp3.Request;
import okhttp3.Response;

/** Kiểm tra với YouTube thật. Chạy: gradlew testDebugUnitTest -Plive */
public class LiveYoutubeTest {
    @Before
    public void onlyWhenRequested() {
        assumeTrue(Boolean.getBoolean("live"));
    }

    @Test
    public void songs() throws Exception {
        searchAndDownload(Youtube.FILTER_SONGS);
    }

    @Test
    public void videos() throws Exception {
        searchAndDownload(Youtube.FILTER_VIDEOS);
    }

    @Test
    public void suggestionsForNewAndReturningListeners() throws Exception {
        for (List<String> recent : Arrays.asList(Collections.<String>emptyList(),
                Collections.singletonList("KIvToUOc2Tc"))) {
            Youtube.Suggestions suggestions = new Youtube.Suggestions(recent);
            Set<String> ids = new HashSet<>();
            for (int page = 0; page < 2; page++) {
                List<Track> tracks = suggestions.nextPage();
                assertFalse(tracks.isEmpty());
                for (Track track : tracks) {
                    assertTrue(ids.add(track.id));
                    System.out.println("gợi ý: " + track.title);
                }
                assertTrue(suggestions.hasMore());
            }
        }
    }

    @Test
    public void chartsHaveManySongs() throws Exception {
        for (boolean vietnam : new boolean[]{true, false}) {
            List<Track> chart = Youtube.chart(vietnam).nextPage();
            assertTrue(chart.size() >= 50);
            System.out.println("thịnh hành " + vietnam + ": " + chart.size() + " bài, đầu bảng "
                    + chart.get(0).title + " / " + chart.get(1).title + " / " + chart.get(2).title);
        }
    }

    @Test
    public void videoRespectsQualityLimit() throws Exception {
        assertTrue(Youtube.videoUrl("KIvToUOc2Tc", 480).contains("itag=135"));
        assertTrue(Youtube.videoUrl("KIvToUOc2Tc", 720).contains("itag=136"));
    }

    private static void searchAndDownload(String filter) throws Exception {
        Youtube.Source search = Youtube.search("sơn tùng", filter);
        List<Track> first = search.nextPage();
        assertFalse(first.isEmpty());
        assertTrue(search.hasMore());
        List<Track> second = search.nextPage();
        assertFalse(second.isEmpty());
        System.out.println(filter + ": " + first.size() + " + " + second.size());
        for (Track track : first.subList(0, 3)) {
            System.out.println(track.id + " | " + track.title + " | " + track.artist + " | "
                    + Track.formatTime(track.durationSeconds) + " | " + track.thumbnail);
            try (Response response = HttpDownloader.CLIENT.newCall(new Request.Builder()
                    .url(Youtube.audioUrl(track.id))
                    .header("User-Agent", HttpDownloader.USER_AGENT)
                    .header("Range", "bytes=0-524287").build()).execute()) {
                assertEquals(206, response.code());
                assertEquals(524288, response.body().bytes().length);
                System.out.println("  " + response.header("Content-Type") + " " + response.header("Content-Range"));
            }
        }
    }
}