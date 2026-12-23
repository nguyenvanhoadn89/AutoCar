package com.nhaceq.app;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;

import com.nhaceq.app.download.DownloadService;
import com.nhaceq.app.download.DownloadStorage;

/** Tải bài về máy, xin quyền ghi bộ nhớ trước nếu cần. */
@OptIn(markerClass = UnstableApi.class)
final class DownloadPermission {
    private static final int REQUEST_STORAGE = 10;

    private final Activity activity;
    @Nullable
    private Track waiting;

    DownloadPermission(Activity activity) {
        this.activity = activity;
    }

    void download(Track track) {
        if (track.isLocal()) {
            Toast.makeText(activity, R.string.yt_already_local, Toast.LENGTH_SHORT).show();
        } else if (DownloadStorage.needsPermission(activity)) {
            waiting = track;
            activity.requestPermissions(
                    new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQUEST_STORAGE);
        } else {
            DownloadService.start(activity, track);
        }
    }

    void onResult(int request, @NonNull int[] results) {
        if (request != REQUEST_STORAGE || waiting == null) {
            return;
        }
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            DownloadService.start(activity, waiting);
        } else {
            Toast.makeText(activity, R.string.yt_download_no_permission, Toast.LENGTH_LONG).show();
        }
        waiting = null;
    }
}
