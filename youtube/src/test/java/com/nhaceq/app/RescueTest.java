package com.nhaceq.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Looper;

import androidx.media3.common.FlagSet;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.util.ReflectionHelpers;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.Set;

/** Không bao giờ được quay vòng mãi. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 23)
public class RescueTest {
    private int state = Player.STATE_BUFFERING;
    private long buffered;
    private int reloads;
    private int stops;
    private String id = "a";
    private Rescue rescue;

    private final Player player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(),
            new Class<?>[]{Player.class}, (proxy, method, args) -> {
                switch (method.getName()) {
                    case "getPlaybackState": return state;
                    case "getPlayWhenReady": return true;
                    case "getCurrentPosition": return 0L;
                    case "getTotalBufferedDuration": return buffered;
                    case "getCurrentMediaItem": return new MediaItem.Builder().setMediaId(id).build();
                    case "stop": stops++; state = Player.STATE_IDLE; return null;
                    default: throw new UnsupportedOperationException(method.getName());
                }
            });

    @Before
    public void create() {
        ReflectionHelpers.<Set<String>>getStaticField(Rescue.class, "PROGRESSIVE").clear();
        Application app = ApplicationProvider.getApplicationContext();
        rescue = new Rescue(app, player, () -> reloads++);
    }

    @After
    public void release() {
        rescue.release();
    }

    private void changed() {
        rescue.onEvents(player, new Player.Events(new FlagSet.Builder().add(Player.EVENT_PLAYBACK_STATE_CHANGED).build()));
    }

    private void wait(int seconds) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds));
    }

    @Test
    public void endlessSpinnerTriesOtherWaysThenStops() {
        changed();
        wait(35);
        assertEquals(0, reloads);
        wait(10);
        assertEquals(1, reloads);
        assertTrue("lần đầu chỉ đổi IPv4/IPv6", Rescue.usesHls("a"));
        assertTrue(Rescue.isRetrying("a"));
        wait(300);
        assertFalse("đổi sang tải theo khúc", Rescue.usesHls("a"));
        assertEquals(3, reloads);
        assertEquals(1, stops);
        assertFalse(Rescue.isRetrying("a"));
        assertEquals(1, ShadowToast.shownToastCount());
    }

    @Test
    public void slowButMovingDownloadIsLeftAlone() {
        changed();
        for (int i = 0; i < 20; i++) {
            buffered += 100;
            wait(10);
        }
        assertEquals(0, reloads);
        state = Player.STATE_READY;
        changed();
        wait(200);
        assertEquals(0, reloads);
    }

    @Test
    public void errorsAreRetriedThenReported() {
        assertTrue(rescue.recover("403"));
        rescue.onIsPlayingChanged(true);
        assertFalse(Rescue.isRetrying("a"));
        assertTrue(rescue.recover("403"));
        assertFalse("lần hai tải theo khúc", Rescue.usesHls("a"));
        assertTrue(rescue.recover("403"));
        assertFalse(rescue.recover("403"));
        id = "b";
        assertTrue("bài khác được thử từ đầu", rescue.recover("403"));
        id = "file:///a.mp3";
        assertFalse("tệp trong ổ đĩa không liên quan", rescue.recover("hỏng"));
    }
}
