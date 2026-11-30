package com.mygadget.app;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.snackbar.Snackbar;
import com.mygadget.app.adapters.ProductAdapter;
import com.mygadget.app.api.ApiClient;
import com.mygadget.app.api.ApiService;
import com.mygadget.app.utils.ApiUtils;
import com.mygadget.app.utils.CartBadgeHelper;
import com.mygadget.app.utils.InsetsHelper;
import com.mygadget.app.utils.TokenManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Tab Home: greeting pengguna, shortcut pencarian & kategori ke Katalog,
 * banner navigasi, serta daftar produk terbaru dengan pagination + status favorit.
 */
public class HomeFragment extends Fragment {

    private static final String TAG = "HOME_PRODUCTS";
    private static final int PAGE_LIMIT = 20;
    private static final int LOAD_MORE_THRESHOLD = 4;

    private enum UiState { LOADING, CONTENT, EMPTY, ERROR }

    private TextView tvGreeting;
    private TextView tvCartBadge;
    private AppBarLayout appBarHome;
    private AppBarLayout.OnOffsetChangedListener appBarOffsetListener;
    private LinearLayout layoutCategories;
    private SwipeRefreshLayout swipeRefresh;
    private RecyclerView rvProducts;
    private ProgressBar progressHome;
    private ProgressBar progressLoadMore;
    private View layoutHomeEmpty;
    private TextView tvHomeEmptyTitle;
    private TextView tvHomeEmpty;
    private View btnHomeRetry;
    private Snackbar activeSnackbar;

    private GridLayoutManager layoutManager;
    private ProductAdapter adapter;
    private final List<Map<String, Object>> productList = new ArrayList<>();
    private final Set<Integer> loadedProductIds = new HashSet<>();
    private final Map<Integer, Integer> favoriteMap = new HashMap<>();
    private final Set<Integer> pendingFavoriteToggles = new HashSet<>();

    private TokenManager tokenManager;
    private ApiService apiService;
    private Call<ResponseBody> loadCall;
    private Call<ResponseBody> favoriteSyncCall;
    private Call<ResponseBody> profileCall;
    private Call<ResponseBody> cartBadgeCall;

