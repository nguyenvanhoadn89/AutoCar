package com.nhaceq.app;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.nhaceq.app.yt.GoogleAccount;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Hiện mã đăng nhập Google rồi chờ người dùng xác nhận trên trang của Google. */
public final class LoginActivity extends AppCompatActivity {
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private GoogleAccount account;
    private TextView code;
    private TextView status;
    private Button action;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.yt_activity_login);
        account = GoogleAccount.get(this);
        code = findViewById(R.id.code);
        status = findViewById(R.id.status);
        action = findViewById(R.id.action);
        findViewById(R.id.back).setOnClickListener(v -> finish());
        if (account.isConfigured()) {
            start();
        } else {
            status.setText(R.string.yt_login_not_configured);
            action.setVisibility(View.GONE);
        }
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void start() {
        code.setText("");
        status.setText(R.string.yt_login_loading);
        action.setVisibility(View.GONE);
        executor.execute(() -> {
            try {
                GoogleAccount.DeviceCode device = account.requestCode();
                main.post(() -> showCode(device));
                waitForApproval(device);
            } catch (IOException e) {
                android.util.Log.e("LoginActivity", "Đăng nhập thất bại", e);
                main.post(() -> showFailure(R.string.yt_login_failed));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt(); // màn hình đã đóng
            }
        });
    }

    private void waitForApproval(GoogleAccount.DeviceCode device) throws InterruptedException {
        long deadline = System.nanoTime() + device.expiresInSeconds * 1_000_000_000L;
        while (System.nanoTime() - deadline < 0) {
            Thread.sleep(device.intervalSeconds() * 1000L);
            GoogleAccount.PollResult result;
            try {
                result = account.poll(device);
            } catch (IOException e) {
                // Mạng có thể chập chờn khi chuyển sang trình duyệt: cứ hỏi lại
                android.util.Log.w("LoginActivity", "Chưa hỏi được Google", e);
                continue;
            }
            if (result == GoogleAccount.PollResult.SIGNED_IN) {
                main.post(() -> {
                    Toast.makeText(this, R.string.yt_login_done, Toast.LENGTH_SHORT).show();
                    finish();
                });
                return;
            }
            if (result == GoogleAccount.PollResult.DENIED) {
                main.post(() -> showFailure(R.string.yt_login_denied));
                return;
            }
            if (result == GoogleAccount.PollResult.EXPIRED) {
                break;
            }
        }
        main.post(() -> showFailure(R.string.yt_login_expired));
    }

    private void showCode(GoogleAccount.DeviceCode device) {
        code.setText(device.userCode);
        status.setText(getString(R.string.yt_login_instructions, device.verificationUrl));
        action.setText(R.string.yt_login_open);
        action.setVisibility(View.VISIBLE);
        action.setOnClickListener(v -> {
            ((ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE))
                    .setPrimaryClip(ClipData.newPlainText("code", device.userCode));
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(device.verificationUrl)));
            } catch (ActivityNotFoundException e) {
                Toast.makeText(this, R.string.yt_login_no_browser, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void showFailure(int message) {
        code.setText("");
        status.setText(message);
        action.setText(R.string.yt_retry);
        action.setVisibility(View.VISIBLE);
        action.setOnClickListener(v -> start());
    }
}