package com.mygadget.app;

import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.snackbar.Snackbar;
import com.mygadget.app.api.ApiClient;
import com.mygadget.app.api.ApiService;
import com.mygadget.app.utils.ApiUtils;
import com.mygadget.app.utils.InsetsHelper;
import com.mygadget.app.utils.OrderStatusHelper;
import com.mygadget.app.utils.TokenManager;
import com.mygadget.app.views.SimpleBarChartView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Layar Statistik Penjualan Admin (GET api/admin/stats?days=7|30, hanya membaca data).
 */
public class AdminStatsActivity extends AppCompatActivity {

    private static final String TAG = "ADMIN_STATS";
    private static final String STATE_SELECTED_DAYS = "selected_days";

    private static final String[] STATUS_ORDER = {
            OrderStatusHelper.STATUS_WAITING,
            OrderStatusHelper.STATUS_PAID,
            OrderStatusHelper.STATUS_SHIPPED,
            OrderStatusHelper.STATUS_DONE,
            OrderStatusHelper.STATUS_CANCELLED
    };

    private enum UiState { LOADING, CONTENT, ERROR }

    private View rootAdminStats;
    private SwipeRefreshLayout swipeRefresh;
    private ProgressBar progressStats;
    private View layoutError;
    private TextView tvError;
    private Snackbar activeSnackbar;

    private TextView tvRevenue;
    private TextView tvOrdersTotal;
    private TextView tvItemsSold;
    private TextView tvUsersTotal;
    private LinearLayout containerStatusRows;
    private SimpleBarChartView chartDailyRevenue;
    private TextView tvChartCaption;
    private LinearLayout containerTopProducts;
    private TextView tvTopProductsEmpty;
    private LinearLayout containerLowStock;
    private TextView tvLowStockEmpty;

    private ApiService apiService;
    private Call<ResponseBody> statsCall;

    private int selectedDays = 7;
    private boolean hasLoadedContent = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        TokenManager tokenManager = new TokenManager(this);
        if (!tokenManager.isLoggedIn()) {
            redirectToLogin();
            return;
        }
        if (!tokenManager.isAdmin()) {
            redirectNonAdmin();
            return;
        }

        if (savedInstanceState != null) {
            int restored = savedInstanceState.getInt(STATE_SELECTED_DAYS, 7);
            selectedDays = (restored == 30) ? 30 : 7;
        }

        setContentView(R.layout.activity_admin_stats);

        rootAdminStats = findViewById(R.id.rootAdminStats);
        MaterialToolbar toolbar = findViewById(R.id.toolbarAdminStats);
        toolbar.setNavigationOnClickListener(v -> finish());
        InsetsHelper.setDarkStatusBarIcons(this, true);
        InsetsHelper.applyToolbarStatusBarInset(toolbar);
        InsetsHelper.applyBottomNavBarInset(findViewById(R.id.layoutAdminStatsContent));

        swipeRefresh = findViewById(R.id.swipeRefreshAdminStats);
        progressStats = findViewById(R.id.progressAdminStats);
        layoutError = findViewById(R.id.layoutAdminStatsError);
        tvError = findViewById(R.id.tvAdminStatsError);
        View btnRetry = findViewById(R.id.btnAdminStatsRetry);
        ChipGroup chipGroupPeriod = findViewById(R.id.chipGroupStatsPeriod);

        tvRevenue = findViewById(R.id.tvStatsRevenue);
        tvOrdersTotal = findViewById(R.id.tvStatsOrdersTotal);
        tvItemsSold = findViewById(R.id.tvStatsItemsSold);
        tvUsersTotal = findViewById(R.id.tvStatsUsersTotal);
        containerStatusRows = findViewById(R.id.containerStatsStatusRows);
        chartDailyRevenue = findViewById(R.id.chartDailyRevenue);
        tvChartCaption = findViewById(R.id.tvStatsChartCaption);
        containerTopProducts = findViewById(R.id.containerStatsTopProducts);
        tvTopProductsEmpty = findViewById(R.id.tvStatsTopProductsEmpty);
        containerLowStock = findViewById(R.id.containerStatsLowStock);
        tvLowStockEmpty = findViewById(R.id.tvStatsLowStockEmpty);