    private int currentPage = 0;
    private boolean isLoading = false;
    private boolean hasMorePages = true;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_home, container, false);
        InsetsHelper.applyTopStatusBarInset(view.findViewById(R.id.headerHome));

        tvGreeting = view.findViewById(R.id.tvHomeGreeting);
        tvCartBadge = view.findViewById(R.id.tvHomeCartBadge);
        appBarHome = view.findViewById(R.id.appBarHome);
        layoutCategories = view.findViewById(R.id.layoutHomeCategories);
        swipeRefresh = view.findViewById(R.id.swipeRefreshHome);
        rvProducts = view.findViewById(R.id.rvProducts);
        progressHome = view.findViewById(R.id.progressHome);
        progressLoadMore = view.findViewById(R.id.progressLoadMoreHome);
        layoutHomeEmpty = view.findViewById(R.id.layoutHomeEmpty);
        tvHomeEmptyTitle = view.findViewById(R.id.tvHomeEmptyTitle);
        tvHomeEmpty = view.findViewById(R.id.tvHomeEmpty);
        btnHomeRetry = view.findViewById(R.id.btnHomeRetry);

        tokenManager = new TokenManager(requireContext());
        apiService = ApiClient.getClient(tokenManager).create(ApiService.class);

        layoutManager = new GridLayoutManager(requireContext(), 2);
        rvProducts.setLayoutManager(layoutManager);

        adapter = new ProductAdapter(productList);
        adapter.setOnFavoriteToggleListener(this::toggleFavoriteFromCard);
        rvProducts.setAdapter(adapter);

        view.findViewById(R.id.btnHomeCart).setOnClickListener(v -> openCart());
        view.findViewById(R.id.btnHomeProfile).setOnClickListener(v -> openProfile());
        view.findViewById(R.id.cardHomeSearch).setOnClickListener(v -> openCatalog(null, null));
        view.findViewById(R.id.bannerHomeCatalog).setOnClickListener(v -> openCatalog(null, null));
        view.findViewById(R.id.tvHomeSeeAllCategories).setOnClickListener(v -> openCatalog(null, null));
        view.findViewById(R.id.tvHomeSeeAll).setOnClickListener(v -> openCatalog(null, null));
        if (btnHomeRetry != null) {
            btnHomeRetry.setOnClickListener(v -> {
                syncFavorites();
                refreshProducts();
            });
        }

        if (appBarHome != null) {
            appBarOffsetListener = (appBarLayout, verticalOffset) -> {
                if (swipeRefresh != null) {
                    swipeRefresh.setEnabled(verticalOffset == 0);
                }
            };
            appBarHome.addOnOffsetChangedListener(appBarOffsetListener);
        }

        setupCategoryChips();
        updateGreetingUi();
        if (tokenManager.getUserName().trim().isEmpty()) {
            fetchGreetingProfile();
        }

        swipeRefresh.setColorSchemeResources(R.color.primary_navy);
        swipeRefresh.setOnRefreshListener(() -> {
            syncFavorites();
            refreshProducts();
        });

        rvProducts.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                super.onScrolled(recyclerView, dx, dy);
                if (dy <= 0 || isLoading || !hasMorePages || layoutManager == null) return;

                int totalItems = layoutManager.getItemCount();
                int lastVisible = layoutManager.findLastVisibleItemPosition();
                if (totalItems > 0 && lastVisible >= totalItems - LOAD_MORE_THRESHOLD) {
                    loadProducts(currentPage + 1, false);
                }
            }
        });

        refreshProducts();
        return view;
    }

    @Override
    public void onResume() {
        super.onResume();
        InsetsHelper.setDarkStatusBarIcons(getActivity(), false);
        updateGreetingUi();
        syncFavorites();
        refreshCartBadge();
    }

    private void openCart() {
        if (!isAdded()) return;
        startActivity(new Intent(requireContext(), CartActivity.class));
    }

    private void refreshCartBadge() {
        if (cartBadgeCall != null) {
            cartBadgeCall.cancel();
        }
        cartBadgeCall = CartBadgeHelper.refreshBadge(
                apiService,
                tokenManager,
                tvCartBadge,
                () -> isAdded() && getView() != null
        );
    }

    private void openCatalog(String search, String category) {
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).openCatalog(search, category);
        }
    }

    private void openProfile() {
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).openProfile();
        }
    }

    private void setupCategoryChips() {
        if (layoutCategories == null) return;
        layoutCategories.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        String[] categories = getResources().getStringArray(R.array.product_categories);
        for (String cat : categories) {
            if ("Semua Kategori".equalsIgnoreCase(cat)) continue;
            View item = inflater.inflate(R.layout.item_home_category, layoutCategories, false);
            ImageView icon = item.findViewById(R.id.imgCategoryIcon);
            TextView label = item.findViewById(R.id.tvCategoryLabel);
            icon.setImageResource(resolveCategoryIcon(cat));
            label.setText(cat);
            item.setOnClickListener(v -> openCatalog(null, cat));
            layoutCategories.addView(item);
        }
    }

    private int resolveCategoryIcon(String category) {
        if (category == null) return R.drawable.ic_cat_smartphone;
        switch (category.trim().toLowerCase()) {
            case "laptop":
                return R.drawable.ic_cat_laptop;
            case "tablet":
                return R.drawable.ic_cat_tablet;
            case "smartwatch":
                return R.drawable.ic_cat_smartwatch;
            case "headphone":
                return R.drawable.ic_cat_headphone;
            case "earbuds":
                return R.drawable.ic_cat_earbuds;
            case "aksesoris":
                return R.drawable.ic_cat_accessories;
            case "smartphone":
            default:
                return R.drawable.ic_cat_smartphone;
        }
    }

    private void updateGreetingUi() {
        if (tvGreeting == null || tokenManager == null) return;
        String name = tokenManager.getUserName().trim();
        if (!name.isEmpty()) {
            tvGreeting.setText("Halo, " + name);
        } else {
            tvGreeting.setText(R.string.home_greeting_default);
        }
    }

    private void fetchGreetingProfile() {
        if (!isAdded() || apiService == null || !tokenManager.isLoggedIn()) return;
        if (profileCall != null) profileCall.cancel();
        profileCall = apiService.getProfile();
        profileCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (!isAdded() || getView() == null || call.isCanceled()) return;
                if (response.isSuccessful() && response.body() != null) {
                    try {
                        Map<String, Object> map = ApiUtils.readJson(response.body());
                        if (map != null && map.get("data") instanceof Map) {
                            Map<String, Object> user = (Map<String, Object>) map.get("data");
                            tokenManager.saveUserSession(
                                    ApiUtils.getInt(user, "id"),
                                    ApiUtils.getString(user, "name", ""),
                                    ApiUtils.getString(user, "email", ""),
                                    ApiUtils.getString(user, "role", "user")
                            );
                            updateGreetingUi();
                        }
                    } catch (Exception ignored) {
                    }
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                // Diamkan: fallback greeting default tetap tampil
            }
        });
    }

    private void syncFavorites() {
        if (!isAdded() || apiService == null || !tokenManager.isLoggedIn()) return;
        if (favoriteSyncCall != null) favoriteSyncCall.cancel();
        favoriteSyncCall = apiService.getFavorites(1, 100);
        favoriteSyncCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (!isAdded() || getView() == null || call.isCanceled()) return;
                if (response.isSuccessful() && response.body() != null) {
                    try {
                        Map<String, Object> map = ApiUtils.readJson(response.body());
                        favoriteMap.clear();
                        if (map != null && map.get("data") instanceof List) {
                            List<?> items = (List<?>) map.get("data");
                            for (Object obj : items) {
                                if (!(obj instanceof Map)) continue;
                                Map<String, Object> fav = (Map<String, Object>) obj;
                                int favId = ApiUtils.getInt(fav, "id");
                                int prodId = ApiUtils.getInt(fav, "product_id");
                                if (prodId <= 0 && fav.get("product") instanceof Map) {
                                    prodId = ApiUtils.getInt((Map<String, Object>) fav.get("product"), "id");
                                }
                                if (favId > 0 && prodId > 0) {
                                    favoriteMap.put(prodId, favId);
                                }
                            }
                        }
                        if (adapter != null) {
                            adapter.updateFavoriteMap(favoriteMap);
                        }
                    } catch (Exception ignored) {
                    }
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                // Abaikan: produk tetap tampil normal
            }
        });
    }

    private void toggleFavoriteFromCard(int productId, int currentFavoriteId) {
        if (!isAdded() || apiService == null || productId <= 0) return;
        if (!pendingFavoriteToggles.add(productId)) return;

        if (currentFavoriteId > 0) {
            apiService.removeFavorite(currentFavoriteId).enqueue(new Callback<ResponseBody>() {
                @Override
                public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                    pendingFavoriteToggles.remove(productId);
                    if (!isAdded() || getView() == null || call.isCanceled()) return;
                    if (response.code() == 401) return;
                    if (response.isSuccessful() || response.code() == 404) {
                        favoriteMap.remove(productId);
                        if (adapter != null) adapter.setProductFavorite(productId, 0);
                        toast("Dihapus dari Favorit");
                    } else {
                        toast("Gagal menghapus favorit");
                    }
                }

                @Override
                public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                    pendingFavoriteToggles.remove(productId);
                    if (!isAdded() || getView() == null) return;
                    toast("Koneksi gagal");
                }
            });
        } else {
            Map<String, Object> body = new HashMap<>();
            body.put("product_id", productId);
            apiService.addFavorite(body).enqueue(new Callback<ResponseBody>() {
                @Override
                public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                    pendingFavoriteToggles.remove(productId);
                    if (!isAdded() || getView() == null || call.isCanceled()) return;
                    if (response.code() == 401) return;
                    if (response.isSuccessful()) {
                        int newFavId = 0;
                        if (response.body() != null) {
                            try {
                                Map<String, Object> map = ApiUtils.readJson(response.body());
                                if (map != null && map.get("data") instanceof Map) {
                                    newFavId = ApiUtils.getInt((Map<String, Object>) map.get("data"), "id");
                                }
                            } catch (Exception ignored) {
                            }
                        }
                        if (newFavId > 0) {
                            favoriteMap.put(productId, newFavId);
                            if (adapter != null) adapter.setProductFavorite(productId, newFavId);
                        } else {
                            syncFavorites();
                        }
                        toast("Ditambahkan ke Favorit");
                    } else if (response.code() == 409) {
                        syncFavorites();
                        toast("Produk sudah ada di Favorit");
                    } else {
                        toast("Gagal menambahkan favorit");
                    }
                }

                @Override
                public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                    pendingFavoriteToggles.remove(productId);
                    if (!isAdded() || getView() == null) return;
                    toast("Koneksi gagal");
                }
            });
        }
    }

    private void refreshProducts() {
        currentPage = 0;
        hasMorePages = true;
        loadProducts(1, swipeRefresh != null && swipeRefresh.isRefreshing());
    }

    private void loadProducts(final int requestedPage, final boolean fromPullToRefresh) {
        if (!isAdded() || apiService == null) return;
        if (isLoading && requestedPage > 1) return;

        if (loadCall != null) {
            loadCall.cancel();
        }

        isLoading = true;
        if (requestedPage == 1) {
            if (progressLoadMore != null) progressLoadMore.setVisibility(View.GONE);
            if (productList.isEmpty() && !fromPullToRefresh) {
                showState(UiState.LOADING, null, null);
            } else {
                dismissSnackbar();
            }
        } else {
            if (progressHome != null) progressHome.setVisibility(View.GONE);
            if (progressLoadMore != null) progressLoadMore.setVisibility(View.VISIBLE);
        }

        loadCall = apiService.getProducts(requestedPage, PAGE_LIMIT);
        loadCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (!isAdded() || getView() == null || call.isCanceled()) return;
                isLoading = false;
                stopLoadingIndicators();

                if (response.code() == 401) return;

                if (response.isSuccessful() && response.body() != null) {
                    try {
                        Map<String, Object> responseMap = ApiUtils.readJson(response.body());
                        if (BuildConfig.DEBUG) {
                            Log.d(TAG, "Loaded products page=" + requestedPage);
                        }

                        if (responseMap != null && responseMap.get("data") instanceof List) {
                            List<Map<String, Object>> data =
                                    (List<Map<String, Object>>) responseMap.get("data");

                            int responsePage = requestedPage;
                            if (responseMap.get("meta") instanceof Map) {
                                Map<String, Object> meta = (Map<String, Object>) responseMap.get("meta");
                                int metaPage = ApiUtils.getInt(meta, "page");
                                int metaTotalPages = ApiUtils.getInt(meta, "total_pages");
                                if (metaPage > 0) responsePage = metaPage;
                                hasMorePages = responsePage < Math.max(0, metaTotalPages);
                            } else {
                                hasMorePages = data.size() >= PAGE_LIMIT;
                            }

                            currentPage = responsePage;

                            if (requestedPage == 1) {
                                productList.clear();
                                loadedProductIds.clear();
                                for (Map<String, Object> item : data) {
                                    int id = ApiUtils.getInt(item, "id");
                                    if (id <= 0 || loadedProductIds.add(id)) {
                                        productList.add(item);
                                    }
                                }
                                adapter.notifyDataSetChanged();
                            } else {
                                int startPos = productList.size();
                                int addedCount = 0;
                                for (Map<String, Object> item : data) {
                                    int id = ApiUtils.getInt(item, "id");
                                    if (id <= 0 || loadedProductIds.add(id)) {
                                        productList.add(item);
                                        addedCount++;
                                    }
                                }
                                if (addedCount > 0) {
                                    adapter.notifyItemRangeInserted(startPos, addedCount);
                                } else {
                                    hasMorePages = false;
                                }
                            }

                            if (productList.isEmpty()) {
                                showState(UiState.EMPTY, "Belum Ada Produk", "Belum ada produk tersedia saat ini.");
                            } else {
                                showState(UiState.CONTENT, null, null);
                            }
                        } else {
                            handleLoadError(requestedPage, "Gagal Memuat Data",
                                    "Format data produk tidak dikenali.", "Gagal memuat data");
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Parsing error: " + e.getMessage());
                        handleLoadError(requestedPage, "Gagal Membaca Data",
                                "Terjadi kendala saat memproses daftar produk.", "Gagal membaca data");
                    }
                } else {
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(error, "Gagal memuat produk (HTTP " + response.code() + ")");
                    handleLoadError(requestedPage, "Gagal Memuat Produk", msg, msg);
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (!isAdded() || getView() == null || call.isCanceled()) return;
                isLoading = false;
                stopLoadingIndicators();
                handleLoadError(requestedPage, "Koneksi Gagal",
                        "Periksa jaringan Anda lalu coba muat ulang.", "Koneksi gagal");
            }
        });
    }

    private void stopLoadingIndicators() {
        if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
        if (progressHome != null) progressHome.setVisibility(View.GONE);
        if (progressLoadMore != null) progressLoadMore.setVisibility(View.GONE);
    }

    private void showState(UiState state, @Nullable String title, @Nullable String message) {
        if (!isAdded() || getView() == null) return;

        if (state != UiState.LOADING && swipeRefresh != null && swipeRefresh.isRefreshing()) {
            swipeRefresh.setRefreshing(false);
        }
        if (state == UiState.CONTENT || state == UiState.EMPTY || state == UiState.LOADING) {
            dismissSnackbar();
        }

        if (progressHome != null) {
            progressHome.setVisibility(state == UiState.LOADING ? View.VISIBLE : View.GONE);
        }
        if (rvProducts != null) {
            rvProducts.setVisibility(state == UiState.CONTENT ? View.VISIBLE : View.INVISIBLE);
        }
        if (layoutHomeEmpty != null) {
            boolean showOverlay = (state == UiState.EMPTY || state == UiState.ERROR);
            layoutHomeEmpty.setVisibility(showOverlay ? View.VISIBLE : View.GONE);
            if (showOverlay) {
                if (tvHomeEmptyTitle != null && title != null) tvHomeEmptyTitle.setText(title);
                if (tvHomeEmpty != null && message != null) tvHomeEmpty.setText(message);
                if (btnHomeRetry != null) {
                    btnHomeRetry.setVisibility(state == UiState.ERROR ? View.VISIBLE : View.GONE);
                }
            }
        }
    }

    private void handleLoadError(int failedPage, String title, String detailMessage, String snackbarMessage) {
        if (!isAdded() || getView() == null) return;
        if (productList.isEmpty()) {
            showState(UiState.ERROR, title, detailMessage);
        } else {
            showState(UiState.CONTENT, null, null);
            showErrorSnackbar(snackbarMessage, () -> {
                if (failedPage <= 1) {
                    syncFavorites();
                    refreshProducts();
                } else {
                    loadProducts(failedPage, false);
                }
            });
        }
    }

    private void showErrorSnackbar(String message, Runnable retryAction) {
        View root = getView();
        if (!isAdded() || root == null) return;
        dismissSnackbar();
        activeSnackbar = Snackbar.make(root, message, Snackbar.LENGTH_LONG)
                .setAction("Coba Lagi", v -> retryAction.run());
        activeSnackbar.show();
    }

    private void dismissSnackbar() {
        if (activeSnackbar != null) {
            activeSnackbar.dismiss();
            activeSnackbar = null;
        }
    }

    private void toast(String message) {
        Context context = getContext();
        if (context != null) {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (loadCall != null) {
            loadCall.cancel();
            loadCall = null;
        }
        if (favoriteSyncCall != null) {
            favoriteSyncCall.cancel();
            favoriteSyncCall = null;
        }
        if (profileCall != null) {
            profileCall.cancel();
            profileCall = null;
        }
        if (cartBadgeCall != null) {
            cartBadgeCall.cancel();
            cartBadgeCall = null;
        }
        isLoading = false;
        if (appBarHome != null && appBarOffsetListener != null) {
            appBarHome.removeOnOffsetChangedListener(appBarOffsetListener);
            appBarOffsetListener = null;
        }
        if (rvProducts != null) {
            rvProducts.clearOnScrollListeners();
        }
        dismissSnackbar();
        tvGreeting = null;
        tvCartBadge = null;
        appBarHome = null;
        layoutCategories = null;
        swipeRefresh = null;
        rvProducts = null;
        progressHome = null;
        progressLoadMore = null;
        layoutHomeEmpty = null;
        tvHomeEmptyTitle = null;
        tvHomeEmpty = null;
        btnHomeRetry = null;
        layoutManager = null;
    }
}
