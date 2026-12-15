package com.mygadget.app.utils;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

public class TokenManager {
    private static final String TAG = "TokenManager";
    private static final String PREF_NAME = "mygadget_secure_prefs";
    private static final String FALLBACK_PREF_NAME = "mygadget_fallback_prefs";
    private static final String KEY_TOKEN = "jwt_token";
    private static final String KEY_USER_ID = "user_id";
    private static final String KEY_USER_NAME = "user_name";
    private static final String KEY_USER_EMAIL = "user_email";
    private static final String KEY_USER_ROLE = "user_role";

    private final Context appContext;
    private final SharedPreferences prefs;
    private final boolean usingFallback;

    public TokenManager(Context context) {
        this.appContext = context.getApplicationContext();

        SharedPreferences resolved = createEncryptedPrefs(this.appContext);
        if (resolved == null) {
            // Pemulihan 1x: hapus file secure prefs yang korup (mis. setelah restore backup / Keystore reset) lalu coba ulang.
            try {
                this.appContext.deleteSharedPreferences(PREF_NAME);
                resolved = createEncryptedPrefs(this.appContext);
            } catch (Exception retryError) {
                Log.e(TAG, "Gagal memulihkan EncryptedSharedPreferences", retryError);
            }
        }

        if (resolved != null) {
            this.prefs = resolved;
            this.usingFallback = false;
        } else {
            // Fallback aman agar aplikasi tidak macet dengan prefs == null bila Android Keystore bermasalah.
            Log.e(TAG, "EncryptedSharedPreferences tidak tersedia, memakai fallback MODE_PRIVATE");
            this.prefs = this.appContext.getSharedPreferences(FALLBACK_PREF_NAME, Context.MODE_PRIVATE);
            this.usingFallback = true;
        }
    }

    private static SharedPreferences createEncryptedPrefs(Context context) {
        try {
            MasterKey masterKey = new MasterKey.Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build();

            return EncryptedSharedPreferences.create(
                    context,
                    PREF_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            );
        } catch (Exception e) {
            Log.w(TAG, "Gagal inisialisasi EncryptedSharedPreferences: " + e.getMessage());
            return null;
        }
    }

    public Context getAppContext() {
        return appContext;
    }

    public boolean isUsingFallback() {
        return usingFallback;
    }

    public void saveToken(String token) {
        if (prefs != null) {
            prefs.edit().putString(KEY_TOKEN, token).apply();
        }
    }

    public void saveUserSession(int userId, String name, String email, String role) {
        if (prefs != null) {
            prefs.edit()
                    .putInt(KEY_USER_ID, userId)
                    .putString(KEY_USER_NAME, name != null ? name : "")
                    .putString(KEY_USER_EMAIL, email != null ? email : "")
                    .putString(KEY_USER_ROLE, role != null ? role : "user")
                    .apply();
        }
    }

    public String getToken() {
        if (prefs != null) {
            return prefs.getString(KEY_TOKEN, null);
        }
        return null;
    }

    public int getUserId() {
        return prefs != null ? prefs.getInt(KEY_USER_ID, 0) : 0;
    }

    public String getUserName() {
        return prefs != null ? prefs.getString(KEY_USER_NAME, "") : "";
    }

    public String getUserEmail() {
        return prefs != null ? prefs.getString(KEY_USER_EMAIL, "") : "";
    }

    public String getUserRole() {
        return prefs != null ? prefs.getString(KEY_USER_ROLE, "user") : "user";
    }

    public boolean isAdmin() {
        return "admin".equalsIgnoreCase(getUserRole());
    }

    public boolean isLoggedIn() {
        String token = getToken();
        return token != null && !token.trim().isEmpty();
    }

    public void clearToken() {
        if (prefs != null) {
            prefs.edit().clear().apply();
        }
    }
}