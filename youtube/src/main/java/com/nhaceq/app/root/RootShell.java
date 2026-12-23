package com.nhaceq.app.root;

import androidx.annotation.Nullable;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Chạy lệnh bằng quyền root trên các kiểu root khác nhau. */
public final class RootShell {
    public interface Shell {
        /** Chạy lệnh và trả về nội dung in ra. */
        String run(List<String> command) throws IOException;
    }

    /** Đủ lâu để người dùng bấm đồng ý trong hộp thoại xin quyền root. */
    private static final long TIMEOUT_MS = 30_000;
    /** SuperSU, Magisk… dùng "su -c"; su có sẵn trong ROM của nhà sản xuất dùng "su 0". */
    private static final String[][] SU = {{"su", "-c"}, {"su", "0", "sh", "-c"}};

    private final Shell shell;
    private final String[] su;

    private RootShell(Shell shell, String[] su) {
        this.shell = shell;
        this.su = su;
    }

    /** Xin quyền root, trả về null nếu máy chưa root hoặc bị từ chối. */
    @Nullable
    public static RootShell request(Shell shell) {
        for (String[] su : SU) {
            RootShell root = new RootShell(shell, su);
            if (root.run("id").contains("uid=0")) {
                return root;
            }
        }
        return null;
    }

    public String run(String command) {
        List<String> full = new ArrayList<>(Arrays.asList(su));
        full.add(command);
        try {
            return shell.run(full);
        } catch (IOException e) {
            return ""; // máy chưa root hoặc bị từ chối quyền
        }
    }

    public static String execute(List<String> command) throws IOException {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        Thread watchdog = new Thread(() -> {
            try {
                Thread.sleep(TIMEOUT_MS);
                process.destroy();
            } catch (InterruptedException e) {
                // lệnh đã xong
            }
        });
        watchdog.start();
        try {
            process.getOutputStream().close();
            StringBuilder text = new StringBuilder();
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8));
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                text.append(line).append('\n');
            }
            process.waitFor();
            android.util.Log.i("RootShell", command + ": " + text);
            return text.toString();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "";
        } finally {
            watchdog.interrupt();
            process.destroy();
        }
    }
}