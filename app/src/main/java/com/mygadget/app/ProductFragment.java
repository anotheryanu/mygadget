package com.mygadget.app;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputEditText;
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
 * Tab "Katalog": pencarian nama/brand (debounce 400ms) + filter kategori chips +
 * sinkronisasi ikon favorit pada kartu produk.
 * Endpoint: GET api/products?search=...&category=...&limit=100
 */
public class ProductFragment extends Fragment {

    private static final String TAG = "KATALOG";
    private static final String ARG_SEARCH = "arg_search";
    private static final String ARG_CATEGORY = "arg_category";
    private static final long DEBOUNCE_MS = 400;
    private static final int LIMIT = 100;
    private static final String CATEGORY_ALL = "Semua Kategori";

    private enum UiState { LOADING, CONTENT, EMPTY, ERROR }

    private SwipeRefreshLayout swipeRefresh;
    private RecyclerView rvCatalog;
    private TextInputEditText etSearch;
    private ChipGroup chipGroupCategories;
    private ProgressBar progressBar;
    private View layoutEmpty;
    private TextView tvEmptyTitle, tvEmpty, tvResultCount, tvCartBadge;
    private View btnRetry;
    private Snackbar activeSnackbar;

    private ProductAdapter adapter;
    private final List<Map<String, Object>> productList = new ArrayList<>();
    private final Map<Integer, Integer> favoriteMap = new HashMap<>();
    private final Set<Integer> pendingFavoriteToggles = new HashSet<>();

    private TokenManager tokenManager;
    private ApiService apiService;
    private Call<ResponseBody> currentCall;
    private Call<ResponseBody> favoriteSyncCall;
    private Call<ResponseBody> cartBadgeCall;

    private Handler searchHandler;
    private Runnable searchRunnable;

    /** "" berarti tanpa filter kategori. */
    private String selectedCategory = "";

    public static ProductFragment newInstance(@Nullable String search, @Nullable String category) {
        ProductFragment fragment = new ProductFragment();
        Bundle args = new Bundle();
        if (search != null) args.putString(ARG_SEARCH, search);
        if (category != null) args.putString(ARG_CATEGORY, category);
        fragment.setArguments(args);
        return fragment;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_product, container, false);
        InsetsHelper.applyTopStatusBarInset(view.findViewById(R.id.headerCatalog));

        swipeRefresh = view.findViewById(R.id.swipeRefreshCatalog);
        rvCatalog = view.findViewById(R.id.rvCatalog);
        etSearch = view.findViewById(R.id.etSearch);
        chipGroupCategories = view.findViewById(R.id.chipGroupCatalogCategories);
        progressBar = view.findViewById(R.id.progressBar);
        layoutEmpty = view.findViewById(R.id.layoutCatalogEmpty);
        tvEmptyTitle = view.findViewById(R.id.tvCatalogEmptyTitle);
        tvEmpty = view.findViewById(R.id.tvEmpty);
        tvResultCount = view.findViewById(R.id.tvResultCount);
        tvCartBadge = view.findViewById(R.id.tvCatalogCartBadge);
        btnRetry = view.findViewById(R.id.btnCatalogRetry);
        View btnCart = view.findViewById(R.id.btnCatalogCart);
        if (btnCart != null) {
            btnCart.setOnClickListener(v -> openCart());
        }
        if (btnRetry != null) {
            btnRetry.setOnClickListener(v -> {
                syncFavorites();
                loadProducts();
            });
        }

        rvCatalog.setLayoutManager(new GridLayoutManager(requireContext(), 2));
        rvCatalog.setHasFixedSize(true);
        adapter = new ProductAdapter(productList);
        adapter.setOnFavoriteToggleListener(this::toggleFavoriteFromCard);
        rvCatalog.setAdapter(adapter);

        tokenManager = new TokenManager(requireContext());
        apiService = ApiClient.getClient(tokenManager).create(ApiService.class);

        searchHandler = new Handler(Looper.getMainLooper());
        searchRunnable = this::loadProducts;

        String initialSearch = getArguments() != null ? getArguments().getString(ARG_SEARCH, "") : "";
        String initialCategory = getArguments() != null ? getArguments().getString(ARG_CATEGORY, "") : "";
        if (initialCategory != null && !initialCategory.trim().isEmpty()
                && !CATEGORY_ALL.equalsIgnoreCase(initialCategory.trim())) {
            selectedCategory = initialCategory.trim();
        }
        if (initialSearch != null && !initialSearch.trim().isEmpty()) {
            etSearch.setText(initialSearch.trim());
        }

