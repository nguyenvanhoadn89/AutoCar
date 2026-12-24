package com.nhaceq.app.yt;

import androidx.annotation.Nullable;

import com.nhaceq.app.time.ClockTrustManager;

import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Request;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import okhttp3.Dns;
import okhttp3.Interceptor;
import okhttp3.OkHttpClient;
import okhttp3.RequestBody;
import okhttp3.ResponseBody;

/** Cầu nối HTTP cho NewPipeExtractor, dùng chung OkHttpClient với trình phát. */
public final class HttpDownloader extends Downloader {
    public static final String USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0";

    public static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .dns(HttpDownloader::lookup)
            .readTimeout(30, TimeUnit.SECONDS)
            .addInterceptor(HttpDownloader::dropOldConnections)
            .sslSocketFactory(ClockTrustManager.INSTANCE.socketFactory(), ClockTrustManager.INSTANCE)
            .build();

    private static volatile boolean ipv4First;
    private static final AtomicBoolean DROP_CONNECTIONS = new AtomicBoolean();

    /**
     * Địa chỉ nhạc chỉ dùng được với đúng IP đã xin nó. Mạng 4G có cả IPv4 lẫn IPv6 nên hai bước có thể đi hai đường
     * khác nhau. Gọi khi bị lỗi để cả hai cùng đổi sang loại kia. Vẫn dùng DNS của máy, chỉ xếp lại thứ tự.
     *
     * <p>Gọi được từ luồng giao diện: chỉ đánh dấu, lần tải sau (luôn ở luồng nền) mới đóng kết nối cũ. Đóng kết nối TLS
     * cũng là gọi mạng, Android 6 làm văng app nếu làm trên luồng giao diện.
     */
    public static void switchIpFamily() {
        ipv4First = !ipv4First;
        DROP_CONNECTIONS.set(true);
    }

    private static okhttp3.Response dropOldConnections(Interceptor.Chain chain) throws IOException {
        if (DROP_CONNECTIONS.getAndSet(false)) {
            CLIENT.connectionPool().evictAll();
        }
        return chain.proceed(chain.request());
    }

    private static List<InetAddress> lookup(String host) throws UnknownHostException {
        List<InetAddress> found = new ArrayList<>(Dns.SYSTEM.lookup(host));
        if (ipv4First) {
            Collections.sort(found, (a, b) -> Boolean.compare(b instanceof Inet4Address, a instanceof Inet4Address));
        }
        return found;
    }

    private static final ThreadLocal<Boolean> STREAMS_ONLY = new ThreadLocal<>();

    /** Chỉ cần địa chỉ nhạc: bỏ các trang phụ (gợi ý, mô tả) nặng cả nửa MB mà NewPipeExtractor luôn tải kèm. */
    static <T> T streamsOnly(Youtube.Call<T> call) throws IOException, ExtractionException {
        STREAMS_ONLY.set(true);
        try {
            return call.run();
        } finally {
            STREAMS_ONLY.remove();
        }
    }

    /** Trang phụ thứ nhất được phép lỗi, trang thứ hai phải là JSON hợp lệ dài từ 50 ký tự. */
    @Nullable
    private static Response skipped(Request request) throws IOException {
        String url = request.url();
        if (STREAMS_ONLY.get() == null || !url.startsWith("https://www.youtube.com/youtubei/v1/")) {
            return null;
        }
        if (url.contains("/v1/player?")) {
            throw new IOException("Bỏ qua phần mô tả");
        }
        return !url.contains("/v1/next?") ? null : new Response(200, "OK", Collections.emptyMap(),
                "{\"contents\":{},\"note\":\"AutoCar chi can dia chi nhac nen bo qua trang goi y\"}", url);
    }

    @Override
    public Response execute(Request request) throws IOException, ReCaptchaException {
        Response skipped = skipped(request);
        if (skipped != null) {
            return skipped;
        }
        byte[] data = request.dataToSend();
        okhttp3.Request.Builder builder = new okhttp3.Request.Builder()
                .url(request.url())
                .method(request.httpMethod(), data == null ? null : RequestBody.create(data))
                .header("User-Agent", USER_AGENT);
        for (Map.Entry<String, List<String>> header : request.headers().entrySet()) {
            builder.removeHeader(header.getKey());
            for (String value : header.getValue()) {
                builder.addHeader(header.getKey(), value);
            }
        }
        try (okhttp3.Response response = CLIENT.newCall(builder.build()).execute()) {
            if (response.code() == 429) {
                throw new ReCaptchaException("YouTube yêu cầu reCAPTCHA", request.url());
            }
            ResponseBody body = response.body();
            return new Response(response.code(), response.message(),
                    response.headers().toMultimap(), body == null ? null : body.string(),
                    response.request().url().toString());
        }
    }
}