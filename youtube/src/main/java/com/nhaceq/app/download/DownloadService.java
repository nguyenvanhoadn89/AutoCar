package com.nhaceq.app.download;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;
import androidx.media3.common.C;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;

import com.nhaceq.app.PlayerActivity;
import com.nhaceq.app.R;
import com.nhaceq.app.Track;
import com.nhaceq.app.yt.HttpDownloader;
import com.nhaceq.app.yt.YoutubeDataSource;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import okhttp3.Request;
import okhttp3.Response;

/** Tải lần lượt từng bài ở nền, có thông báo tiến độ và nút huỷ. */
@OptIn(markerClass = UnstableApi.class)
public final class DownloadService extends Service {
    private static final String CHANNEL = "downloads";
    private static final String ACTION_CANCEL = "cancel";
    private static final int PROGRESS_ID = 2001;
    private static final int FIRST_RESULT_ID = 2100;
    /** Tải chiếm phần đầu của thanh tiến độ, chuyển đổi chiếm phần còn lại. */
    private static final float DOWNLOAD_SHARE = 0.3f;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private NotificationManager notifications;
    private PowerManager.WakeLock wakeLock;
    private int waiting;
    private int nextResultId = FIRST_RESULT_ID;
    private int shownPercent = -1;

    public static void start(Context context, Track track) {
        ContextCompat.startForegroundService(context, new Intent(context, DownloadService.class)
                .putExtra("id", track.id).putExtra("title", track.title)
                .putExtra("artist", track.artist).putExtra("thumbnail", track.thumbnail));
        Toast.makeText(context, context.getString(R.string.yt_download_started, track.title),
                Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        notifications = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            notifications.createNotificationChannel(new NotificationChannel(CHANNEL,
                    getString(R.string.yt_downloads), NotificationManager.IMPORTANCE_LOW));
        }
        wakeLock = ((PowerManager) getSystemService(POWER_SERVICE))
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NhacEQ:download");
        wakeLock.acquire(60 * 60 * 1000L);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (ACTION_CANCEL.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        Track track = new Track(intent.getStringExtra("id"), intent.getStringExtra("title"),
                intent.getStringExtra("artist"), intent.getStringExtra("thumbnail"), 0);
        if (waiting++ == 0) {
            ServiceCompat.startForeground(this, PROGRESS_ID, progress(track.title, 0),
                    Build.VERSION.SDK_INT >= 29 ? ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC : 0);
        }
        executor.execute(() -> run(track));
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        executor.shutdownNow(); // ngắt luồng: việc tải và chuyển đổi dừng lại, tệp tạm được xoá
        main.removeCallbacksAndMessages(null);
        if (wakeLock.isHeld()) {
            wakeLock.release();
        }
        super.onDestroy();
    }

    /** Android 15 trở lên giới hạn thời gian tải nền mỗi ngày, quá hạn phải dừng ngay. */
    @Override
    public void onTimeout(int startId, int type) {
        stopSelf();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void run(Track track) {
        IOException error = null;
        try {
            download(track);
        } catch (IOException e) {
            android.util.Log.e("DownloadService", "Tải thất bại: " + track.id, e);
            error = e;
        }
        IOException result = error;
        main.post(() -> onFinished(track, result));
    }

    private void onFinished(Track track, @Nullable IOException error) {
        String text = error == null
                ? getString(R.string.yt_download_done, DownloadStorage.folderName(this))
                : getString(R.string.yt_download_failed);
        notifications.notify(nextResultId++, new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.yt_ic_download)
                .setContentTitle(track.title)
                .setContentText(text)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(openApp())
                .setAutoCancel(true)
                .build());
        Toast.makeText(this, track.title + "\n" + text, Toast.LENGTH_LONG).show();
        if (--waiting == 0) {
            stopSelf();
        }
    }

    private void download(Track track) throws IOException {
        File aac = File.createTempFile("download", ".aac", getCacheDir());
        File result = File.createTempFile("download", ".out", getCacheDir());
        try {
            fetch(track.id, aac, f -> show(track.title, f * DOWNLOAD_SHARE));
            AudioConverter.Progress progress =
                    f -> show(track.title, DOWNLOAD_SHARE + f * (1 - DOWNLOAD_SHARE));
            String format = DownloadStorage.format(this);
            if (format.equals(DownloadStorage.M4A)) {
                AudioConverter.toM4a(aac, result, progress);
            } else {
                try (OutputStream out = new BufferedOutputStream(new FileOutputStream(result))) {
                    out.write(Id3.create(track.title, track.artist, cover(track.thumbnail)));
                    AudioConverter.toMp3(aac, out, progress);
                }
            }
            DownloadStorage.save(this, result,
                    DownloadStorage.fileName(track.title, track.artist), format);
        } finally {
            aac.delete();
            result.delete();
        }
    }

    static void fetch(String id, File target, AudioConverter.Progress progress) throws IOException {
        DataSource source = new YoutubeDataSource.Factory().createDataSource();
        try (OutputStream out = new FileOutputStream(target)) {
            long length = source.open(new DataSpec(YoutubeDataSource.m4aUriFor(id)));
            byte[] buffer = new byte[64 * 1024];
            long total = 0;
            int count;
            while ((count = source.read(buffer, 0, buffer.length)) != C.RESULT_END_OF_INPUT) {
                out.write(buffer, 0, count);
                total += count;
                progress.onProgress(total / (float) length);
            }
        } finally {
            source.close();
        }
    }

    /** Ảnh bìa JPEG, null nếu không lấy được (bài vẫn được tải bình thường). */
    @Nullable
    private static byte[] cover(String url) {
        if (url.isEmpty()) {
            return null;
        }
        try (Response response = HttpDownloader.CLIENT.newCall(
                new Request.Builder().url(url).build()).execute()) {
            byte[] data = response.body().bytes();
            boolean jpeg = response.isSuccessful() && data.length > 2
                    && (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8;
            return jpeg ? data : null;
        } catch (IOException e) {
            android.util.Log.w("DownloadService", "Không tải được ảnh bìa", e);
            return null;
        }
    }

    private void show(String title, float fraction) {
        int percent = (int) (fraction * 100);
        if (percent != shownPercent) {
            shownPercent = percent;
            notifications.notify(PROGRESS_ID, progress(title, percent));
        }
    }

    private Notification progress(String title, int percent) {
        PendingIntent cancel = PendingIntent.getService(this, 1,
                new Intent(this, DownloadService.class).setAction(ACTION_CANCEL),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.yt_ic_download)
                .setContentTitle(title)
                .setContentText(getString(R.string.yt_downloading, percent))
                .setProgress(100, percent, false)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openApp())
                .addAction(0, getString(R.string.yt_cancel), cancel)
                .build();
    }

    private PendingIntent openApp() {
        Intent launch = getPackageManager().getLaunchIntentForPackage(getPackageName());
        return PendingIntent.getActivity(this, 0,
                launch == null ? new Intent(this, PlayerActivity.class) : launch,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}