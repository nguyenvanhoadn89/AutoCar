package com.nhaceq.app.yt;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Chọn luồng hình hợp với đầu xe yếu. */
public class VideoChoiceTest {
    @Test
    public void prefersSmoothH264WithinLimit() {
        int best = Youtube.score(360, 30, "avc1.4d401e", 360);
        assertTrue(best > Youtube.score(240, 30, "avc1", 360));
        assertTrue(best > Youtube.score(360, 60, "avc1", 360));
        assertTrue(best > Youtube.score(480, 30, "avc1", 360));
        assertTrue(best > Youtube.score(360, 30, "vp9", 360));
        assertTrue(Youtube.score(360, 60, "avc1", 360) > Youtube.score(360, 30, "av01", 360));
    }
}
