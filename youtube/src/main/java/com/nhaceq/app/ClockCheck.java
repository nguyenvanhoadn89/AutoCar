package com.nhaceq.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.ContextThemeWrapper;
import android.widget.Toast;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.nhaceq.app.time.NetworkTime;
import com.nhaceq.app.time.SystemClockFixer;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** So giờ máy với giờ mạng; lệch thì tự chỉnh nếu có root, không thì hướng dẫn người dùng. */
public final class ClockCheck {
    /** Lệch quá mức này thì tự chỉnh; lệch nhiều mà không chỉnh được thì mới hỏi người dùng. */
    private static final long FIX_MS = 10 * 1000;
    private static final long WARN_MS = 2 * 60 * 1000;
    private static final long RETRY_MS = 10 * 1000;
    /** Mỗi lần mở app chỉ nhắc một lần. */
    private static boolean dialogShown;
    /** Hộp thoại xin quyền root có thể chờ lâu, không hỏi chồng lên nhau khi màn hình được tạo lại. */
    private static boolean checking;

    private final Activity activity;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable retry = this::check;
    private boolean started;

    public ClockCheck(Activity activity) {
        this.activity = activity;
    }

    public void start() {
        started = true;
        check();
    }

    public void stop() {
        started = false;
        main.removeCallbacks(retry);
    }

    private void check() {
        if (checking) {
            return;
        }
        checking = true;
        main.removeCallbacks(retry);
        new Thread(() -> {
            long wrong = System.currentTimeMillis();
            long right;
            try {
                right = NetworkTime.sync();
            } catch (IOException | RuntimeException e) {
                // Mạng chặn NTP hoặc chưa kết nối: dùng giờ vệ tinh GPS nếu đã bắt được sóng
                android.util.Log.w("ClockCheck", "Không lấy được giờ mạng", e);
                right = NetworkTime.known();
            }
            if (right <= 0) {
                main.post(() -> {
                    checking = false;
                    if (started) {
                        // Vừa nổ máy thì mạng và GPS thường chưa kịp sẵn sàng
                        main.postDelayed(retry, RETRY_MS);
                    }
                });
                return;
            }
            long difference = Math.abs(right - wrong);
            boolean fixed = difference >= FIX_MS && SystemClockFixer.fixWithRoot();
            main.post(() -> {
                checking = false;
                if (fixed) {
                    Toast.makeText(activity, activity.getString(R.string.yt_clock_fixed,
                            format(NetworkTime.now())), Toast.LENGTH_LONG).show();
                } else if (difference >= WARN_MS) {
                    showDialog(wrong);
                }
            });
        }, "clock").start();
    }

    private void showDialog(long wrong) {
        if (dialogShown || !started || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        dialogShown = true;
        new MaterialAlertDialogBuilder(new ContextThemeWrapper(activity, R.style.yt_AppTheme))
                .setTitle(R.string.yt_clock_wrong)
                .setMessage(activity.getString(R.string.yt_clock_wrong_message, format(wrong),
                        format(NetworkTime.now())))
                .setPositiveButton(R.string.yt_clock_open_settings, (dialog, which) -> {
                    try {
                        activity.startActivity(new Intent(Settings.ACTION_DATE_SETTINGS));
                    } catch (ActivityNotFoundException e) {
                        activity.startActivity(new Intent(Settings.ACTION_SETTINGS));
                    }
                })
                .setNegativeButton(R.string.yt_later, null)
                .show();
    }

    private static String format(long time) {
        return new SimpleDateFormat("HH:mm dd/MM/yyyy", Locale.ROOT).format(new Date(time));
    }
}
