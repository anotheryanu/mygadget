package com.mygadget.app;

import android.app.Application;

import androidx.appcompat.app.AppCompatDelegate;

/**
 * Application class MyGadget: menonaktifkan mode gelap otomatis sementara
 * agar seluruh layar selalu konsisten dengan palet desain light MyGadget.
 */
public class MyGadgetApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
    }
}
