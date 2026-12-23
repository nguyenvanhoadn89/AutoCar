package com.nhaceq.app;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Vài sự kiện gần nhất của nhạc, cuộc gọi và YouTube, hiện ở "Kiểm tra đầu xe" để tìm lỗi trên xe thật. Gọi từ luồng nào cũng được. */
public final class Diag {
    private static final int MAX = 24;
    private static final ArrayDeque<String> LINES = new ArrayDeque<>();
    private static String last = "";
    private static File file;

    private Diag() {
    }

    /** Giữ nhật ký trong tệp: app bị sập ở tầng chip thì mở lại vẫn xem được những dòng cuối. */
    public static synchronized void keep(File target) {
        file = target;
        LINES.clear();
        last = "";
        try (BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(target), StandardCharsets.UTF_8))) {
            for (String line = in.readLine(); line != null; line = in.readLine()) {
                LINES.addLast(line);
            }
        } catch (IOException e) {
            return; // lần đầu mở app
        }
        note("— app mở lại —");
    }

    private static void save() {
        if (file == null) {
            return;
        }
        try (OutputStream out = new FileOutputStream(file)) {
            StringBuilder text = new StringBuilder();
            for (String line : LINES) {
                text.append(line.replace('\n', ' ')).append('\n');
            }
            out.write(text.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            android.util.Log.w("AutoCarDiag", "Không ghi được nhật ký", e);
        }
    }

    public static synchronized void note(String text) {
        android.util.Log.i("AutoCarDiag", text);
        if (text.equals(last)) {
            return; // lỗi lặp lại không được đẩy mất các dòng khác
        }
        last = text;
        while (LINES.size() >= MAX) {
            LINES.removeFirst();
        }
        LINES.addLast(new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date()) + "  " + text);
        save();
    }

    /** Ghi cả chuỗi nguyên nhân vì lớp ngoài cùng thường chỉ nói "Source error". */
    public static void note(String what, Throwable e) {
        StringBuilder text = new StringBuilder(what);
        for (int i = 0; e != null && i < 5; i++, e = e.getCause()) {
            String message = String.valueOf(e.getMessage());
            text.append(i == 0 ? ": " : " < ").append(e.getClass().getSimpleName()).append(' ')
                    .append(message.substring(0, Math.min(140, message.length())));
        }
        note(text.toString());
    }

    public static synchronized List<String> lines() {
        return new ArrayList<>(LINES);
    }
}
