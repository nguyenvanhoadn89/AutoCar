package com.nhaceq.app.download;

import android.Manifest;
import android.annotation.TargetApi;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;

import androidx.annotation.Nullable;
import androidx.documentfile.provider.DocumentFile;

import com.nhaceq.app.R;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Định dạng và nơi lưu nhạc tải về. */
public final class DownloadStorage {
    public static final String MP3 = "mp3";
    public static final String M4A = "m4a";
    private static final String DEFAULT_FOLDER = "Nhac Youtube EQ";
    private static final int MAX_NAME = 100;

    private DownloadStorage() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("downloads", Context.MODE_PRIVATE);
    }

    public static String format(Context context) {
        return prefs(context).getString("format", MP3);
    }

    public static void setFormat(Context context, String format) {
        prefs(context).edit().putString("format", format).apply();
    }

    /** Thư mục người dùng đã chọn, null nếu dùng thư mục mặc định. */
    @Nullable
    public static Uri folder(Context context) {
        String value = prefs(context).getString("folder", null);
        return value == null ? null : Uri.parse(value);
    }

    /** Đặt thư mục lưu và giữ quyền ghi lâu dài; null để quay về mặc định. */
    public static void setFolder(Context context, @Nullable Uri folder) {
        int flags = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
        ContentResolver resolver = context.getContentResolver();
        Uri old = folder(context);
        if (folder != null) {
            resolver.takePersistableUriPermission(folder, flags);
        }
        if (old != null && !old.equals(folder)) {
            try {
                resolver.releasePersistableUriPermission(old, flags);
            } catch (SecurityException e) {
                // quyền đã mất từ trước, ví dụ thẻ nhớ bị thay
            }
        }
        prefs(context).edit()
                .putString("folder", folder == null ? null : folder.toString()).apply();
    }

    /** Tên thư mục để hiển thị. */
    public static String folderName(Context context) {
        Uri folder = folder(context);
        if (folder == null) {
            return context.getString(R.string.yt_storage_internal) + "/"
                    + Environment.DIRECTORY_MUSIC + "/" + DEFAULT_FOLDER;
        }
        // Mã dạng "primary:Music/Nhạc" hoặc "1A2B-3C4D:Nhạc"
        String id = DocumentsContract.getTreeDocumentId(folder);
        int colon = id.indexOf(':');
        if (colon < 0) {
            return id;
        }
        return context.getString(id.startsWith("primary:")
                ? R.string.yt_storage_internal : R.string.yt_storage_card) + "/" + id.substring(colon + 1);
    }

    /** Thư mục mặc định trên Android 9 trở về trước cần quyền ghi bộ nhớ. */
    public static boolean needsPermission(Context context) {
        return folder(context) == null && Build.VERSION.SDK_INT < 29
                && context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED;
    }

    static String fileName(String title, String artist) {
        String name = artist.isEmpty() ? title : title + " - " + artist;
        name = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", " ").replaceAll("\\s+", " ").trim();
        if (name.length() > MAX_NAME) {
            name = name.substring(0, MAX_NAME).trim();
        }
        // Tên bắt đầu bằng dấu chấm sẽ thành tệp ẩn
        name = name.replaceFirst("^\\.+", "");
        return name.isEmpty() ? "audio" : name;
    }

    static void save(Context context, File source, String name, String extension) throws IOException {
        Uri folder = folder(context);
        try {
            if (folder != null) {
                saveToTree(context, source, folder, name, extension);
            } else if (Build.VERSION.SDK_INT >= 29) {
                saveToMediaStore(context, source, name, extension);
            } else {
                saveToMusic(context, source, name, extension);
            }
        } catch (SecurityException e) {
            throw new IOException("Không có quyền ghi vào thư mục", e);
        }
    }

    private static String mime(String extension) {
        String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension);
        return mime == null ? "audio/*" : mime;
    }

    private static void saveToTree(Context context, File source, Uri folder, String name,
            String extension) throws IOException {
        DocumentFile directory = DocumentFile.fromTreeUri(context, folder);
        // Hệ thống tự thêm (1), (2)… khi trùng tên
        DocumentFile target = directory == null || !directory.canWrite() ? null
                : directory.createFile(mime(extension), name + "." + extension);
        if (target == null) {
            throw new IOException("Thư mục đã chọn không còn ghi được");
        }
        try {
            copy(source, context.getContentResolver().openOutputStream(target.getUri()));
        } catch (IOException e) {
            target.delete();
            throw e;
        }
    }

    @TargetApi(29)
    private static void saveToMediaStore(Context context, File source, String name,
            String extension) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name + "." + extension);
        values.put(MediaStore.MediaColumns.MIME_TYPE, mime(extension));
        values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                Environment.DIRECTORY_MUSIC + "/" + DEFAULT_FOLDER);
        Uri target = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values);
        if (target == null) {
            throw new IOException("Không tạo được tệp");
        }
        try {
            copy(source, resolver.openOutputStream(target));
        } catch (IOException e) {
            resolver.delete(target, null, null);
            throw e;
        }
    }

    private static void saveToMusic(Context context, File source, String name, String extension)
            throws IOException {
        File directory = new File(Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_MUSIC), DEFAULT_FOLDER);
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("Không tạo được thư mục " + directory);
        }
        File target = new File(directory, name + "." + extension);
        for (int i = 1; target.exists(); i++) {
            target = new File(directory, name + " (" + i + ")." + extension);
        }
        try {
            copy(source, new FileOutputStream(target));
        } catch (IOException e) {
            target.delete();
            throw e;
        }
        // Để bài hiện ngay trong các trình nghe nhạc khác
        MediaScannerConnection.scanFile(context, new String[]{target.getPath()}, null, null);
    }

    private static void copy(File source, @Nullable OutputStream target) throws IOException {
        if (target == null) {
            throw new IOException("Không mở được tệp để ghi");
        }
        try (InputStream in = new FileInputStream(source); OutputStream out = target) {
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = in.read(buffer)) > 0) {
                out.write(buffer, 0, count);
            }
        }
    }
}