        apiService = ApiClient.getClient(tokenManager).create(ApiService.class);

        chipGroupPeriod.check(selectedDays == 30 ? R.id.chipStats30Days : R.id.chipStats7Days);
        chipGroupPeriod.setOnCheckedStateChangeListener((group, checkedIds) -> {
            int checkedId = checkedIds.isEmpty() ? R.id.chipStats7Days : checkedIds.get(0);
            int newDays = (checkedId == R.id.chipStats30Days) ? 30 : 7;
            if (newDays != selectedDays) {
                selectedDays = newDays;
                loadStats(false);
            }
        });

        swipeRefresh.setColorSchemeResources(R.color.primary_navy, R.color.primary_blue);
        swipeRefresh.setOnRefreshListener(() -> loadStats(true));
        btnRetry.setOnClickListener(v -> loadStats(false));

        loadStats(false);
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_SELECTED_DAYS, selectedDays);
    }

    @Override
    protected void onResume() {
        super.onResume();
        InsetsHelper.setDarkStatusBarIcons(this, true);
    }

    private void loadStats(boolean fromPullToRefresh) {
        if (statsCall != null) {
            statsCall.cancel();
        }
        dismissSnackbar();

        if (!hasLoadedContent && !fromPullToRefresh) {
            showState(UiState.LOADING, null);
        } else if (!fromPullToRefresh) {
            swipeRefresh.setRefreshing(true);
        }

        statsCall = apiService.getAdminStats(selectedDays);
        statsCall.enqueue(new Callback<ResponseBody>() {
            @Override
            @SuppressWarnings("unchecked")
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                swipeRefresh.setRefreshing(false);

                if (response.code() == 401) return;
                if (response.code() == 403) {
                    redirectNonAdmin();
                    return;
                }

                if (response.isSuccessful() && response.body() != null) {
                    try {
                        Map<String, Object> body = ApiUtils.readJson(response.body());
                        if (body != null && body.get("data") instanceof Map) {
                            bindStats((Map<String, Object>) body.get("data"));
                            hasLoadedContent = true;
                            showState(UiState.CONTENT, null);
                        } else {
                            handleLoadFailure(getString(R.string.error_generic));
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Gagal parse statistik admin", e);
                        handleLoadFailure(getString(R.string.error_generic));
                    }
                } else {
                    Map<String, Object> err = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(err, "Gagal memuat statistik (HTTP " + response.code() + ")");
                    handleLoadFailure(msg);
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                swipeRefresh.setRefreshing(false);
                Log.e(TAG, "Gagal koneksi statistik admin: " + t.getMessage());
                handleLoadFailure(getString(R.string.error_network));
            }
        });
    }

    @SuppressWarnings("unchecked")
    private void bindStats(@NonNull Map<String, Object> data) {
        Map<String, Object> totals = data.get("totals") instanceof Map
                ? (Map<String, Object>) data.get("totals")
                : null;

        long revenue = totals != null ? ApiUtils.getLong(totals, "revenue") : 0L;
        int ordersTotal = totals != null ? ApiUtils.getInt(totals, "orders_total") : 0;
        int itemsSold = totals != null ? ApiUtils.getInt(totals, "items_sold") : 0;
        int usersTotal = totals != null ? ApiUtils.getInt(totals, "users_total") : 0;

        tvRevenue.setText(ApiUtils.formatRupiah(revenue));
        tvOrdersTotal.setText(String.valueOf(ordersTotal));
        tvItemsSold.setText(String.valueOf(itemsSold));
        tvUsersTotal.setText(String.valueOf(usersTotal));

        // Pesanan per status
        Map<String, Object> byStatus = (totals != null && totals.get("orders_by_status") instanceof Map)
                ? (Map<String, Object>) totals.get("orders_by_status")
                : null;
        renderStatusRows(byStatus);

        // Grafik batang harian
        List<?> rawDaily = data.get("daily") instanceof List ? (List<?>) data.get("daily") : null;
        renderDailyChart(rawDaily);

        // Produk terlaris
        List<?> rawTop = data.get("top_products") instanceof List ? (List<?>) data.get("top_products") : null;
        renderTopProducts(rawTop);

        // Stok menipis
        List<?> rawLow = data.get("low_stock") instanceof List ? (List<?>) data.get("low_stock") : null;
        renderLowStock(rawLow);
    }

    private void renderStatusRows(@Nullable Map<String, Object> byStatus) {
        containerStatusRows.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(this);
        for (String statusKey : STATUS_ORDER) {
            View row = inflater.inflate(R.layout.item_stats_status_row, containerStatusRows, false);
            TextView tvBadge = row.findViewById(R.id.tvStatsStatusBadge);
            TextView tvCount = row.findViewById(R.id.tvStatsStatusCount);

            OrderStatusHelper.applyStatusBadge(tvBadge, statusKey);
            int count = byStatus != null ? ApiUtils.getInt(byStatus, statusKey) : 0;
            tvCount.setText(String.valueOf(count));
            containerStatusRows.addView(row);
        }
    }

    @SuppressWarnings("unchecked")
    private void renderDailyChart(@Nullable List<?> rawDaily) {
        List<SimpleBarChartView.BarEntry> entries = new ArrayList<>();
        long periodTotal = 0L;
        long maxDayRevenue = 0L;

        if (rawDaily != null) {
            for (Object obj : rawDaily) {
                if (!(obj instanceof Map)) continue;
                Map<String, Object> item = (Map<String, Object>) obj;
                String dateStr = ApiUtils.getString(item, "date", "");
                long rev = Math.max(0L, ApiUtils.getLong(item, "revenue"));
                int ord = Math.max(0, ApiUtils.getInt(item, "orders"));
                entries.add(new SimpleBarChartView.BarEntry(dateStr, formatShortDate(dateStr), rev, ord));
                periodTotal += rev;
                if (rev > maxDayRevenue) maxDayRevenue = rev;
            }
        }

        chartDailyRevenue.setEntries(entries);
        int daysCount = entries.isEmpty() ? selectedDays : entries.size();
        tvChartCaption.setText(getString(
                R.string.stats_chart_period_summary,
                daysCount,
                ApiUtils.formatRupiah(periodTotal),
                ApiUtils.formatRupiah(maxDayRevenue)
        ));
    }

    /** Ubah "YYYY-MM-DD" menjadi label singkat "DD/MM" agar hemat ruang di sumbu X grafik. */
    @NonNull
    private static String formatShortDate(@Nullable String isoDate) {
        if (isoDate == null) return "";
        String s = isoDate.trim();
        if (s.length() >= 10 && s.charAt(4) == '-' && s.charAt(7) == '-') {
            return s.substring(8, 10) + "/" + s.substring(5, 7);
        }
        return s;
    }

    @SuppressWarnings("unchecked")
    private void renderTopProducts(@Nullable List<?> rawTop) {
        containerTopProducts.removeAllViews();
        int count = 0;
        if (rawTop != null) {
            LayoutInflater inflater = LayoutInflater.from(this);
            for (Object obj : rawTop) {
                if (count >= 5) break;
                if (!(obj instanceof Map)) continue;
                Map<String, Object> item = (Map<String, Object>) obj;
                String name = ApiUtils.getString(item, "product_name", "-");
                int qty = ApiUtils.getInt(item, "quantity_sold");
                long rev = ApiUtils.getLong(item, "revenue");

                count++;
                View row = inflater.inflate(R.layout.item_stats_top_product, containerTopProducts, false);
                TextView tvRank = row.findViewById(R.id.tvTopRank);
                TextView tvName = row.findViewById(R.id.tvTopProductName);
                TextView tvSold = row.findViewById(R.id.tvTopProductSold);
                TextView tvRev = row.findViewById(R.id.tvTopProductRevenue);

                tvRank.setText(String.valueOf(count));
                tvName.setText(name);
                tvSold.setText(getString(R.string.stats_top_product_sold, qty));
                tvRev.setText(ApiUtils.formatRupiah(rev));
                containerTopProducts.addView(row);
            }
        }
        tvTopProductsEmpty.setVisibility(count == 0 ? View.VISIBLE : View.GONE);
    }

    @SuppressWarnings("unchecked")
    private void renderLowStock(@Nullable List<?> rawLow) {
        containerLowStock.removeAllViews();
        int count = 0;
        if (rawLow != null) {
            LayoutInflater inflater = LayoutInflater.from(this);
            for (Object obj : rawLow) {
                if (count >= 10) break;
                if (!(obj instanceof Map)) continue;
                Map<String, Object> item = (Map<String, Object>) obj;
                String name = ApiUtils.getString(item, "name", "-");
                int stock = ApiUtils.getInt(item, "stock");

                count++;
                View row = inflater.inflate(R.layout.item_stats_low_stock, containerLowStock, false);
                TextView tvName = row.findViewById(R.id.tvLowStockName);
                TextView tvBadge = row.findViewById(R.id.tvLowStockBadge);

                tvName.setText(name);
                if (stock <= 0) {
                    tvBadge.setText(R.string.stats_low_stock_out);
                    tvBadge.setBackgroundResource(R.drawable.bg_badge_error);
                    tvBadge.setTextColor(ContextCompat.getColor(this, R.color.status_error_text));
                } else {
                    tvBadge.setText(getString(R.string.stats_low_stock_badge, stock));
                    tvBadge.setBackgroundResource(R.drawable.bg_badge_warning);
                    tvBadge.setTextColor(ContextCompat.getColor(this, R.color.status_warning_text));
                }
                containerLowStock.addView(row);
            }
        }
        tvLowStockEmpty.setVisibility(count == 0 ? View.VISIBLE : View.GONE);
    }

    private void handleLoadFailure(String message) {
        if (!hasLoadedContent) {
            showState(UiState.ERROR, message);
        } else {
            showState(UiState.CONTENT, null);
        }
        showRetrySnackbar(message, () -> loadStats(hasLoadedContent));
    }

    private void showState(UiState state, @Nullable String errorMessage) {
        progressStats.setVisibility(state == UiState.LOADING ? View.VISIBLE : View.GONE);
        swipeRefresh.setVisibility(state == UiState.CONTENT ? View.VISIBLE : View.GONE);
        layoutError.setVisibility(state == UiState.ERROR ? View.VISIBLE : View.GONE);
        if (state == UiState.ERROR) {
            tvError.setText(errorMessage != null ? errorMessage : getString(R.string.error_network));
        }
    }

    private void showRetrySnackbar(String message, Runnable retryAction) {
        dismissSnackbar();
        activeSnackbar = Snackbar.make(rootAdminStats, message, Snackbar.LENGTH_LONG)
                .setAction(R.string.action_retry, v -> retryAction.run());
        activeSnackbar.show();
    }

    private void dismissSnackbar() {
        if (activeSnackbar != null && activeSnackbar.isShown()) {
            activeSnackbar.dismiss();
        }
    }

    private void redirectToLogin() {
        Intent intent = new Intent(this, LoginActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    private void redirectNonAdmin() {
        Toast.makeText(this, R.string.admin_access_denied, Toast.LENGTH_LONG).show();
        Intent intent = new Intent(this, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    @Override
    protected void onDestroy() {
        if (statsCall != null) {
            statsCall.cancel();
            statsCall = null;
        }
        dismissSnackbar();
        super.onDestroy();
    }
}
