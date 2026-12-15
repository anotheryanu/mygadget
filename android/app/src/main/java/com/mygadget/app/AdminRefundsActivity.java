package com.mygadget.app;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.View;
import android.view.inputmethod.EditorInfo;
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
import com.google.android.material.textfield.TextInputEditText;
import com.mygadget.app.adapters.RefundAdapter;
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
 * Layar Admin Kelola Refund (GET api/admin/refunds) dengan pencarian, filter status, dan paginasi.
 */
public class AdminRefundsActivity extends AppCompatActivity {

    private static final String TAG = "ADMIN_REFUNDS";
    private static final int PAGE_LIMIT = 20;
    private static final int LOAD_MORE_THRESHOLD = 4;
    private static final long SEARCH_DEBOUNCE_MS = 350L;

    private enum UiState { LOADING, CONTENT, EMPTY, ERROR }

    private View rootAdminRefunds;
    private SwipeRefreshLayout swipeRefresh;
    private RecyclerView rvRefunds;
    private ProgressBar progressRefunds;
    private ProgressBar progressLoadMore;
    private View layoutEmpty;
    private TextView tvEmptyTitle;
    private TextView tvEmptyDesc;
    private View btnRetry;
    private Snackbar activeSnackbar;

    private RefundAdapter adapter;
    private final List<Map<String, Object>> refundList = new ArrayList<>();
    private final Set<Integer> loadedIds = new HashSet<>();

    private ApiService apiService;
    private Call<ResponseBody> loadCall;
    private ActivityResultLauncher<Intent> detailLauncher;

    private final Handler searchHandler = new Handler(Looper.getMainLooper());
    @Nullable
    private Runnable searchRunnable;

    @Nullable
    private String selectedStatus = null;
    @Nullable
    private String currentSearch = null;
    private int currentPage = 1;
    private int totalPages = 1;
    private boolean isLoading = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        TokenManager tokenManager = new TokenManager(this);
        if (!"admin".equalsIgnoreCase(tokenManager.getUserRole())) {
            Toast.makeText(this, "Akses khusus admin", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        setContentView(R.layout.activity_admin_refunds);

        rootAdminRefunds = findViewById(R.id.rootAdminRefunds);
        MaterialToolbar toolbar = findViewById(R.id.toolbarAdminRefunds);
        toolbar.setNavigationOnClickListener(v -> finish());
        InsetsHelper.setDarkStatusBarIcons(this, true);
        InsetsHelper.applyToolbarStatusBarInset(toolbar);

        TextInputEditText etSearch = findViewById(R.id.etAdminRefundSearch);
        ChipGroup chipGroup = findViewById(R.id.chipGroupAdminRefundStatus);
        swipeRefresh = findViewById(R.id.swipeRefreshAdminRefunds);
        rvRefunds = findViewById(R.id.rvAdminRefunds);
        progressRefunds = findViewById(R.id.progressAdminRefunds);
        progressLoadMore = findViewById(R.id.progressLoadMoreAdminRefunds);
        layoutEmpty = findViewById(R.id.layoutAdminRefundsEmpty);
        tvEmptyTitle = findViewById(R.id.tvAdminRefundsEmptyTitle);
        tvEmptyDesc = findViewById(R.id.tvAdminRefundsEmptyDesc);
        btnRetry = findViewById(R.id.btnAdminRefundsRetry);

        InsetsHelper.applyBottomNavBarInset(rvRefunds);

        apiService = ApiClient.getClient(tokenManager).create(ApiService.class);

        detailLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (result.getResultCode() == RESULT_OK) {
                        loadRefunds(1, false);
                    }
                }
        );

        LinearLayoutManager layoutManager = new LinearLayoutManager(this);
        rvRefunds.setLayoutManager(layoutManager);
        adapter = new RefundAdapter(this, refundList, true, this::openRefundDetail);
        rvRefunds.setAdapter(adapter);

