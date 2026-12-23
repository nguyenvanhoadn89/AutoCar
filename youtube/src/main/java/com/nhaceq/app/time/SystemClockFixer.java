package com.nhaceq.app.time;

import com.nhaceq.app.root.RootShell;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.function.LongSupplier;

/**
 * Chỉnh đồng hồ hệ thống. Android chỉ cho app hệ thống đổi giờ nên cách duy nhất với app thường là
 * quyền root.
 */
public final class SystemClockFixer {
    private static final long TOLERANCE_MS = 5_000;
    /** Cú pháp toybox (Android 6 trở lên), toolbox của ROM cũ, rồi tới busybox. */
    private static final String[][] FORMATS = {{"date -u ", "MMddHHmmyyyy.ss"},
            {"TZ=UTC date -s ", "yyyyMMdd.HHmmss"}, {"busybox date -u -s ", "yyyy.MM.dd-HH:mm:ss"}};

    private SystemClockFixer() {
    }

    /** Thử chỉnh giờ bằng root, trả về true nếu đồng hồ đã đúng. */
    public static boolean fixWithRoot() {
        return fix(RootShell::execute, NetworkTime::now, System::currentTimeMillis);
    }

    static boolean fix(RootShell.Shell shell, LongSupplier right, LongSupplier system) {
        // Xin quyền trước rồi mới tính giờ, vì người dùng có thể mất vài giây để bấm đồng ý
        RootShell root = RootShell.request(shell);
        if (root == null) {
            return false;
        }
        for (String[] format : FORMATS) {
            root.run(format[0] + format(format[1], right.getAsLong()));
            if (Math.abs(system.getAsLong() - right.getAsLong()) < TOLERANCE_MS) {
                // Ghi vào chip đồng hồ để giờ còn đúng sau khi khởi động lại
                root.run("hwclock -w -u || busybox hwclock -w -u");
                return true;
            }
        }
        return false;
    }

    private static String format(String pattern, long time) {
        SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format.format(new Date(time));
    }
}