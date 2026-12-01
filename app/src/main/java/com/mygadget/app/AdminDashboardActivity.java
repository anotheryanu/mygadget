package com.mygadget.app;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.mygadget.app.api.ApiClient;
import com.mygadget.app.api.ApiService;
import com.mygadget.app.utils.ApiUtils;
import com.mygadget.app.utils.InsetsHelper;
import com.mygadget.app.utils.TokenManager;

import java.util.Map;

import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Dashboard Admin: menampilkan ringkasan total produk & total pengguna nyata dari metadata backend
 * serta navigasi ke Kelola Produk, Kelola User, Katalog User, dan Logout.
 */
public class AdminDashboardActivity extends AppCompatActivity {

    private SwipeRefreshLayout swipeRefresh;
    private TextView tvGreeting, tvStatProducts, tvStatUsers, tvStatsError;
    private View layoutStatsError;

    private TokenManager tokenManager;
    private ApiService apiService;

    private Call<ResponseBody> profileCall;
    private Call<ResponseBody> productCountCall;
    private Call<ResponseBody> userCountCall;

    private boolean productStatFailed = false;
    private boolean userStatFailed = false;
    private int pendingStatCalls = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        tokenManager = new TokenManager(this);
        if (!tokenManager.isLoggedIn()) {
            redirectToLogin();
            return;
        }

        setContentView(R.layout.activity_admin_dashboard);
        InsetsHelper.setDarkStatusBarIcons(this, false);
        InsetsHelper.applyTopStatusBarInset(findViewById(R.id.headerAdminDashboard));
        InsetsHelper.applyBottomNavBarInset(findViewById(R.id.layoutAdminDashboardContent));

        apiService = ApiClient.getClient(tokenManager).create(ApiService.class);

        swipeRefresh = findViewById(R.id.swipeRefreshAdminDashboard);
        tvGreeting = findViewById(R.id.tvAdminGreeting);
        tvStatProducts = findViewById(R.id.tvStatProducts);
        tvStatUsers = findViewById(R.id.tvStatUsers);
        layoutStatsError = findViewById(R.id.layoutDashboardStatsError);
        tvStatsError = findViewById(R.id.tvDashboardStatsError);

        updateGreeting();

        View btnRetry = findViewById(R.id.btnDashboardRetry);
        if (btnRetry != null) {
            btnRetry.setOnClickListener(v -> refreshDashboardData());
        }

        findViewById(R.id.cardManageProducts).setOnClickListener(v ->
                startActivity(new Intent(this, AdminProductActivity.class)));

        findViewById(R.id.cardManageUsers).setOnClickListener(v ->
                startActivity(new Intent(this, AdminUserActivity.class)));

        findViewById(R.id.cardManageOrders).setOnClickListener(v ->
                startActivity(new Intent(this, AdminOrdersActivity.class)));

        findViewById(R.id.cardAdminStats).setOnClickListener(v ->
                startActivity(new Intent(this, AdminStatsActivity.class)));

        findViewById(R.id.btnOpenUserApp).setOnClickListener(v ->
                startActivity(new Intent(this, MainActivity.class)));

        findViewById(R.id.btnAdminLogout).setOnClickListener(v -> confirmLogout());
        findViewById(R.id.btnAdminLogoutIcon).setOnClickListener(v -> confirmLogout());

