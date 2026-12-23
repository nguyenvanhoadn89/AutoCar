package com.nhaceq.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.nhaceq.app.download.DownloadStorage;
import com.nhaceq.app.yt.GoogleAccount;

import java.io.IOException;

/** Phần YouTube trong trang Cài đặt của AutoCar: chế độ phát, chất lượng video, nơi tải nhạc, tài khoản Google. */
public final class SettingsPanel {
    private static final int PICK_FOLDER = 71;

    private final Activity activity;
    private final View root;
    private final RadioGroup modes;
    private final ChipGroup qualities;

    public SettingsPanel(Activity activity, ViewGroup container) {
        this.activity = activity;
        LayoutInflater inflater =
                LayoutInflater.from(new ContextThemeWrapper(activity, R.style.yt_SettingsTheme));
        root = inflater.inflate(R.layout.yt_panel_settings, container, false);
        container.addView(root);
        modes = root.findViewById(R.id.modes);
        qualities = root.findViewById(R.id.qualities);
        root.findViewById(R.id.download_folder).setOnClickListener(v -> pickFolder());
        root.findViewById(R.id.download_folder_default).setOnClickListener(v -> {
            DownloadStorage.setFolder(activity, null);
            refresh();
        });
        ChipGroup formats = root.findViewById(R.id.formats);
        formats.check(DownloadStorage.format(activity).equals(DownloadStorage.M4A)
                ? R.id.format_m4a : R.id.format_mp3);
        formats.setOnCheckedStateChangeListener((group, ids) -> DownloadStorage.setFormat(activity,
                group.getCheckedChipId() == R.id.format_m4a
                        ? DownloadStorage.M4A : DownloadStorage.MP3));
        modes.setOnCheckedChangeListener((group, id) -> {
            boolean video = id == R.id.mode_video;
            if (video != PlaybackSettings.isVideo(activity)) {
                PlaybackSettings.setVideo(activity, video);
            }
        });
        for (int quality : PlaybackSettings.QUALITIES) {
            Chip chip = (Chip) inflater
                    .inflate(R.layout.yt_item_preset, qualities, false);
            chip.setText(activity.getString(R.string.yt_quality_value, quality));
            chip.setOnClickListener(v -> {
                PlaybackSettings.setQuality(activity, quality);
                refresh();
            });
            qualities.addView(chip);
        }
    }

    private void pickFolder() {
        try {
            activity.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), PICK_FOLDER);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(activity, R.string.yt_no_folder_picker, Toast.LENGTH_LONG).show();
        }
    }

    /** Màn hình chứa bảng này chuyển kết quả của trình chọn thư mục vào đây. */
    public static void onActivityResult(Activity activity, int request, int result, @Nullable Intent data) {
        if (request == PICK_FOLDER && result == Activity.RESULT_OK && data != null && data.getData() != null) {
            DownloadStorage.setFolder(activity, data.getData());
        }
    }

    private void signOut() {
        GoogleAccount account = GoogleAccount.get(activity);
        new Thread(() -> {
            try {
                account.signOut();
            } catch (IOException e) {
                android.util.Log.w("SettingsPanel", "Chưa thu hồi được quyền phía Google", e);
            }
            root.post(this::refresh);
        }).start();
    }

    public void refresh() {
        ((TextView) root.findViewById(R.id.download_folder_name)).setText(
                DownloadStorage.folderName(activity));
        root.findViewById(R.id.download_folder_default).setVisibility(
                DownloadStorage.folder(activity) == null ? View.GONE : View.VISIBLE);
        boolean signedIn = GoogleAccount.get(activity).isSignedIn();
        ((TextView) root.findViewById(R.id.account_status)).setText(
                signedIn ? R.string.yt_signed_in : R.string.yt_signed_out);
        Button action = root.findViewById(R.id.account_action);
        action.setText(signedIn ? R.string.yt_sign_out : R.string.yt_sign_in);
        action.setOnClickListener(v -> {
            if (signedIn) {
                signOut();
            } else {
                activity.startActivity(new Intent(activity, LoginActivity.class));
            }
        });
        modes.check(PlaybackSettings.isVideo(activity) ? R.id.mode_video : R.id.mode_audio);
        for (int i = 0; i < qualities.getChildCount(); i++) {
            ((Chip) qualities.getChildAt(i)).setChecked(
                    PlaybackSettings.QUALITIES[i] == PlaybackSettings.quality(activity));
        }
    }
}