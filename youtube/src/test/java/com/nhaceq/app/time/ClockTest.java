package com.nhaceq.app.time;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import org.junit.Test;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.nio.ByteBuffer;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.X509TrustManager;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.tls.HeldCertificate;

public class ClockTest {
    private static final long NOW = 1_797_900_000_000L; // 12/2026
    private static final long DAY = TimeUnit.DAYS.toMillis(1);

    /** Hệ thống có đồng hồ sai: từ chối mọi chứng chỉ. */
    private static X509TrustManager rejecting(X509Certificate... roots) {
        return new X509TrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] chain, String type) {
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String type)
                    throws CertificateException {
                throw new CertificateException("chưa tới ngày hiệu lực");
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return roots;
            }
        };
    }

    private static HeldCertificate root() {
        return new HeldCertificate.Builder().certificateAuthority(0)
                .validityInterval(NOW - 100 * DAY, NOW + 100 * DAY).build();
    }

    private static X509Certificate[] server(HeldCertificate root, long from, long to) {
        return new X509Certificate[]{new HeldCertificate.Builder().signedBy(root)
                .validityInterval(from, to).build().certificate()};
    }

    @Test
    public void wrongClockAcceptsOnlyGenuineCurrentCertificates() throws Exception {
        HeldCertificate root = root();
        X509Certificate[] valid = server(root, NOW - DAY, NOW + DAY);
        ClockTrustManager wrongClock =
                new ClockTrustManager(rejecting(root.certificate()), () -> NOW, () -> 0);
        wrongClock.checkServerTrusted(valid, "RSA");

        assertThrows(CertificateException.class, () -> wrongClock.checkServerTrusted(
                server(root, NOW - 5 * DAY, NOW - DAY), "RSA")); // đã hết hạn
        assertThrows(CertificateException.class, () -> wrongClock.checkServerTrusted(
                server(root(), NOW - DAY, NOW + DAY), "RSA")); // CA lạ
        // Giờ máy đúng thì phải tôn trọng quyết định của hệ thống
        assertThrows(CertificateException.class, () -> new ClockTrustManager(
                rejecting(root.certificate()), () -> NOW, () -> NOW).checkServerTrusted(valid, "RSA"));
    }

    @Test
    public void readsNtpReply() throws Exception {
        try (DatagramSocket server = new DatagramSocket()) {
            Thread thread = new Thread(() -> {
                try {
                    DatagramPacket packet = new DatagramPacket(new byte[48], 48);
                    server.receive(packet);
                    ByteBuffer reply = ByteBuffer.allocate(48);
                    reply.put(0, (byte) 0x1C).put(1, (byte) 1);
                    reply.putInt(40, (int) (NOW / 1000 + 2_208_988_800L)).putInt(44, 1 << 31);
                    server.send(new DatagramPacket(reply.array(), 48, packet.getSocketAddress()));
                } catch (java.io.IOException e) {
                    throw new AssertionError(e);
                }
            });
            thread.start();
            assertEquals(NOW + 500, NetworkTime.queryNtp("127.0.0.1", server.getLocalPort()), 400);
            thread.join();
        }
    }

    /** Giả lập máy root: đồng hồ chỉ đổi khi nhận đúng cú pháp mà máy hỗ trợ. */
    private static List<String> fixClock(String su, String dateCommand, boolean works) {
        List<String> log = new ArrayList<>();
        long[] clock = {0};
        boolean fixed = SystemClockFixer.fix(command -> {
            String line = String.join(" ", command);
            log.add(line);
            if (!line.startsWith(su)) {
                throw new IOException("không có quyền");
            }
            if (line.startsWith(su + dateCommand)) {
                clock[0] = NOW;
            }
            return line.endsWith(" id") ? "uid=0(root)" : "";
        }, () -> NOW, () -> clock[0]);
        assertEquals(works, fixed);
        return log;
    }

    @Test
    public void setsClockWithAnyKindOfRoot() {
        // NOW = 22/12/2026 00:40:00 UTC
        assertEquals(Arrays.asList("su -c id", "su -c date -u 122200402026.00",
                "su -c hwclock -w -u || busybox hwclock -w -u"), fixClock("su -c ", "date -u ", true));
        assertTrue(fixClock("su -c ", "TZ=UTC date -s ", true)
                .contains("su -c TZ=UTC date -s 20261222.004000"));
        assertTrue(fixClock("su 0 sh -c ", "busybox date ", true)
                .contains("su 0 sh -c busybox date -u -s 2026.12.22-00:40:00"));
        assertEquals(Arrays.asList("su -c id", "su 0 sh -c id"), fixClock("không root", "", false));
    }

    @Test
    public void readsHttpDate() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(new MockResponse().setHeader("Date", "Tue, 22 Dec 2026 08:00:00 GMT"));
            server.start();
            assertEquals(1_797_926_400_000L,
                    NetworkTime.queryHttp(server.getHostName(), server.getPort()));
        }
    }

    @Test
    public void realServersWorkWithWrongClock() throws Exception {
        assumeTrue(Boolean.getBoolean("live"));
        long ntp = NetworkTime.queryNtp("time.google.com", 123);
        assertEquals(ntp, NetworkTime.queryHttp("www.google.com", 80), 5000);
        System.out.println("giờ mạng lệch máy này " + (ntp - System.currentTimeMillis()) + " ms");
        ClockTrustManager wrongClock = new ClockTrustManager(
                rejecting(ClockTrustManager.INSTANCE.getAcceptedIssuers()), () -> ntp, () -> 0);
        OkHttpClient client = new OkHttpClient.Builder()
                .sslSocketFactory(wrongClock.socketFactory(), wrongClock).build();
        for (String url : new String[]{"https://www.youtube.com/generate_204",
                "https://i.ytimg.com/generate_204", "https://redirector.googlevideo.com/generate_204",
                "https://oauth2.googleapis.com/", "https://yt3.googleusercontent.com/"}) {
            try (Response response = client.newCall(new Request.Builder().url(url).build()).execute()) {
                System.out.println(url + " " + response.code());
            }
        }
        assertThrows(javax.net.ssl.SSLException.class, () -> client.newCall(
                new Request.Builder().url("https://expired.badssl.com/").build()).execute());
    }

    /** Giờ vệ tinh GPS được nhận làm giờ chuẩn khi mạng không lấy được NTP. */
    @Test
    public void gpsTimeBecomesKnownTime() throws Exception {
        setSynced(false);
        assertEquals("chưa có nguồn nào", -1, NetworkTime.known());
        long gps = System.currentTimeMillis() + DAY; // chắc chắn sau ngày build
        NetworkTime.feed(gps);
        assertEquals(gps, NetworkTime.known(), 2000);
        assertEquals(gps, NetworkTime.now(), 2000);
        setSynced(false);
    }

    /** Giờ vô lý (trước ngày build) bị bỏ qua, không làm hỏng giờ chuẩn. */
    @Test
    public void absurdGpsTimeIgnored() throws Exception {
        setSynced(false);
        NetworkTime.feed(1000L); // 1970, vô lý
        assertEquals("vẫn chưa có nguồn hợp lệ", -1, NetworkTime.known());
        setSynced(false);
    }

    private static void setSynced(boolean value) throws Exception {
        java.lang.reflect.Field f = NetworkTime.class.getDeclaredField("synced");
        f.setAccessible(true);
        f.setBoolean(null, value);
    }
}