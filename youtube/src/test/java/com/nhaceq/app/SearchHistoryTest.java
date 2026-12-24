package com.nhaceq.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import androidx.media3.session.MediaSessionService;
import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.util.Arrays;
import java.util.Collections;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 23, qualifiers = "w1024dp-h600dp-land-mdpi")
public class SearchHistoryTest {
    private ServiceController<PlayerService> service;
    private Activity host;
    private YoutubePage page;

    @Before
    public void open() {
        ReflectionHelpers.setStaticField(TrackStore.class, "instance", null);
        ReflectionHelpers.setStaticField(YoutubeModel.class, "instance", null);
        service = Robolectric.buildService(PlayerService.class).create();
        Application app = ApplicationProvider.getApplicationContext();
        Shadows.shadowOf(app).setComponentNameAndServiceForBindService(new ComponentName(app, PlayerService.class),
                service.get().onBind(new Intent(MediaSessionService.SERVICE_INTERFACE)));
        host = Robolectric.buildActivity(Activity.class).setup().get();
        page = new YoutubePage(host, host.findViewById(android.R.id.content));
        page.start();
    }

    @After
    public void close() {
        page.stop();
        service.destroy();
    }

    private TrackStore store() {
        return TrackStore.get(host);
    }

    private boolean shown() {
        return host.findViewById(R.id.yt_searches).getVisibility() == View.VISIBLE;
    }

    private ViewGroup items() {
        return host.findViewById(R.id.yt_search_items);
    }

    private String item(int index) {
        return items().getChildAt(index).<TextView>findViewById(R.id.yt_search_text).getText().toString();
    }

    private EditText input() {
        return host.findViewById(R.id.yt_input);
    }

    private void search(String text) {
        host.findViewById(R.id.yt_search).performClick();
        input().setText(text);
        host.findViewById(R.id.yt_go).performClick();
    }

    @Test
    public void remembersNewestFirstWithoutRepeatsAcrossRestarts() {
        store().addSearch("Lạc trôi");
        store().addSearch("bolero");
        store().addSearch("lạc trôi");
        assertEquals(Arrays.asList("lạc trôi", "bolero"), store().searches(""));
        ReflectionHelpers.setStaticField(TrackStore.class, "instance", null); // mở lại app
        assertEquals(Arrays.asList("lạc trôi", "bolero"), store().searches(""));
        for (int i = 0; i < 80; i++) {
            store().addSearch("bài " + i);
        }
        assertEquals(50, store().searches("").size());
        assertEquals("bài 79", store().searches("").get(0));
    }

    @Test
    public void findsWithoutAccents() {
        store().addSearch("Đường về quê");
        store().addSearch("Lạc trôi");
        assertEquals(Collections.singletonList("Đường về quê"), store().searches("duong VE"));
        assertEquals(Collections.singletonList("Lạc trôi"), store().searches("lac tr"));
        assertTrue(store().searches("rap").isEmpty());
    }

    @Test
    public void tappingTheBoxSuggestsAndFiltersPastSearches() {
        host.findViewById(R.id.yt_search).performClick();
        assertFalse("chưa tìm gì thì không có gợi ý", shown());
        page.back();
        search("Lạc trôi");
        assertFalse("đang xem kết quả", shown());
        page.back();
        search("bolero");

        input().requestFocus(); // chạm lại vào ô, trong ô vẫn còn chữ "bolero"
        assertTrue(shown());
        assertEquals(2, items().getChildCount());
        assertEquals("bolero", item(0));
        input().setText("lac");
        assertEquals(1, items().getChildCount());

        items().getChildAt(0).performClick();
        assertFalse(shown());
        assertEquals("Lạc trôi", input().getText().toString());
        assertEquals("Lạc trôi", YoutubeModel.get(host).query);
        assertEquals("Lạc trôi", store().searches("").get(0));
    }

    @Test
    public void removesOneOrAllAndHidesWhenLeaving() {
        for (String text : new String[]{"một", "hai", "ba"}) {
            store().addSearch(text);
        }
        host.findViewById(R.id.yt_search).performClick();
        items().getChildAt(1).findViewById(R.id.yt_search_remove).performClick();
        assertEquals(Arrays.asList("ba", "một"), store().searches(""));
        assertEquals(2, items().getChildCount());
        page.back();
        assertFalse(shown());
        host.findViewById(R.id.yt_search).performClick();
        assertTrue(shown());
        host.findViewById(R.id.yt_search_clear).performClick();
        assertFalse(shown());
        assertTrue(store().searches("").isEmpty());
    }
}
