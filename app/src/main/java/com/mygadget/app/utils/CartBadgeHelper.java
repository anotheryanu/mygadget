package com.mygadget.app.utils;

import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.mygadget.app.api.ApiService;

import java.util.Map;

import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Helper bersama untuk memuat angka badge keranjang (summary.total_items)
 * pada header HomeFragment dan ProductFragment tanpa duplikasi kode.
 */
public final class CartBadgeHelper {

    public interface AliveCheck {
        boolean isAlive();
    }

    private CartBadgeHelper() {
    }

    /**
     * Ambil summary.total_items dari GET api/cart lalu perbarui TextView badge.
     * - Sembunyikan badge bila total_items == 0 atau bila request gagal (tanpa menampilkan error).
     * - Tampilkan "99+" bila total_items > 99.
     * - Mengembalikan Call agar pemanggil dapat membatalkannya di onDestroyView/onDestroy.
     */
    @Nullable
    public static Call<ResponseBody> refreshBadge(
            @Nullable ApiService apiService,
            @Nullable TokenManager tokenManager,
            @Nullable TextView badgeView,
            @NonNull AliveCheck aliveCheck) {
        if (badgeView == null) return null;
        if (apiService == null || tokenManager == null || !tokenManager.isLoggedIn()) {
            badgeView.setVisibility(View.GONE);
            return null;
        }

        Call<ResponseBody> call = apiService.getCart();
        call.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> c, @NonNull Response<ResponseBody> response) {
                if (!aliveCheck.isAlive() || c.isCanceled()) return;
                if (response.code() == 401) {
                    badgeView.setVisibility(View.GONE);
                    return;
                }
                if (!response.isSuccessful() || response.body() == null) {
                    badgeView.setVisibility(View.GONE);
                    return;
                }

                try {
                    Map<String, Object> parsed = ApiUtils.readJson(response.body());
                    int totalItems = 0;
                    if (parsed != null && parsed.get("summary") instanceof Map) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> summary = (Map<String, Object>) parsed.get("summary");
                        totalItems = ApiUtils.getInt(summary, "total_items");
                    }
                    applyCount(badgeView, totalItems);
                } catch (Exception e) {
                    badgeView.setVisibility(View.GONE);
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> c, @NonNull Throwable t) {
                if (!aliveCheck.isAlive() || c.isCanceled()) return;
                badgeView.setVisibility(View.GONE);
            }
        });

        return call;
    }

    public static void applyCount(@Nullable TextView badgeView, int totalItems) {
        if (badgeView == null) return;
        if (totalItems <= 0) {
            badgeView.setVisibility(View.GONE);
        } else {
            badgeView.setText(totalItems > 99 ? "99+" : String.valueOf(totalItems));
            badgeView.setVisibility(View.VISIBLE);
        }
    }
}
