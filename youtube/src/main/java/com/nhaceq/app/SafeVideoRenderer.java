package com.nhaceq.app;

import android.os.Build;

import androidx.annotation.NonNull;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo;
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer;

/**
 * Android 6: mất khung hình thì đóng hẳn bộ giải mã rồi mở lại, không chuyển nó sang khung hình giả. Bộ giải mã của
 * nhiều chip MediaTek đời này chuyển khung hình bị lỗi, có thể làm sập cả app mà không báo gì.
 */
@UnstableApi
final class SafeVideoRenderer extends MediaCodecVideoRenderer {
    private static final boolean OLD = Build.VERSION.SDK_INT < Build.VERSION_CODES.N;

    SafeVideoRenderer(Builder builder) {
        super(builder);
    }

    @Override
    protected boolean codecNeedsSetOutputSurfaceWorkaround(@NonNull String name) {
        return OLD || super.codecNeedsSetOutputSurfaceWorkaround(name);
    }

    @Override
    protected boolean shouldUsePlaceholderSurface(@NonNull MediaCodecInfo info) {
        return !OLD && super.shouldUsePlaceholderSurface(info);
    }
}
