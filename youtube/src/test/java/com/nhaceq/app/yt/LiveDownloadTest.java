package com.nhaceq.app.yt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assume.assumeTrue;

import androidx.media3.common.C;
import androidx.media3.datasource.DataSpec;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Tải trọn nhiều bài, mỗi lần xin địa chỉ mới, để bắt lỗi 403 lúc có lúc không của YouTube. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 23)
public class LiveDownloadTest {
    private static final String[] IDS = {"L9igl6Q7LM4", "KIvToUOc2Tc", "qHpE45b4INk", "cnHHCR7EW10"};
    private static final int ROUNDS = 5;

    @Test
    public void freshDownloadsAlwaysFinish() throws Exception {
        assumeTrue(Boolean.getBoolean("live"));
        ExecutorService pool = Executors.newFixedThreadPool(IDS.length);
        List<Future<Integer>> songs = new ArrayList<>();
        for (String id : IDS) {
            songs.add(pool.submit(() -> {
                int retries = 0;
                for (int i = 0; i < ROUNDS; i++) {
                    Youtube.forgetUrl(id, Youtube.audioUrl(id));
                    String first = Youtube.audioUrl(id);
                    download(id);
                    retries += first.equals(Youtube.audioUrl(id)) ? 0 : 1;
                }
                return retries;
            }));
        }
        int retried = 0;
        for (Future<Integer> song : songs) {
            retried += song.get();
        }
        pool.shutdown();
        System.out.println(IDS.length * ROUNDS + " lượt tải xong, " + retried + " lượt phải đổi địa chỉ");
    }

    private static void download(String id) throws Exception {
        YoutubeDataSource source = (YoutubeDataSource) new YoutubeDataSource.Factory().createDataSource();
        long length = source.open(new DataSpec(YoutubeDataSource.uriFor(id)));
        byte[] buffer = new byte[65536];
        long total = 0;
        int count;
        while ((count = source.read(buffer, 0, buffer.length)) != C.RESULT_END_OF_INPUT) {
            total += count;
        }
        source.close();
        assertEquals(length, total);
    }
}