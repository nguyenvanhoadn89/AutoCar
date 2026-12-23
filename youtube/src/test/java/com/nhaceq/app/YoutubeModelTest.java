package com.nhaceq.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;

import androidx.test.core.app.ApplicationProvider;

import com.nhaceq.app.yt.Youtube;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/** Danh sách YouTube khi mạng chập chờn. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 23)
public class YoutubeModelTest {
    private final AtomicInteger calls = new AtomicInteger();
    private volatile int failuresLeft;
    private volatile String id = "a";
    private YoutubeModel model;

    @Before
    public void create() {
        ReflectionHelpers.setStaticField(YoutubeModel.class, "instance", null);
        model = YoutubeModel.get(ApplicationProvider.getApplicationContext());
        model.listener = new YoutubeModel.Listener() {
            @Override
            public void onFeedChanged(YoutubeModel.Feed feed, List<Track> added) {
            }

            @Override
            public void onLoadMoreFailed() {
            }
        };
    }

    private Youtube.Source source() throws IOException {
        calls.incrementAndGet();
        if (failuresLeft > 0) {
            failuresLeft--;
            throw new IOException("mất mạng");
        }
        return new Youtube.Source() {
            @Override
            public List<Track> nextPage() {
                return Collections.singletonList(new Track(id, "Bài " + id, "", "", 1));
            }

            @Override
            public boolean hasMore() {
                return false;
            }
        };
    }

    private void waitFor(BooleanSupplier done) throws InterruptedException {
        for (int i = 0; i < 500 && !done.getAsBoolean(); i++) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(20);
        }
        assertTrue(done.getAsBoolean());
    }

    @Test
    public void shortOutageIsNotShown() throws Exception {
        failuresLeft = 2;
        model.load(model.trending, this::source, true);
        waitFor(() -> !model.trending.loading);
        assertFalse(model.trending.failed);
        assertEquals(1, model.trending.tracks.size());
        assertEquals(3, calls.get());
    }

    @Test
    public void failedListLoadsByItselfWhenNetworkReturns() throws Exception {
        failuresLeft = 3;
        model.load(model.trending, this::source, true);
        waitFor(() -> model.trending.failed);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(11));
        waitFor(() -> model.trending.tracks.size() == 1);
        assertFalse(model.trending.failed);
    }

    @Test
    public void oldListStaysWhenRefreshFails() throws Exception {
        model.load(model.trending, this::source, true);
        waitFor(() -> model.trending.tracks.size() == 1);
        failuresLeft = 3;
        id = "b";
        model.load(model.trending, this::source, true);
        waitFor(() -> !model.trending.loading);
        assertEquals("a", model.trending.tracks.get(0).id);
        assertFalse(model.trending.failed);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(11));
        waitFor(() -> model.trending.tracks.get(0).id.equals("b"));
        assertEquals(1, model.trending.tracks.size());
    }
}
