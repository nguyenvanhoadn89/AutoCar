package com.nhaceq.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.view.LayoutInflater;
import android.view.View;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 23)
public class SlideTextTest {
    @Test
    public void runsToTheEndThenBack() {
        float speed = 0.04f;
        long travel = 5_000; // 200 điểm ảnh bị khuất
        assertEquals(0, SlideText.offset(1_000, 200, speed), 0);
        assertEquals(100, SlideText.offset(SlideText.PAUSE_MS + travel / 2, 200, speed), 1);
        assertEquals("nghỉ ở cuối để đọc", 200, SlideText.offset(SlideText.PAUSE_MS + travel + 500, 200, speed), 0);
        assertEquals("chạy về", 100, SlideText.offset(2 * SlideText.PAUSE_MS + travel * 3 / 2, 200, speed), 1);
        assertEquals("lặp lại", 0, SlideText.offset(2 * (SlideText.PAUSE_MS + travel) + 10, 200, speed), 0);
        for (long t = 0; t < 40_000; t += 7) {
            float x = SlideText.offset(t, 200, speed);
            assertTrue(x >= 0 && x <= 200.1f);
        }
    }

    @Test
    public void everySongTitleSlides() {
        Activity host = Robolectric.buildActivity(PlayerActivity.class).get();
        LayoutInflater inflater = LayoutInflater.from(new android.view.ContextThemeWrapper(host, R.style.yt_AppTheme));
        for (int[] each : new int[][]{{R.layout.yt_item_track, R.id.title}, {R.layout.yt_item_card, R.id.title},
                {R.layout.yt_item_suggestion, R.id.title}, {R.layout.yt_page, R.id.yt_mini_title}}) {
            View view = inflater.inflate(each[0], null);
            assertTrue(view.findViewById(each[1]) instanceof SlideText);
        }
    }
}
