package com.mygadget.app;

import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.snackbar.Snackbar;
import com.mygadget.app.adapters.ReviewAdapter;
import com.mygadget.app.api.ApiClient;
import com.mygadget.app.api.ApiService;
import com.mygadget.app.utils.ApiUtils;
import com.mygadget.app.utils.InsetsHelper;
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
 * Layar Daftar Semua Ulasan Produk dengan paginasi, pull-to-refresh, dan aksi Edit/Hapus.
 */
public class ProductReviewsActivity extends AppCompatActivity implements ReviewAdapter.OnReviewActionListener {

    public static final String EXTRA_PRODUCT_ID = "extra_product_id";
    public static final String EXTRA_PRODUCT_NAME = "extra_product_name";

    private static final String TAG = "PRODUCT_REVIEWS";
    private static final int PAGE_LIMIT = 20;

    private enum UiState { LOADING, CONTENT, EMPTY, ERROR }

    private View rootReviews;
    private SwipeRefreshLayout swipeRefresh;
    private RecyclerView rvReviews;
    private ProgressBar progressBar;
    private ProgressBar progressLoadMore;
    private View layoutState;
    private TextView tvStateTitle;
    private TextView tvStateDesc;
    private MaterialButton btnRetry;
    private Snackbar activeSnackbar;

    private LinearLayoutManager layoutManager;
    private ReviewAdapter adapter;
    private final List<Map<String, Object>> reviewList = new ArrayList<>();
    private final Set<Integer> loadedIds = new HashSet<>();

    private ApiService apiService;
    private Call<ResponseBody> loadCall;
    private Call<ResponseBody> deleteCall;
    private ActivityResultLauncher<Intent> reviewFormLauncher;

