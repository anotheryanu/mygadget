package com.mygadget.app;

import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.snackbar.Snackbar;
import com.mygadget.app.adapters.OrderAdapter;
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
 * Layar Riwayat Pesanan pengguna (GET api/orders) dengan filter status dan paginasi.
 */
public class OrderHistoryActivity extends AppCompatActivity {

    private static final String TAG = "RIWAYAT_PESANAN";
    private static final int PAGE_LIMIT = 20;
    private static final int LOAD_MORE_THRESHOLD = 4;

    private enum UiState { LOADING, CONTENT, EMPTY, ERROR }

    private View rootOrderHistory;
    private SwipeRefreshLayout swipeRefresh;
    private RecyclerView rvOrders;
    private ProgressBar progressOrders;
    private ProgressBar progressLoadMore;
    private View layoutEmpty;
    private TextView tvEmptyTitle;
    private TextView tvEmptyDesc;
    private View btnExplore;
    private View btnRetry;
    private Snackbar activeSnackbar;

    private OrderAdapter adapter;
    private final List<Map<String, Object>> orderList = new ArrayList<>();
    private final Set<Integer> loadedOrderIds = new HashSet<>();

    private ApiService apiService;
    private Call<ResponseBody> loadCall;

    @Nullable
    private String selectedStatus = null;
    private int currentPage = 1;
    private int totalPages = 1;
    private boolean isLoading = false;
    private boolean hasLoadedOnce = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_order_history);

        rootOrderHistory = findViewById(R.id.rootOrderHistory);
        MaterialToolbar toolbar = findViewById(R.id.toolbarOrderHistory);
        toolbar.setNavigationOnClickListener(v -> finish());
        InsetsHelper.setDarkStatusBarIcons(this, true);
        InsetsHelper.applyToolbarStatusBarInset(toolbar);

        swipeRefresh = findViewById(R.id.swipeRefreshOrders);
        rvOrders = findViewById(R.id.rvOrders);
        progressOrders = findViewById(R.id.progressOrders);
        progressLoadMore = findViewById(R.id.progressLoadMoreOrders);
        layoutEmpty = findViewById(R.id.layoutOrdersEmpty);
        tvEmptyTitle = findViewById(R.id.tvOrdersEmptyTitle);
        tvEmptyDesc = findViewById(R.id.tvOrdersEmptyDesc);
        btnExplore = findViewById(R.id.btnOrdersExplore);
        btnRetry = findViewById(R.id.btnOrdersRetry);
        ChipGroup chipGroup = findViewById(R.id.chipGroupOrderStatus);

        InsetsHelper.applyBottomNavBarInset(rvOrders);

        TokenManager tokenManager = new TokenManager(this);
        apiService = ApiClient.getClient(tokenManager).create(ApiService.class);

        LinearLayoutManager layoutManager = new LinearLayoutManager(this);
        rvOrders.setLayoutManager(layoutManager);
        adapter = new OrderAdapter(this, orderList, this::openOrderDetail);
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
            int checkedId = checkedIds.isEmpty() ? R.id.chipOrderAll : checkedIds.get(0);
            String newStatus = mapChipToStatus(checkedId);
            if (!equalsNullable(selectedStatus, newStatus)) {
                selectedStatus = newStatus;
                loadOrders(1, true);
            }
        });

        btnExplore.setOnClickListener(v -> openCatalog());
        btnRetry.setOnClickListener(v -> loadOrders(1, true));

        loadOrders(1, true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        InsetsHelper.setDarkStatusBarIcons(this, true);
        if (hasLoadedOnce && !isLoading) {
            loadOrders(1, false);
        }
    }

    @Nullable
    private String mapChipToStatus(int chipId) {
        if (chipId == R.id.chipOrderWaiting) return OrderStatusHelper.STATUS_WAITING;
        if (chipId == R.id.chipOrderPaid) return OrderStatusHelper.STATUS_PAID;
        if (chipId == R.id.chipOrderShipped) return OrderStatusHelper.STATUS_SHIPPED;
        if (chipId == R.id.chipOrderDone) return OrderStatusHelper.STATUS_DONE;
        if (chipId == R.id.chipOrderCancelled) return OrderStatusHelper.STATUS_CANCELLED;
        return null;
    }

    private static boolean equalsNullable(@Nullable String a, @Nullable String b) {
        return a == null ? b == null : a.equals(b);
    }

    private void openOrderDetail(int orderId) {
        Intent intent = new Intent(this, OrderDetailActivity.class);
        intent.putExtra(OrderDetailActivity.EXTRA_ORDER_ID, orderId);
        startActivity(intent);
    }

    private void openCatalog() {
        Intent intent = new Intent(this, MainActivity.class);
        intent.putExtra(MainActivity.EXTRA_OPEN_CATALOG, true);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
        finish();
    }

    private void loadOrders(int page, boolean showFullLoader) {
        if (loadCall != null) {
            loadCall.cancel();
        }
        dismissSnackbar();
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

        loadCall = apiService.getOrders(page, PAGE_LIMIT, selectedStatus);
        loadCall.enqueue(new Callback<ResponseBody>() {
            @Override
            @SuppressWarnings("unchecked")
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                isLoading = false;
                hasLoadedOnce = true;
                swipeRefresh.setRefreshing(false);
                progressLoadMore.setVisibility(View.GONE);

                if (response.code() == 401) return;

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
                        Log.e(TAG, "Gagal parse daftar pesanan", e);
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
                Log.e(TAG, "Gagal koneksi daftar pesanan: " + t.getMessage());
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
            tvEmptyTitle.setText(R.string.orders_empty_title);
            tvEmptyDesc.setText(selectedStatus == null
                    ? R.string.orders_empty_desc
                    : R.string.orders_empty_filter_desc);
            btnExplore.setVisibility(View.VISIBLE);
            btnRetry.setVisibility(View.GONE);
        } else if (state == UiState.ERROR) {
            layoutEmpty.setVisibility(View.VISIBLE);
            tvEmptyTitle.setText(R.string.error_load_title);
            tvEmptyDesc.setText(errorMessage != null ? errorMessage : getString(R.string.error_network));
            btnExplore.setVisibility(View.GONE);
            btnRetry.setVisibility(View.VISIBLE);
        } else {
            layoutEmpty.setVisibility(View.GONE);
        }
    }

    private void showRetrySnackbar(String message, Runnable retryAction) {
        if (rootOrderHistory == null) return;
        dismissSnackbar();
        activeSnackbar = Snackbar.make(rootOrderHistory, message, Snackbar.LENGTH_LONG)
                .setAction(R.string.action_retry, v -> retryAction.run());
        activeSnackbar.show();
    }

    private void dismissSnackbar() {
        if (activeSnackbar != null && activeSnackbar.isShown()) {
            activeSnackbar.dismiss();
        }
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
