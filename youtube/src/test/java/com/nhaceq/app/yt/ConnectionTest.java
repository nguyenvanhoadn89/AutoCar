package com.nhaceq.app.yt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Collections;
import java.util.List;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.net.SocketFactory;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/** Lỗi đã xảy ra trên xe (1.3.11): đóng kết nối ở luồng giao diện, Android 6 ném NetworkOnMainThreadException. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 23)
public class ConnectionTest {
    private final List<Thread> closedOn = Collections.synchronizedList(new ArrayList<>());
    private int opened;

    private final SocketFactory sockets = new SocketFactory() {
        @Override
        public Socket createSocket() {
            opened++;
            return new Socket() {
                @Override
                public synchronized void close() throws IOException {
                    if (!isClosed()) {
                        closedOn.add(Thread.currentThread());
                    }
                    super.close();
                }
            };
        }

        @Override
        public Socket createSocket(String host, int port) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Socket createSocket(String host, int port, InetAddress local, int localPort) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Socket createSocket(InetAddress host, int port) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Socket createSocket(InetAddress host, int port, InetAddress local, int localPort) {
            throw new UnsupportedOperationException();
        }
    };

    private static void serve(ServerSocket server) {
        while (!server.isClosed()) {
            try {
                Socket socket = server.accept();
                Thread each = new Thread(() -> {
                    try (BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()))) {
                        for (String line = in.readLine(); line != null; line = in.readLine()) {
                            if (line.isEmpty()) {
                                socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok".getBytes());
                            }
                        }
                    } catch (IOException e) {
                        // máy khách đã đóng kết nối
                    }
                });
                each.setDaemon(true);
                each.start();
            } catch (IOException e) {
                return;
            }
        }
    }

    @Test
    public void switchingNetworkNeverTouchesConnectionsOnTheCallingThread() throws Exception {
        ExecutorService loader = Executors.newSingleThreadExecutor();
        try (ServerSocket server = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))) {
            Thread accept = new Thread(() -> serve(server));
            accept.setDaemon(true);
            accept.start();
            OkHttpClient client = HttpDownloader.CLIENT.newBuilder().socketFactory(sockets).build(); // chung kho kết nối
            Request request = new Request.Builder().url("http://127.0.0.1:" + server.getLocalPort() + "/").build();
            java.util.concurrent.Callable<Thread> load = () -> {
                try (Response response = client.newCall(request).execute()) {
                    assertEquals("ok", response.body().string());
                }
                return Thread.currentThread();
            };
            loader.submit(load).get();
            loader.submit(load).get();
            assertEquals("dùng lại kết nối cũ", 1, opened);

            HttpDownloader.switchIpFamily();
            assertTrue("không được đóng ở luồng gọi", closedOn.isEmpty());

            Thread background = loader.submit(load).get();
            assertEquals("phải mở kết nối mới", 2, opened);
            assertEquals(Collections.singletonList(background), closedOn);
        } finally {
            HttpDownloader.switchIpFamily(); // trả lại như cũ cho các test khác
            loader.shutdownNow();
        }
    }
}