    private int productId = 0;
    private String productName = "";
    private int currentPage = 0;
    private boolean hasMorePages = true;
    private boolean isLoading = false;
    private boolean isDeleting = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_product_reviews);

        rootReviews = findViewById(R.id.rootProductReviews);
        MaterialToolbar toolbar = findViewById(R.id.toolbarProductReviews);
        toolbar.setNavigationOnClickListener(v -> finish());
        InsetsHelper.setDarkStatusBarIcons(this, true);
        InsetsHelper.applyToolbarStatusBarInset(toolbar);

        productId = getIntent().getIntExtra(EXTRA_PRODUCT_ID, 0);
        String nameExtra = getIntent().getStringExtra(EXTRA_PRODUCT_NAME);
        productName = nameExtra != null ? nameExtra.trim() : "";
        if (!productName.isEmpty()) {
            toolbar.setSubtitle(productName);
        }

        swipeRefresh = findViewById(R.id.swipeRefreshReviews);
        rvReviews = findViewById(R.id.rvProductReviews);
        progressBar = findViewById(R.id.progressReviews);
        progressLoadMore = findViewById(R.id.progressReviewsLoadMore);
        layoutState = findViewById(R.id.layoutReviewsState);
        tvStateTitle = findViewById(R.id.tvReviewsStateTitle);
        tvStateDesc = findViewById(R.id.tvReviewsStateDesc);
        btnRetry = findViewById(R.id.btnReviewsRetry);

        InsetsHelper.applyBottomNavBarInset(rvReviews);

        TokenManager tokenManager = new TokenManager(this);
        apiService = ApiClient.getClient(tokenManager).create(ApiService.class);

        layoutManager = new LinearLayoutManager(this);
        rvReviews.setLayoutManager(layoutManager);
        adapter = new ReviewAdapter(this, reviewList, tokenManager.isAdmin(), this);
        rvReviews.setAdapter(adapter);

        reviewFormLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() == RESULT_OK && !isFinishing() && !isDestroyed()) {
                        setResult(RESULT_OK);
                        refreshReviews();
                    }
                }
        );

        swipeRefresh.setColorSchemeResources(R.color.primary_navy, R.color.primary_blue);
        swipeRefresh.setOnRefreshListener(this::refreshReviews);
        btnRetry.setOnClickListener(v -> refreshReviews());

        rvReviews.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                super.onScrolled(recyclerView, dx, dy);
                if (dy <= 0 || isLoading || !hasMorePages) return;
                int visibleCount = layoutManager.getChildCount();
                int totalCount = layoutManager.getItemCount();
                int firstVisible = layoutManager.findFirstVisibleItemPosition();
                if ((visibleCount + firstVisible) >= totalCount - 3) {
                    loadReviews(currentPage + 1, false);
                }
            }
        });

        if (productId <= 0) {
            showState(UiState.ERROR, getString(R.string.review_load_error), "ID produk tidak valid.");
            return;
        }

        loadReviews(1, false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        InsetsHelper.setDarkStatusBarIcons(this, true);
    }

    private void refreshReviews() {
        currentPage = 0;
        hasMorePages = true;
        loadReviews(1, swipeRefresh.isRefreshing());
    }

    private void loadReviews(final int requestedPage, final boolean fromPullToRefresh) {
        if (isLoading && requestedPage > 1) return;
        if (loadCall != null) loadCall.cancel();

        isLoading = true;
        if (requestedPage == 1) {
            progressLoadMore.setVisibility(View.GONE);
            if (reviewList.isEmpty() && !fromPullToRefresh) {
                showState(UiState.LOADING, null, null);
            } else {
                dismissSnackbar();
            }
        } else {
            progressBar.setVisibility(View.GONE);
            progressLoadMore.setVisibility(View.VISIBLE);
        }

        loadCall = apiService.getProductReviews(productId, requestedPage, PAGE_LIMIT);
        loadCall.enqueue(new Callback<ResponseBody>() {
            @Override
            @SuppressWarnings("unchecked")
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                isLoading = false;
                stopLoadingIndicators();
                if (response.code() == 401) return;

                if (!response.isSuccessful() || response.body() == null) {
                    Map<String, Object> err = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(err, "Gagal memuat ulasan (HTTP " + response.code() + ")");
                    handleLoadError(requestedPage, msg);
                    return;
                }

                try {
                    Map<String, Object> body = ApiUtils.readJson(response.body());
                    List<Map<String, Object>> parsed = new ArrayList<>();
                    if (body != null && body.get("data") instanceof List) {
                        for (Object obj : (List<?>) body.get("data")) {
                            if (obj instanceof Map) {
                                parsed.add((Map<String, Object>) obj);
                            }
                        }
                    }

                    int responsePage = requestedPage;
                    int responseTotalPages = requestedPage;
                    if (body != null && body.get("meta") instanceof Map) {
                        Map<String, Object> meta = (Map<String, Object>) body.get("meta");
                        int metaPage = ApiUtils.getInt(meta, "page");
                        int metaTotalPages = ApiUtils.getInt(meta, "total_pages");
                        if (metaPage > 0) responsePage = metaPage;
                        responseTotalPages = Math.max(0, metaTotalPages);
                        hasMorePages = responsePage < responseTotalPages;
                    } else {
                        hasMorePages = parsed.size() >= PAGE_LIMIT;
                    }
                    currentPage = responsePage;

                    if (requestedPage == 1) {
                        reviewList.clear();
                        loadedIds.clear();
                        for (Map<String, Object> item : parsed) {
                            int id = ApiUtils.getInt(item, "id");
                            if (id <= 0 || loadedIds.add(id)) {
                                reviewList.add(item);
                            }
                        }
                        adapter.notifyDataSetChanged();
                    } else {
                        int startPos = reviewList.size();
                        int added = 0;
                        for (Map<String, Object> item : parsed) {
                            int id = ApiUtils.getInt(item, "id");
                            if (id <= 0 || loadedIds.add(id)) {
                                reviewList.add(item);
                                added++;
                            }
                        }
                        if (added > 0) {
                            adapter.notifyItemRangeInserted(startPos, added);
                        } else {
                            hasMorePages = false;
                        }
                    }

                    if (reviewList.isEmpty()) {
                        showState(UiState.EMPTY, getString(R.string.review_empty_title), getString(R.string.review_empty_desc));
                    } else {
                        showState(UiState.CONTENT, null, null);
                    }
                } catch (Exception e) {
                    Log.e(TAG, "Gagal parse daftar ulasan", e);
                    handleLoadError(requestedPage, getString(R.string.error_generic));
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                isLoading = false;
                stopLoadingIndicators();
                Log.e(TAG, "Gagal koneksi ulasan: " + t.getMessage());
                handleLoadError(requestedPage, getString(R.string.error_network));
            }
        });
    }

    @Override
    public void onEditReview(@NonNull Map<String, Object> review) {
        Intent intent = new Intent(this, ReviewFormActivity.class);
        intent.putExtra(ReviewFormActivity.EXTRA_PRODUCT_ID, productId);
        intent.putExtra(ReviewFormActivity.EXTRA_PRODUCT_NAME, productName);
        intent.putExtra(ReviewFormActivity.EXTRA_REVIEW_ID, ApiUtils.getInt(review, "id"));
        intent.putExtra(ReviewFormActivity.EXTRA_RATING, ApiUtils.getInt(review, "rating"));
        intent.putExtra(ReviewFormActivity.EXTRA_COMMENT, ApiUtils.getString(review, "comment", ""));
        reviewFormLauncher.launch(intent);
    }

    @Override
    public void onDeleteReview(int reviewId) {
        if (isDeleting || reviewId <= 0) return;
        new AlertDialog.Builder(this)
                .setTitle(R.string.review_delete_confirm_title)
                .setMessage(R.string.review_delete_confirm_msg)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.review_delete_confirm_ok, (d, which) -> executeDeleteReview(reviewId))
                .show();
    }

    private void executeDeleteReview(int reviewId) {
        if (isDeleting) return;
        isDeleting = true;
        dismissSnackbar();

        if (deleteCall != null) deleteCall.cancel();
        deleteCall = apiService.deleteReview(reviewId);
        deleteCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                isDeleting = false;
                if (response.code() == 401) return;

                if (response.isSuccessful()) {
                    setResult(RESULT_OK);
                    showInfoSnackbar(getString(R.string.review_delete_success));
                    refreshReviews();
                } else {
                    Map<String, Object> err = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(err, "Gagal menghapus ulasan (HTTP " + response.code() + ")");
                    showInfoSnackbar(msg);
                    if (response.code() == 404) {
                        refreshReviews();
                    }
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                isDeleting = false;
                showRetrySnackbar(getString(R.string.error_network), () -> executeDeleteReview(reviewId));
            }
        });
    }

    private void handleLoadError(int failedPage, String message) {
        if (reviewList.isEmpty()) {
            showState(UiState.ERROR, getString(R.string.review_load_error), message);
        } else {
            showState(UiState.CONTENT, null, null);
            showRetrySnackbar(message, () -> {
                if (failedPage <= 1) {
                    refreshReviews();
                } else {
                    loadReviews(failedPage, false);
                }
            });
        }
    }

    private void showState(UiState state, @Nullable String title, @Nullable String desc) {
        if (state != UiState.LOADING && swipeRefresh.isRefreshing()) {
            swipeRefresh.setRefreshing(false);
        }
        if (state == UiState.LOADING || state == UiState.CONTENT || state == UiState.EMPTY) {
            dismissSnackbar();
        }
        progressBar.setVisibility(state == UiState.LOADING ? View.VISIBLE : View.GONE);
        rvReviews.setVisibility(state == UiState.CONTENT ? View.VISIBLE : View.INVISIBLE);

        boolean showOverlay = (state == UiState.EMPTY || state == UiState.ERROR);
        layoutState.setVisibility(showOverlay ? View.VISIBLE : View.GONE);
        if (showOverlay) {
            if (title != null) tvStateTitle.setText(title);
            if (desc != null) tvStateDesc.setText(desc);
            btnRetry.setVisibility(state == UiState.ERROR ? View.VISIBLE : View.GONE);
        }
    }

    private void stopLoadingIndicators() {
        swipeRefresh.setRefreshing(false);
        progressBar.setVisibility(View.GONE);
        progressLoadMore.setVisibility(View.GONE);
    }

    private void showInfoSnackbar(String message) {
        dismissSnackbar();
        activeSnackbar = Snackbar.make(rootReviews, message, Snackbar.LENGTH_LONG);
        activeSnackbar.show();
    }

    private void showRetrySnackbar(String message, Runnable retryAction) {
        dismissSnackbar();
        activeSnackbar = Snackbar.make(rootReviews, message, Snackbar.LENGTH_LONG)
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
        if (loadCall != null) {
            loadCall.cancel();
            loadCall = null;
        }
        if (deleteCall != null) {
            deleteCall.cancel();
            deleteCall = null;
        }
        dismissSnackbar();
        super.onDestroy();
    }
}
