package com.nhaceq.app.time;

import android.os.SystemClock;

import com.nhaceq.app.BuildConfig;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Giờ chuẩn lấy từ mạng, không phụ thuộc đồng hồ của máy. Không dùng HTTPS vì khi giờ máy sai thì
 * HTTPS cũng không kết nối được.
 */
public final class NetworkTime {
    private static final String[] NTP_SERVERS = {"time.google.com", "vn.pool.ntp.org", "pool.ntp.org"};
    private static final String HTTP_SERVER = "www.google.com";
    private static final int TIMEOUT_MS = 2500;
    private static final long SECONDS_1900_TO_1970 = 2_208_988_800L;

    private static boolean synced;
    private static long timeAtSync;
    private static long elapsedAtSync;

    private NetworkTime() {
    }

    /** Lấy giờ mạng (gọi mạng, không dùng trên luồng giao diện). */
    public static synchronized long sync() throws IOException {
        IOException failure = null;
        for (String server : NTP_SERVERS) {
            try {
                return accept(queryNtp(server, 123));
            } catch (IOException e) {
                failure = e;
            }
        }
        // Một số mạng Wi-Fi chặn NTP: đọc giờ từ header Date của HTTP thường
        try {
            return accept(queryHttp(HTTP_SERVER, 80));
        } catch (IOException e) {
            e.addSuppressed(failure);
            throw e;
        }
    }

    private static long accept(long time) throws IOException {
        if (time < BuildConfig.BUILD_DAY) {
            throw new IOException("Máy chủ trả về giờ vô lý: " + time);
        }
        timeAtSync = time;
        elapsedAtSync = SystemClock.elapsedRealtime();
        synced = true;
        return time;
    }

    /** Giờ hiện tại theo mạng; chưa lấy được giờ mạng thì trả về giờ máy. */
    public static synchronized long now() {
        return synced ? timeAtSync + SystemClock.elapsedRealtime() - elapsedAtSync
                : System.currentTimeMillis();
    }

    /**
     * Nạp giờ UTC từ một nguồn đáng tin ngoài mạng — vệ tinh GPS. Nhờ vậy ClockTrustManager vẫn kiểm
     * tra được chứng chỉ (phát YouTube) và việc chỉnh đồng hồ vẫn chạy ngay cả khi mạng chặn NTP.
     */
    public static synchronized void feed(long utcMillis) {
        if (utcMillis < BuildConfig.BUILD_DAY) {
            return; // giờ vô lý, bỏ qua
        }
        timeAtSync = utcMillis;
        elapsedAtSync = SystemClock.elapsedRealtime();
        synced = true;
    }

    /** Giờ chuẩn đã có sẵn (mạng hoặc GPS); -1 nếu chưa lấy được từ đâu cả. */
    public static synchronized long known() {
        return synced ? now() : -1;
    }

    /** Giờ mạng, tự lấy nếu chưa có. */
    public static synchronized long require() throws IOException {
        if (!synced) {
            sync();
        }
        return now();
    }

    /** Đồng hồ máy chắc chắn sai vì đang ở trước ngày app được build. */
    public static boolean isClockImpossible() {
        return System.currentTimeMillis() < BuildConfig.BUILD_DAY;
    }

    static long queryNtp(String host, int port) throws IOException {
        byte[] data = new byte[48];
        data[0] = 0x1B; // phiên bản 3, chế độ client
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setSoTimeout(TIMEOUT_MS);
            long started = System.nanoTime();
            socket.send(new DatagramPacket(data, data.length, InetAddress.getByName(host), port));
            DatagramPacket reply = new DatagramPacket(data, data.length);
            socket.receive(reply);
            long roundTrip = (System.nanoTime() - started) / 1_000_000;
            int mode = data[0] & 7;
            int stratum = data[1] & 0xFF;
            if (reply.getLength() < 48 || mode != 4 || stratum == 0 || stratum > 15) {
                throw new IOException("Phản hồi NTP không hợp lệ từ " + host);
            }
            ByteBuffer buffer = ByteBuffer.wrap(data);
            long seconds = buffer.getInt(40) & 0xFFFFFFFFL;
            long fraction = buffer.getInt(44) & 0xFFFFFFFFL;
            if (seconds < SECONDS_1900_TO_1970) {
                seconds += 1L << 32; // bộ đếm NTP quay vòng vào năm 2036
            }
            return (seconds - SECONDS_1900_TO_1970) * 1000 + (fraction * 1000 >>> 32) + roundTrip / 2;
        }
    }

    static long queryHttp(String host, int port) throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), TIMEOUT_MS);
            socket.setSoTimeout(TIMEOUT_MS);
            socket.getOutputStream().write(("HEAD / HTTP/1.1\r\nHost: " + host
                    + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            BufferedReader reader = new BufferedReader(new InputStreamReader(
                    socket.getInputStream(), StandardCharsets.US_ASCII));
            for (String line = reader.readLine(); line != null && !line.isEmpty();
                    line = reader.readLine()) {
                if (line.regionMatches(true, 0, "Date:", 0, 5)) {
                    SimpleDateFormat format =
                            new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US);
                    format.setTimeZone(TimeZone.getTimeZone("GMT"));
                    return format.parse(line.substring(5).trim()).getTime();
                }
            }
            throw new IOException("Không có giờ trong phản hồi của " + host);
        } catch (ParseException e) {
            throw new IOException(e);
        }
    }
}