        swipeRefresh.setColorSchemeResources(R.color.primary_navy);
        swipeRefresh.setOnRefreshListener(this::refreshDashboardData);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshDashboardData();
    }

    private void refreshDashboardData() {
        productStatFailed = false;
        userStatFailed = false;
        pendingStatCalls = 2;
        if (layoutStatsError != null) layoutStatsError.setVisibility(View.GONE);
        verifyAdminProfile();
        loadProductTotal();
        loadUserTotal();
    }

    private void updateGreeting() {
        String name = tokenManager.getUserName().trim();
        if (!name.isEmpty()) {
            tvGreeting.setText("Halo, " + name + " • Administrator");
        } else {
            tvGreeting.setText(R.string.admin_panel_subtitle);
        }
    }

    /** Verifikasi role admin aktual ke backend agar akses dashboard selalu sah. */
    private void verifyAdminProfile() {
        if (profileCall != null) profileCall.cancel();
        profileCall = apiService.getProfile();
        profileCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                if (response.code() == 401) return;

                if (response.isSuccessful() && response.body() != null) {
                    try {
                        Map<String, Object> map = ApiUtils.readJson(response.body());
                        if (map != null && map.get("data") instanceof Map) {
                            Map<String, Object> user = (Map<String, Object>) map.get("data");
                            String role = ApiUtils.getString(user, "role", "user");
                            tokenManager.saveUserSession(
                                    ApiUtils.getInt(user, "id"),
                                    ApiUtils.getString(user, "name", ""),
                                    ApiUtils.getString(user, "email", ""),
                                    role
                            );
                            updateGreeting();
                            if (!"admin".equalsIgnoreCase(role)) {
                                Toast.makeText(AdminDashboardActivity.this,
                                        "Akses admin tidak tersedia untuk akun ini", Toast.LENGTH_LONG).show();
                                Intent intent = new Intent(AdminDashboardActivity.this, MainActivity.class);
                                intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                                startActivity(intent);
                                finish();
                            }
                        }
                    } catch (Exception ignored) {
                    }
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) { }
        });
    }

    private void loadProductTotal() {
        if (productCountCall != null) productCountCall.cancel();
        productCountCall = apiService.getProducts(1, 1);
        productCountCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                onStatCallFinished();
                if (response.isSuccessful() && response.body() != null) {
                    try {
                        Map<String, Object> map = ApiUtils.readJson(response.body());
                        if (map != null && map.get("meta") instanceof Map) {
                            Map<String, Object> meta = (Map<String, Object>) map.get("meta");
                            if (meta.containsKey("total") && meta.get("total") != null) {
                                int total = ApiUtils.getInt(meta, "total");
                                tvStatProducts.setText(String.valueOf(total));
                                productStatFailed = false;
                                updateStatsErrorUi();
                                return;
                            }
                        }
                    } catch (Exception ignored) {
                    }
                }
                tvStatProducts.setText("-");
                productStatFailed = true;
                updateStatsErrorUi();
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                onStatCallFinished();
                tvStatProducts.setText("-");
                productStatFailed = true;
                updateStatsErrorUi();
            }
        });
    }

    private void loadUserTotal() {
        if (userCountCall != null) userCountCall.cancel();
        userCountCall = apiService.getUsers(1, 1, null, null);
        userCountCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                onStatCallFinished();
                if (response.code() == 401) return;

                if (response.code() == 403) {
                    Toast.makeText(AdminDashboardActivity.this, "Akses ditolak (bukan admin)", Toast.LENGTH_LONG).show();
                    Intent intent = new Intent(AdminDashboardActivity.this, MainActivity.class);
                    intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                    startActivity(intent);
                    finish();
                    return;
                }

                if (response.isSuccessful() && response.body() != null) {
                    try {
                        Map<String, Object> map = ApiUtils.readJson(response.body());
                        if (map != null && map.get("meta") instanceof Map) {
                            Map<String, Object> meta = (Map<String, Object>) map.get("meta");
                            if (meta.containsKey("total") && meta.get("total") != null) {
                                int total = ApiUtils.getInt(meta, "total");
                                tvStatUsers.setText(String.valueOf(total));
                                userStatFailed = false;
                                updateStatsErrorUi();
                                return;
                            }
                        }
                    } catch (Exception ignored) {
                    }
                }
                tvStatUsers.setText("-");
                userStatFailed = true;
                updateStatsErrorUi();
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                onStatCallFinished();
                tvStatUsers.setText("-");
                userStatFailed = true;
                updateStatsErrorUi();
            }
        });
    }

    private void onStatCallFinished() {
        pendingStatCalls = Math.max(0, pendingStatCalls - 1);
        if (pendingStatCalls == 0 && swipeRefresh != null && swipeRefresh.isRefreshing()) {
            swipeRefresh.setRefreshing(false);
        }
    }

    private void updateStatsErrorUi() {
        if (layoutStatsError == null) return;
        boolean anyError = productStatFailed || userStatFailed;
        if (anyError && tvStatsError != null) {
            if (productStatFailed && userStatFailed) {
                tvStatsError.setText("Total produk dan total pengguna belum dapat dimuat.");
            } else if (productStatFailed) {
                tvStatsError.setText("Total produk belum dapat dimuat.");
            } else {
                tvStatsError.setText("Total pengguna belum dapat dimuat.");
            }
        }
        layoutStatsError.setVisibility(anyError ? View.VISIBLE : View.GONE);
    }

    private void confirmLogout() {
        new AlertDialog.Builder(this)
                .setTitle("Konfirmasi Logout")
                .setMessage("Apakah Anda yakin ingin keluar dari Admin Panel?")
                .setNegativeButton("Batal", null)
                .setPositiveButton("Logout", (dialog, which) -> {
                    tokenManager.clearToken();
                    Toast.makeText(this, "Berhasil Logout", Toast.LENGTH_SHORT).show();
                    redirectToLogin();
                })
                .show();
    }

    private void redirectToLogin() {
        Intent intent = new Intent(this, LoginActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    @Override
    protected void onDestroy() {
        if (profileCall != null) {
            profileCall.cancel();
            profileCall = null;
        }
        if (productCountCall != null) {
            productCountCall.cancel();
            productCountCall = null;
        }
        if (userCountCall != null) {
            userCountCall.cancel();
            userCountCall = null;
        }
        super.onDestroy();
    }
}
