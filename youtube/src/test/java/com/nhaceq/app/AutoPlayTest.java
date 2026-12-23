package com.nhaceq.app;

import static org.junit.Assert.assertEquals;

import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;

import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 23)
public class AutoPlayTest {
    private final AtomicInteger loads = new AtomicInteger();
    private ExoPlayer player;
    private AutoPlay autoPlay;
    private boolean offline;

    private static Track track(String id) {
        return new Track(id, id, "", "", 100);
    }

    /** Dịch vụ phát điền địa chỉ này trong app thật. */
    private static MediaItem item(MediaItem item) {
        return item.buildUpon().setUri("nhaceq:" + item.mediaId).build();
    }

    @Before
    public void create() {
        player = new ExoPlayer.Builder(ApplicationProvider.<android.content.Context>getApplicationContext()).build();
        autoPlay = new AutoPlay(player, (id, exclude) -> {
            loads.incrementAndGet();
            if (offline) {
                throw new IOException("mất mạng");
            }
            // Mix thật luôn mở đầu bằng chính bài gốc
            return Arrays.asList(track(id), track(id + "1"), track(id + "2"), track(id + "3"), track(id + "4"));
        });
        player.addListener(autoPlay);
    }

    @After
    public void release() {
        autoPlay.release();
        player.release();
    }

    private void settle() throws InterruptedException {
        for (int i = 0; i < 20; i++) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
    }

    private List<String> queue() {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < player.getMediaItemCount(); i++) {
            ids.add(player.getMediaItemAt(i).mediaId);
        }
        return ids;
    }

    @Test
    public void addsRelatedTracksAndContinuesNearTheEnd() throws Exception {
        player.setMediaItem(item(track("a").toMixItem()));
        settle();
        assertEquals(Arrays.asList("a", "a1", "a2", "a3", "a4"), queue());
        assertEquals(1, loads.get());
        player.seekTo(2, 0); // còn 2 bài phía sau
        settle();
        assertEquals(Arrays.asList("a", "a1", "a2", "a3", "a4", "a41", "a42", "a43", "a44"), queue());
        assertEquals(2, player.getCurrentMediaItemIndex());
    }

    @Test
    public void leavesPlaylistsAndRepeatAlone() throws Exception {
        player.setMediaItems(Collections.singletonList(item(track("a").toMediaItem())));
        settle();
        player.setRepeatMode(Player.REPEAT_MODE_ONE);
        player.setMediaItem(item(track("b").toMixItem()));
        settle();
        assertEquals(Collections.singletonList("b"), queue());
        assertEquals(0, loads.get());
        player.setRepeatMode(Player.REPEAT_MODE_OFF);
        settle();
        assertEquals(5, queue().size());
    }

    @Test
    public void retriesWhenNetworkReturns() throws Exception {
        offline = true;
        player.setMediaItem(item(track("a").toMixItem()));
        settle();
        assertEquals(Collections.singletonList("a"), queue());
        offline = false;
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(11));
        settle();
        assertEquals(5, queue().size());
    }
}