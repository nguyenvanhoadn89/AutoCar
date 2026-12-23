package com.nhaceq.app;

import android.content.Context;
import android.content.Intent;

/** EQ và cài đặt nằm chung một chỗ với AutoCar: các nút trong phần YouTube mở thẳng trang đó. */
public final class AppScreens {
    /** Trang cần mở, trong Intent gửi tới màn hình chính của AutoCar. */
    public static final String EXTRA = "open";
    public static final String EQ = "eq";
    public static final String SETTINGS = "settings";

    private AppScreens() {
    }

    static void open(Context context, String screen) {
        Intent intent = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
        if (intent == null) {
            intent = new Intent(Intent.ACTION_MAIN).setPackage(context.getPackageName())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        context.startActivity(intent.putExtra(EXTRA, screen));
    }
}
