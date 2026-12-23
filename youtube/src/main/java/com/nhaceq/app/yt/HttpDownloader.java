package com.nhaceq.app.yt;

import com.nhaceq.app.time.ClockTrustManager;

import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Request;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.RequestBody;
import okhttp3.ResponseBody;

/** Cầu nối HTTP cho NewPipeExtractor, dùng chung OkHttpClient với trình phát. */
public final class HttpDownloader extends Downloader {
    public static final String USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0";

    public static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .sslSocketFactory(ClockTrustManager.INSTANCE.socketFactory(), ClockTrustManager.INSTANCE)
            .build();

    @Override
    public Response execute(Request request) throws IOException, ReCaptchaException {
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