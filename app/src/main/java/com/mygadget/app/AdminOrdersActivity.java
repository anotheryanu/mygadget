package com.mygadget.app;

import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.snackbar.Snackbar;
import com.mygadget.app.adapters.AdminOrderAdapter;
import com.mygadget.app.api.ApiClient;
import com.mygadget.app.api.ApiService;
import com.mygadget.app.utils.ApiUtils;
import com.mygadget.app.utils.InsetsHelper;
import com.mygadget.app.utils.OrderStatusHelper;
import com.mygadget.app.utils.TokenManager;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Layar Admin Kelola Pesanan (GET api/admin/orders) dengan filter status dan paginasi.
 */
public class AdminOrdersActivity extends AppCompatActivity {

    private static final String TAG = "ADMIN_PESANAN";
    private static final int PAGE_LIMIT = 20;
    private static final int LOAD_MORE_THRESHOLD = 4;

    private enum UiState { LOADING, CONTENT, EMPTY, ERROR }

    private View rootAdminOrders;
    private SwipeRefreshLayout swipeRefresh;
    private RecyclerView rvOrders;
    private ProgressBar progressOrders;
    private ProgressBar progressLoadMore;
    private View layoutEmpty;
    private TextView tvEmptyTitle;
    private TextView tvEmptyDesc;
    private View btnRetry;
    private Snackbar activeSnackbar;
    private ActivityResultLauncher<Intent> detailLauncher;

    private AdminOrderAdapter adapter;
    private final List<Map<String, Object>> orderList = new ArrayList<>();
    private final Set<Integer> loadedOrderIds = new HashSet<>();

    private ApiService apiService;
    private Call<ResponseBody> loadCall;

    @Nullable
    private String selectedStatus = null;
    private int currentPage = 1;
    private int totalPages = 1;
    private boolean isLoading = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        TokenManager tokenManager = new TokenManager(this);
        if (!tokenManager.isLoggedIn()) {
            redirectToLogin();
            return;
        }
        if (!"admin".equalsIgnoreCase(tokenManager.getUserRole())) {
            redirectNonAdmin();
            return;
        }

        setContentView(R.layout.activity_admin_orders);

        rootAdminOrders = findViewById(R.id.rootAdminOrders);
        MaterialToolbar toolbar = findViewById(R.id.toolbarAdminOrders);
        toolbar.setNavigationOnClickListener(v -> finish());
        InsetsHelper.setDarkStatusBarIcons(this, true);
        InsetsHelper.applyToolbarStatusBarInset(toolbar);

        swipeRefresh = findViewById(R.id.swipeRefreshAdminOrders);
        rvOrders = findViewById(R.id.rvAdminOrders);
        progressOrders = findViewById(R.id.progressAdminOrders);
        progressLoadMore = findViewById(R.id.progressLoadMoreAdminOrders);
        layoutEmpty = findViewById(R.id.layoutAdminOrdersEmpty);
        tvEmptyTitle = findViewById(R.id.tvAdminOrdersEmptyTitle);
        tvEmptyDesc = findViewById(R.id.tvAdminOrdersEmptyDesc);
        btnRetry = findViewById(R.id.btnAdminOrdersRetry);
        ChipGroup chipGroup = findViewById(R.id.chipGroupAdminOrderStatus);

        InsetsHelper.applyBottomNavBarInset(rvOrders);

        apiService = ApiClient.getClient(tokenManager).create(ApiService.class);

        detailLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (result.getResultCode() == RESULT_OK) {
                        Intent data = result.getData();
                        if (data != null) {
                            String conflictMsg = data.getStringExtra(AdminOrderDetailActivity.EXTRA_CONFLICT_MESSAGE);
                            if (conflictMsg != null && !conflictMsg.trim().isEmpty()) {
                                showInfoSnackbar(conflictMsg);
                            }
                        }
                        loadOrders(1, false);
                    }
                }
        );

        LinearLayoutManager layoutManager = new LinearLayoutManager(this);
        rvOrders.setLayoutManager(layoutManager);
        adapter = new AdminOrderAdapter(this, orderList, this::openOrderDetail);
        rvOrders.setAdapter(adapter);

        rvOrders.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                super.onScrolled(recyclerView, dx, dy);
                if (dy <= 0 || isLoading || currentPage >= totalPages) return;
                int visibleCount = layoutManager.getChildCount();
                int totalCount = layoutManager.getItemCount();
                int firstVisible = layoutManager.findFirstVisibleItemPosition();
                if (visibleCount + firstVisible >= totalCount - LOAD_MORE_THRESHOLD) {
                    loadOrders(currentPage + 1, false);
                }
            }
        });

        swipeRefresh.setColorSchemeResources(R.color.primary_navy, R.color.primary_blue);
        swipeRefresh.setOnRefreshListener(() -> loadOrders(1, false));

        chipGroup.setOnCheckedStateChangeListener((group, checkedIds) -> {
            int checkedId = checkedIds.isEmpty() ? R.id.chipAdminOrderAll : checkedIds.get(0);
            String newStatus = mapChipToStatus(checkedId);
            if (!equalsNullable(selectedStatus, newStatus)) {
                selectedStatus = newStatus;
                loadOrders(1, true);
            }
        });

        btnRetry.setOnClickListener(v -> loadOrders(1, true));

        loadOrders(1, true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        InsetsHelper.setDarkStatusBarIcons(this, true);
    }

    @Nullable
    private String mapChipToStatus(int chipId) {
        if (chipId == R.id.chipAdminOrderWaiting) return OrderStatusHelper.STATUS_WAITING;
        if (chipId == R.id.chipAdminOrderPaid) return OrderStatusHelper.STATUS_PAID;
        if (chipId == R.id.chipAdminOrderShipped) return OrderStatusHelper.STATUS_SHIPPED;
        if (chipId == R.id.chipAdminOrderDone) return OrderStatusHelper.STATUS_DONE;
        if (chipId == R.id.chipAdminOrderCancelled) return OrderStatusHelper.STATUS_CANCELLED;
        return null;
    }

    private static boolean equalsNullable(@Nullable String a, @Nullable String b) {
        return a == null ? b == null : a.equals(b);
    }

    private void openOrderDetail(@NonNull Map<String, Object> order) {
        Intent intent = new Intent(this, AdminOrderDetailActivity.class);
        intent.putExtra(AdminOrderDetailActivity.EXTRA_ORDER_JSON, ApiUtils.toJson(order));
        detailLauncher.launch(intent);
    }

    private void loadOrders(int page, boolean showFullLoader) {
        if (loadCall != null) {
            loadCall.cancel();
        }
        isLoading = true;

        boolean isFirstPage = page <= 1;
        if (isFirstPage && showFullLoader) {
            if (orderList.isEmpty()) {
                showState(UiState.LOADING, null);
            } else {
                swipeRefresh.setRefreshing(true);
            }
        } else if (!isFirstPage) {
            progressLoadMore.setVisibility(View.VISIBLE);
        }

        loadCall = apiService.getAdminOrders(page, PAGE_LIMIT, selectedStatus);
        loadCall.enqueue(new Callback<ResponseBody>() {
            @Override
            @SuppressWarnings("unchecked")
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                isLoading = false;
                swipeRefresh.setRefreshing(false);
                progressLoadMore.setVisibility(View.GONE);

                if (response.code() == 401) return;
                if (response.code() == 403) {
                    redirectNonAdmin();
                    return;
                }

                if (response.isSuccessful() && response.body() != null) {
                    try {
                        Map<String, Object> body = ApiUtils.readJson(response.body());
                        List<Map<String, Object>> incoming = new ArrayList<>();
                        if (body != null && body.get("data") instanceof List) {
                            List<?> rawList = (List<?>) body.get("data");
                            for (Object obj : rawList) {
                                if (obj instanceof Map) {
                                    incoming.add((Map<String, Object>) obj);
                                }
                            }
                        }

                        int parsedPage = page;
                        int parsedTotalPages = 1;
                        if (body != null && body.get("meta") instanceof Map) {
                            Map<String, Object> meta = (Map<String, Object>) body.get("meta");
                            parsedPage = Math.max(1, ApiUtils.getInt(meta, "page"));
                            parsedTotalPages = Math.max(1, ApiUtils.getInt(meta, "total_pages"));
                        }

                        if (isFirstPage) {
                            orderList.clear();
                            loadedOrderIds.clear();
                        }
                        for (Map<String, Object> order : incoming) {
                            int id = ApiUtils.getInt(order, "id");
                            if (id <= 0 || loadedOrderIds.add(id)) {
                                orderList.add(order);
                            }
                        }
                        currentPage = parsedPage;
                        totalPages = parsedTotalPages;
                        adapter.notifyDataSetChanged();

                        showState(orderList.isEmpty() ? UiState.EMPTY : UiState.CONTENT, null);
                    } catch (Exception e) {
                        Log.e(TAG, "Gagal parse daftar pesanan admin", e);
                        handleLoadFailure(page, getString(R.string.error_generic));
                    }
                } else {
                    Map<String, Object> err = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(err, "Gagal memuat pesanan (HTTP " + response.code() + ")");
                    handleLoadFailure(page, msg);
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                isLoading = false;
                swipeRefresh.setRefreshing(false);
                progressLoadMore.setVisibility(View.GONE);
                Log.e(TAG, "Gagal koneksi daftar pesanan admin: " + t.getMessage());
                handleLoadFailure(page, getString(R.string.error_network));
            }
        });
    }

    private void handleLoadFailure(int failedPage, String message) {
        if (orderList.isEmpty()) {
            showState(UiState.ERROR, message);
        } else {
            showState(UiState.CONTENT, null);
        }
        showRetrySnackbar(message, () -> loadOrders(failedPage, orderList.isEmpty()));
    }

    private void showState(UiState state, @Nullable String errorMessage) {
        progressOrders.setVisibility(state == UiState.LOADING ? View.VISIBLE : View.GONE);
        swipeRefresh.setVisibility(state == UiState.CONTENT ? View.VISIBLE : View.GONE);

        if (state == UiState.EMPTY) {
            layoutEmpty.setVisibility(View.VISIBLE);
            tvEmptyTitle.setText(R.string.admin_orders_empty_title);
            tvEmptyDesc.setText(selectedStatus == null
                    ? R.string.admin_orders_empty_desc
                    : R.string.admin_orders_empty_filter_desc);
            btnRetry.setVisibility(View.GONE);
        } else if (state == UiState.ERROR) {
            layoutEmpty.setVisibility(View.VISIBLE);
            tvEmptyTitle.setText(R.string.error_load_title);
            tvEmptyDesc.setText(errorMessage != null ? errorMessage : getString(R.string.error_network));
            btnRetry.setVisibility(View.VISIBLE);
        } else {
            layoutEmpty.setVisibility(View.GONE);
        }
    }

    private void showInfoSnackbar(String message) {
        if (rootAdminOrders == null) return;
        dismissSnackbar();
        activeSnackbar = Snackbar.make(rootAdminOrders, message, Snackbar.LENGTH_LONG);
        activeSnackbar.show();
    }

    private void showRetrySnackbar(String message, Runnable retryAction) {
        if (rootAdminOrders == null) return;
        dismissSnackbar();
        activeSnackbar = Snackbar.make(rootAdminOrders, message, Snackbar.LENGTH_LONG)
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
        super.onDestroy();
        if (loadCall != null) {
            loadCall.cancel();
            loadCall = null;
        }
    }
}
