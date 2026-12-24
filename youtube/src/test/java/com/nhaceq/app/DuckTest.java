package com.nhaceq.app;

import static org.junit.Assert.assertEquals;

import androidx.media3.common.Player;

import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

public class DuckTest {
    @Test
    public void lowersAndRestoresTheInAppPlayer() {
        List<Object> volumes = new ArrayList<>();
        Player player = (Player) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Player.class}, (p, method, args) -> {
            if (method.getName().equals("setVolume")) {
                volumes.add(args[0]);
            }
            return null;
        });
        NowPlaying.attach(player);
        NowPlaying.duck(true);
        NowPlaying.duck(false);
        NowPlaying.attach(null);
        NowPlaying.duck(true); // chưa mở trình phát: không được lỗi
        assertEquals(List.of(0.25f, 1f), volumes);
    }
}