        swipeRefresh.setColorSchemeResources(R.color.primary_navy);
        swipeRefresh.setOnRefreshListener(() -> {
            syncFavorites();
            loadProducts();
        });

        setupSearch();
        setupCategoryChips();

        loadProducts();
        return view;
    }

    @Override
    public void onResume() {
        super.onResume();
        InsetsHelper.setDarkStatusBarIcons(getActivity(), true);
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

    private void setupSearch() {
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) { }

            @Override
            public void afterTextChanged(Editable s) {
                if (searchHandler != null) {
                    searchHandler.removeCallbacks(searchRunnable);
                    searchHandler.postDelayed(searchRunnable, DEBOUNCE_MS);
                }
            }
        });

        etSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                if (searchHandler != null) searchHandler.removeCallbacks(searchRunnable);
                hideKeyboard();
                loadProducts();
                return true;
            }
            return false;
        });
    }

    private void setupCategoryChips() {
        chipGroupCategories.removeAllViews();
        String[] categories = getResources().getStringArray(R.array.product_categories);
        int checkedChipId = View.NO_ID;

        for (String cat : categories) {
            Chip chip = new Chip(requireContext(), null, com.google.android.material.R.attr.chipStyle);
            int id = View.generateViewId();
            chip.setId(id);
            chip.setText(CATEGORY_ALL.equalsIgnoreCase(cat) ? "Semua" : cat);
            chip.setTag(cat);
            chip.setCheckable(true);
            chip.setCheckedIconVisible(false);
            chip.setChipBackgroundColorResource(R.color.chip_category_bg);
            chip.setTextColor(requireContext().getColorStateList(R.color.chip_category_text));
            chip.setChipStrokeWidth(0f);
            chip.setChipCornerRadius(20f * getResources().getDisplayMetrics().density);
            chip.setEnsureMinTouchTargetSize(false);

            boolean isMatch = selectedCategory.isEmpty()
                    ? CATEGORY_ALL.equalsIgnoreCase(cat)
                    : selectedCategory.equalsIgnoreCase(cat);
            if (isMatch) {
                checkedChipId = id;
            }
            chipGroupCategories.addView(chip);
        }

        if (checkedChipId != View.NO_ID) {
            chipGroupCategories.check(checkedChipId);
        }

        chipGroupCategories.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.isEmpty()) return;
            Chip checked = group.findViewById(checkedIds.get(0));
            if (checked != null && checked.getTag() instanceof String) {
                String picked = (String) checked.getTag();
                selectedCategory = CATEGORY_ALL.equalsIgnoreCase(picked) ? "" : picked;
                hideKeyboard();
                loadProducts();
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
                        if (adapter != null) adapter.updateFavoriteMap(favoriteMap);
                    } catch (Exception ignored) {
                    }
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) { }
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

    private void hideKeyboard() {
        View view = getView();
        if (view == null) return;
        InputMethodManager imm = (InputMethodManager) requireContext()
                .getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
    }

    private void showState(UiState state, @Nullable String title, @Nullable String message) {
        if (!isAdded() || getView() == null) return;

        if (state != UiState.LOADING && swipeRefresh != null && swipeRefresh.isRefreshing()) {
            swipeRefresh.setRefreshing(false);
        }
        if (state == UiState.CONTENT || state == UiState.EMPTY || state == UiState.LOADING) {
            dismissSnackbar();
        }

        if (progressBar != null) {
            progressBar.setVisibility(state == UiState.LOADING ? View.VISIBLE : View.GONE);
        }
        if (rvCatalog != null) {
            rvCatalog.setVisibility(state == UiState.CONTENT ? View.VISIBLE : View.INVISIBLE);
        }
        if (layoutEmpty != null) {
            boolean showOverlay = (state == UiState.EMPTY || state == UiState.ERROR);
            layoutEmpty.setVisibility(showOverlay ? View.VISIBLE : View.GONE);
            if (showOverlay) {
                if (tvEmptyTitle != null && title != null) tvEmptyTitle.setText(title);
                if (tvEmpty != null && message != null) tvEmpty.setText(message);
                if (btnRetry != null) {
                    btnRetry.setVisibility(state == UiState.ERROR ? View.VISIBLE : View.GONE);
                }
            }
        }
    }

    private void handleLoadError(String title, String detailMessage, String snackbarMessage) {
        if (!isAdded() || getView() == null) return;
        if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
        if (productList.isEmpty()) {
            showState(UiState.ERROR, title, detailMessage);
        } else {
            showState(UiState.CONTENT, null, null);
            showErrorSnackbar(snackbarMessage);
        }
    }

    private void showErrorSnackbar(String message) {
        View root = getView();
        if (!isAdded() || root == null) return;
        dismissSnackbar();
        activeSnackbar = Snackbar.make(root, message, Snackbar.LENGTH_LONG)
                .setAction("Coba Lagi", v -> {
                    syncFavorites();
                    loadProducts();
                });
        activeSnackbar.show();
    }

    private void dismissSnackbar() {
        if (activeSnackbar != null) {
            activeSnackbar.dismiss();
            activeSnackbar = null;
        }
    }

    private void loadProducts() {
        if (!isAdded() || apiService == null) return;

        String keyword = etSearch.getText() != null ? etSearch.getText().toString().trim() : "";
        String searchParam = keyword.isEmpty() ? null : keyword;
        String categoryParam = selectedCategory.isEmpty() ? null : selectedCategory;

        if (currentCall != null) currentCall.cancel();

        if (productList.isEmpty()) {
            boolean pullRefreshing = swipeRefresh != null && swipeRefresh.isRefreshing();
            if (!pullRefreshing) {
                showState(UiState.LOADING, null, null);
            }
        } else {
            dismissSnackbar();
            if (swipeRefresh != null && !swipeRefresh.isRefreshing()) {
                swipeRefresh.setRefreshing(true);
            }
        }

        currentCall = apiService.getProducts(searchParam, categoryParam, LIMIT);
        currentCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call,
                                   @NonNull Response<ResponseBody> response) {
                if (!isAdded() || getView() == null || call.isCanceled()) return;
                if (swipeRefresh != null) swipeRefresh.setRefreshing(false);

                if (response.code() == 401) return;

                if (!response.isSuccessful() || response.body() == null) {
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(error, "Gagal memuat produk (HTTP " + response.code() + ")");
                    handleLoadError("Gagal Memuat Produk", msg, msg);
                    return;
                }

                try {
                    Map<String, Object> responseMap = ApiUtils.readJson(response.body());
                    if (BuildConfig.DEBUG) {
                        Log.d(TAG, "Loaded catalog items");
                    }

                    if (responseMap == null || !(responseMap.get("data") instanceof List)) {
                        handleLoadError("Gagal Memuat Data", "Format data tidak dikenali.", "Gagal memuat data");
                        return;
                    }

                    List<Map<String, Object>> data =
                            (List<Map<String, Object>>) responseMap.get("data");

                    productList.clear();
                    productList.addAll(data);
                    adapter.notifyDataSetChanged();
                    rvCatalog.scrollToPosition(0);

                    if (tvResultCount != null) {
                        tvResultCount.setText(productList.size() + " produk ditemukan");
                        tvResultCount.setVisibility(View.VISIBLE);
                    }
                    if (productList.isEmpty()) {
                        showState(UiState.EMPTY, "Produk Tidak Ditemukan", "Coba kata kunci atau kategori lain.");
                    } else {
                        showState(UiState.CONTENT, null, null);
                    }

                } catch (Exception e) {
                    Log.e(TAG, "Parsing error: " + e.getMessage());
                    handleLoadError("Gagal Membaca Data", "Terjadi kendala saat memproses produk.", "Gagal membaca data");
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (!isAdded() || getView() == null || call.isCanceled()) return;
                handleLoadError("Koneksi Gagal", "Periksa jaringan Anda lalu coba muat ulang.", "Koneksi gagal");
            }
        });
    }

    private void toast(String msg) {
        Context context = getContext();
        if (context != null) {
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();

        if (searchHandler != null && searchRunnable != null) {
            searchHandler.removeCallbacks(searchRunnable);
        }
        if (currentCall != null) {
            currentCall.cancel();
            currentCall = null;
        }
        if (favoriteSyncCall != null) {
            favoriteSyncCall.cancel();
            favoriteSyncCall = null;
        }
        if (cartBadgeCall != null) {
            cartBadgeCall.cancel();
            cartBadgeCall = null;
        }

        dismissSnackbar();
        swipeRefresh = null;
        rvCatalog = null;
        etSearch = null;
        chipGroupCategories = null;
        progressBar = null;
        layoutEmpty = null;
        tvEmptyTitle = null;
        tvEmpty = null;
        tvResultCount = null;
        tvCartBadge = null;
        btnRetry = null;
    }
}