        rvRefunds.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                super.onScrolled(recyclerView, dx, dy);
                if (dy <= 0 || isLoading || currentPage >= totalPages) return;
                int visibleCount = layoutManager.getChildCount();
                int totalCount = layoutManager.getItemCount();
                int firstVisible = layoutManager.findFirstVisibleItemPosition();
                if (visibleCount + firstVisible >= totalCount - LOAD_MORE_THRESHOLD) {
                    loadRefunds(currentPage + 1, false);
                }
            }
        });

        swipeRefresh.setColorSchemeResources(R.color.primary_navy, R.color.primary_blue);
        swipeRefresh.setOnRefreshListener(() -> loadRefunds(1, false));

        chipGroup.setOnCheckedStateChangeListener((group, checkedIds) -> {
            int checkedId = checkedIds.isEmpty() ? R.id.chipAdminRefundAll : checkedIds.get(0);
            String newStatus = mapChipToStatus(checkedId);
            if (!equalsNullable(selectedStatus, newStatus)) {
                selectedStatus = newStatus;
                loadRefunds(1, true);
            }
        });

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) { }

            @Override
            public void afterTextChanged(Editable s) {
                if (searchRunnable != null) {
                    searchHandler.removeCallbacks(searchRunnable);
                }
                String query = s != null ? s.toString().trim() : "";
                String normalized = query.isEmpty() ? null : query;
                searchRunnable = () -> {
                    if (!equalsNullable(currentSearch, normalized)) {
                        currentSearch = normalized;
                        loadRefunds(1, true);
                    }
                };
                searchHandler.postDelayed(searchRunnable, SEARCH_DEBOUNCE_MS);
            }
        });

        etSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                if (searchRunnable != null) {
                    searchHandler.removeCallbacks(searchRunnable);
                }
                String query = etSearch.getText() != null ? etSearch.getText().toString().trim() : "";
                currentSearch = query.isEmpty() ? null : query;
                loadRefunds(1, true);
                return true;
            }
            return false;
        });

        btnRetry.setOnClickListener(v -> loadRefunds(1, true));
        loadRefunds(1, true);
    }

    @Nullable
    private String mapChipToStatus(int chipId) {
        if (chipId == R.id.chipAdminRefundPending) return OrderStatusHelper.REFUND_STATUS_PENDING;
        if (chipId == R.id.chipAdminRefundApproved) return OrderStatusHelper.REFUND_STATUS_APPROVED;
        if (chipId == R.id.chipAdminRefundRejected) return OrderStatusHelper.REFUND_STATUS_REJECTED;
        return null;
    }

    private static boolean equalsNullable(@Nullable String a, @Nullable String b) {
        return a == null ? b == null : a.equals(b);
    }

    private void openRefundDetail(int refundId) {
        Intent intent = new Intent(this, RefundDetailActivity.class);
        intent.putExtra(RefundDetailActivity.EXTRA_REFUND_ID, refundId);
        detailLauncher.launch(intent);
    }

    private void loadRefunds(int page, boolean showFullLoader) {
        if (loadCall != null) {
            loadCall.cancel();
        }
        dismissSnackbar();
        isLoading = true;

        boolean isFirstPage = page <= 1;
        if (isFirstPage && showFullLoader) {
            if (refundList.isEmpty()) {
                showState(UiState.LOADING, null);
            } else {
                swipeRefresh.setRefreshing(true);
            }
        } else if (!isFirstPage) {
            progressLoadMore.setVisibility(View.VISIBLE);
        }

        loadCall = apiService.getAdminRefunds(page, PAGE_LIMIT, selectedStatus, currentSearch);
        loadCall.enqueue(new Callback<ResponseBody>() {
            @Override
            @SuppressWarnings("unchecked")
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                isLoading = false;
                swipeRefresh.setRefreshing(false);
                progressLoadMore.setVisibility(View.GONE);

                if (response.code() == 401) return;

                if (response.isSuccessful() && response.body() != null) {
                    try {
                        Map<String, Object> body = ApiUtils.readJson(response.body());
                        List<Map<String, Object>> incoming = new ArrayList<>();
                        if (body != null && body.get("data") instanceof List) {
                            for (Object obj : (List<?>) body.get("data")) {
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
                            refundList.clear();
                            loadedIds.clear();
                        }
                        for (Map<String, Object> item : incoming) {
                            int id = ApiUtils.getInt(item, "id");
                            if (id <= 0 || loadedIds.add(id)) {
                                refundList.add(item);
                            }
                        }
                        currentPage = parsedPage;
                        totalPages = parsedTotalPages;
                        adapter.notifyDataSetChanged();

                        showState(refundList.isEmpty() ? UiState.EMPTY : UiState.CONTENT, null);
                    } catch (Exception e) {
                        Log.e(TAG, "Gagal parse daftar refund admin", e);
                        handleLoadFailure(page, getString(R.string.error_generic));
                    }
                } else {
                    Map<String, Object> err = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(err, "Gagal memuat refund (HTTP " + response.code() + ")");
                    handleLoadFailure(page, msg);
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                isLoading = false;
                swipeRefresh.setRefreshing(false);
                progressLoadMore.setVisibility(View.GONE);
                Log.e(TAG, "Gagal koneksi daftar refund admin: " + t.getMessage());
                handleLoadFailure(page, getString(R.string.error_network));
            }
        });
    }

    private void handleLoadFailure(int failedPage, String message) {
        if (refundList.isEmpty()) {
            showState(UiState.ERROR, message);
        } else {
            showState(UiState.CONTENT, null);
        }
        showRetrySnackbar(message, () -> loadRefunds(failedPage, refundList.isEmpty()));
    }

    private void showState(UiState state, @Nullable String errorMessage) {
        progressRefunds.setVisibility(state == UiState.LOADING ? View.VISIBLE : View.GONE);
        swipeRefresh.setVisibility(state == UiState.CONTENT ? View.VISIBLE : View.GONE);

        if (state == UiState.EMPTY) {
            layoutEmpty.setVisibility(View.VISIBLE);
            tvEmptyTitle.setText(R.string.admin_refunds_empty_title);
            tvEmptyDesc.setText((selectedStatus == null && currentSearch == null)
                    ? R.string.admin_refunds_empty_desc
                    : R.string.admin_refunds_empty_filter_desc);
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

    private void showRetrySnackbar(String message, Runnable retryAction) {
        if (rootAdminRefunds == null) return;
        dismissSnackbar();
        activeSnackbar = Snackbar.make(rootAdminRefunds, message, Snackbar.LENGTH_LONG)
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
        if (searchRunnable != null) {
            searchHandler.removeCallbacks(searchRunnable);
        }
        if (loadCall != null) {
            loadCall.cancel();
            loadCall = null;
        }
    }
}
