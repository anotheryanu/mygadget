package com.mygadget.app;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.appcompat.app.AppCompatActivity;

import com.mygadget.app.utils.InsetsHelper;
import com.mygadget.app.utils.TokenManager;

/**
 * Launcher: tampilkan logo 2 detik, lalu cek token.
 * Token ada -> MainActivity, token kosong -> LoginActivity.
 * finish() dipanggil supaya tombol Back tidak kembali ke splash.
 */
public class SplashActivity extends AppCompatActivity {

    private static final long SPLASH_DELAY_MS = 2000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable navigateRunnable = this::navigateNext;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_splash);
        InsetsHelper.setDarkStatusBarIcons(this, false);
        InsetsHelper.applySystemBarsPadding(findViewById(R.id.rootSplash));

        handler.postDelayed(navigateRunnable, SPLASH_DELAY_MS);
    }

    private void navigateNext() {
        // Activity bisa sudah ditutup saat runnable jalan (mis. user keluar aplikasi)
        if (isFinishing() || isDestroyed()) return;

        boolean loggedIn = false;
        boolean isAdmin = false;
        try {
            TokenManager tokenManager = new TokenManager(this);
            loggedIn = tokenManager.isLoggedIn();
            isAdmin = loggedIn && tokenManager.isAdmin();
        } catch (Exception e) {
            // Keystore rusak / data terenkripsi tidak terbaca -> anggap belum login
            e.printStackTrace();
        }

        Class<?> target;
        if (!loggedIn) {
            target = LoginActivity.class;
        } else if (isAdmin) {
            target = AdminDashboardActivity.class;
        } else {
            target = MainActivity.class;
        }

        Intent intent = new Intent(this, target);
        startActivity(intent);
        finish();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(navigateRunnable);
        super.onDestroy();
    }
}
