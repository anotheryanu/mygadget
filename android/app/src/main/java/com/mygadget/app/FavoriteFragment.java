package com.mygadget.app;

import android.content.Context;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.snackbar.Snackbar;
import com.mygadget.app.adapters.ProductAdapter;
import com.mygadget.app.api.ApiClient;
import com.mygadget.app.api.ApiService;
import com.mygadget.app.utils.ApiUtils;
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
 * Daftar favorit horizontal 1 kolom dengan pagination (GET api/favorites?page=...&limit=...)
 * + hapus per item lewat ikon hati memakai id baris tabel favorites: DELETE api/favorites/{id}.
 */
public class FavoriteFragment extends Fragment {

    private static final String TAG = "FAVORIT";
    private static final int PAGE_LIMIT = 20;
    private static final int LOAD_MORE_THRESHOLD = 4;

    private enum UiState { LOADING, CONTENT, EMPTY, ERROR }

    private SwipeRefreshLayout swipeRefresh;
    private RecyclerView rvFavorites;
    private ProgressBar progressBar;
    private ProgressBar progressLoadMore;
    private View layoutEmpty;
    private TextView tvEmptyTitle;
    private TextView tvEmpty;
    private View btnExplore;
    private View btnRetry;
    private Snackbar activeSnackbar;

    private LinearLayoutManager layoutManager;
    private ProductAdapter adapter;
    private final List<Map<String, Object>> favoriteList = new ArrayList<>();
    private final Set<Integer> loadedFavoriteIds = new HashSet<>();

    private ApiService apiService;
    private Call<ResponseBody> loadCall;

    /** Request DELETE yang masih berjalan, supaya 1 favorit tidak dihapus dua kali. */
    private final Set<Integer> pendingDeletes = new HashSet<>();

    private int currentPage = 0;
    private int totalPages = 1;
    private boolean isLoading = false;
    private boolean hasMorePages = true;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_favorite, container, false);
        InsetsHelper.applyTopStatusBarInset(view.findViewById(R.id.headerFavorite));

        swipeRefresh = view.findViewById(R.id.swipeRefreshFavorites);
        rvFavorites = view.findViewById(R.id.rvFavorites);
        progressBar = view.findViewById(R.id.progressBar);
        progressLoadMore = view.findViewById(R.id.progressLoadMoreFavorites);
        layoutEmpty = view.findViewById(R.id.layoutFavoriteEmpty);
        tvEmptyTitle = view.findViewById(R.id.tvFavoriteEmptyTitle);
        tvEmpty = view.findViewById(R.id.tvEmpty);
        btnExplore = view.findViewById(R.id.btnExploreCatalog);
        btnRetry = view.findViewById(R.id.btnFavoriteRetry);

        if (btnExplore != null) {
            btnExplore.setOnClickListener(v -> {
                if (getActivity() instanceof MainActivity) {
                    ((MainActivity) getActivity()).openCatalog(null, null);
                }
            });
        }
        if (btnRetry != null) {
            btnRetry.setOnClickListener(v -> refreshFavorites());
        }

        layoutManager = new LinearLayoutManager(requireContext());
        rvFavorites.setLayoutManager(layoutManager);
        adapter = new ProductAdapter(
                favoriteList,
                this::confirmDelete,
                R.layout.item_favorite_product
        );
        rvFavorites.setAdapter(adapter);

        TokenManager tokenManager = new TokenManager(requireContext());
        apiService = ApiClient.getClient(tokenManager).create(ApiService.class);

        swipeRefresh.setColorSchemeResources(R.color.primary_navy);
        swipeRefresh.setOnRefreshListener(this::refreshFavorites);

        rvFavorites.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                super.onScrolled(recyclerView, dx, dy);
                if (dy <= 0 || isLoading || !hasMorePages || layoutManager == null) return;

                int totalItems = layoutManager.getItemCount();
                int lastVisible = layoutManager.findLastVisibleItemPosition();
                if (totalItems > 0 && lastVisible >= totalItems - LOAD_MORE_THRESHOLD) {
                    loadFavorites(currentPage + 1, false);
                }
            }
        });

        // Pemuatan data dilakukan di onResume(), bukan di sini, supaya tidak dobel
        return view;
    }

    @Override
    public void onResume() {
        super.onResume();
        InsetsHelper.setDarkStatusBarIcons(getActivity(), true);
        // Refresh dari halaman 1 tiap kali tab Favorit terlihat (mis. setelah toggle favorit di DetailProductActivity)
        refreshFavorites();
    }

    // ------------------------------------------------------------- hapus

    /** Dialog konfirmasi hapus saat ikon hati ditekan. */
    private void confirmDelete(int favoriteId) {
        if (!isAdded() || getContext() == null) return;

        new AlertDialog.Builder(requireContext())
                .setTitle("Hapus dari Favorit")
                .setMessage("Yakin ingin menghapus produk ini dari favorit?")
                .setNegativeButton("Batal", null)
                .setPositiveButton("Hapus", (dialog, which) -> deleteFavorite(favoriteId))
                .show();
    }

    private void deleteFavorite(final int favoriteId) {
        if (!isAdded() || apiService == null) return;
        if (!pendingDeletes.add(favoriteId)) return;   // sudah ada request berjalan

        Call<ResponseBody> call = apiService.removeFavorite(favoriteId);
        call.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call,
                                   @NonNull Response<ResponseBody> response) {
                pendingDeletes.remove(favoriteId);
                if (!isAdded() || getView() == null || call.isCanceled()) return;
                if (response.code() == 401) return; // Ditangani secara global oleh ApiClient

                String message = null;
                boolean serverSaidOk = false;

                try {
                    if (response.body() != null) {
                        Map<String, Object> parsed = ApiUtils.readJson(response.body());
                        if (BuildConfig.DEBUG) {
                            Log.d(TAG, "DELETE favorite id=" + favoriteId + " code=" + response.code());
                        }
                        if (parsed != null) {
                            if (Boolean.TRUE.equals(parsed.get("status"))) serverSaidOk = true;
                            if (parsed.get("message") != null) message = parsed.get("message").toString();
                        }
                    }
                } catch (Exception e) {
                    Log.e(TAG, "Parsing DELETE response gagal: " + e.getMessage());
                }

                if (response.isSuccessful() || serverSaidOk) {
                    removeLocally(favoriteId);
                    toast("Berhasil dihapus dari favorit");
                } else if (response.code() == 404) {
                    // Sudah tidak ada di server -> samakan state lokal
                    removeLocally(favoriteId);
                    toast("Favorit sudah tidak ada");
                } else {
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    toast(message != null
                            ? message
                            : ApiUtils.errorMessage(error, "Gagal menghapus favorit (" + response.code() + ")"));
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                pendingDeletes.remove(favoriteId);
                if (!isAdded() || getView() == null) return;
                if (call.isCanceled()) return;

                Log.e(TAG, "DELETE gagal: " + t.getMessage());
                toast("Koneksi gagal, favorit belum terhapus");
            }
        });
    }

    private void removeLocally(int favoriteId) {
        if (adapter == null) return;
        int removed = adapter.removeByFavoriteId(favoriteId);
        loadedFavoriteIds.remove(favoriteId);
        if (removed < 0) return;   // sudah tidak ada di list
        updateEmptyState();

        // Jika seluruh item halaman saat ini habis tetapi masih ada halaman berikutnya, muat ulang dari page 1
        if (favoriteList.isEmpty() && hasMorePages && !isLoading) {
            refreshFavorites();
        }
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
        if (rvFavorites != null) {
            rvFavorites.setVisibility(state == UiState.CONTENT ? View.VISIBLE : View.INVISIBLE);
        }
        if (layoutEmpty != null) {
            boolean showOverlay = (state == UiState.EMPTY || state == UiState.ERROR);
            layoutEmpty.setVisibility(showOverlay ? View.VISIBLE : View.GONE);
            if (showOverlay) {
                if (tvEmptyTitle != null && title != null) tvEmptyTitle.setText(title);
                if (tvEmpty != null && message != null) tvEmpty.setText(message);
                if (btnExplore != null) {
                    btnExplore.setVisibility(state == UiState.EMPTY ? View.VISIBLE : View.GONE);
                }
                if (btnRetry != null) {
                    btnRetry.setVisibility(state == UiState.ERROR ? View.VISIBLE : View.GONE);
                }
            }
        }
    }

    private void updateEmptyState() {
        if (favoriteList.isEmpty()) {
            showState(UiState.EMPTY, "Belum Ada Favorit", getString(R.string.favorite_empty));
        } else {
            showState(UiState.CONTENT, null, null);
        }
    }

    private void handleLoadError(int failedPage, String title, String detailMessage, String snackbarMessage) {
        if (!isAdded() || getView() == null) return;
        if (favoriteList.isEmpty()) {
            showState(UiState.ERROR, title, detailMessage);
        } else {
            showState(UiState.CONTENT, null, null);
            showErrorSnackbar(snackbarMessage, () -> {
                if (failedPage <= 1) {
                    refreshFavorites();
                } else {
                    loadFavorites(failedPage, false);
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

    private void stopLoadingIndicators() {
        if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
        if (progressBar != null) progressBar.setVisibility(View.GONE);
        if (progressLoadMore != null) progressLoadMore.setVisibility(View.GONE);
    }

    // ------------------------------------------------------------- muat data + pagination

    private void refreshFavorites() {
        currentPage = 0;
        totalPages = 1;
        hasMorePages = true;
        loadFavorites(1, swipeRefresh != null && swipeRefresh.isRefreshing());
    }

    private void loadFavorites(final int requestedPage, final boolean fromPullToRefresh) {
        if (!isAdded() || apiService == null) return;
        if (isLoading && requestedPage > 1) return;

        if (loadCall != null) loadCall.cancel();
        isLoading = true;
        if (requestedPage == 1) {
            if (progressLoadMore != null) progressLoadMore.setVisibility(View.GONE);
            if (favoriteList.isEmpty() && !fromPullToRefresh) {
                showState(UiState.LOADING, null, null);
            } else {
                dismissSnackbar();
            }
        } else {
            if (progressBar != null) progressBar.setVisibility(View.GONE);
            if (progressLoadMore != null) progressLoadMore.setVisibility(View.VISIBLE);
        }

        loadCall = apiService.getFavorites(requestedPage, PAGE_LIMIT);
        loadCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call,
                                   @NonNull Response<ResponseBody> response) {
                if (!isAdded() || getView() == null || call.isCanceled()) return;
                isLoading = false;
                stopLoadingIndicators();
                if (response.code() == 401) return; // Ditangani secara global oleh ApiClient

                if (!response.isSuccessful() || response.body() == null) {
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(error, "Gagal memuat favorit (HTTP " + response.code() + ")");
                    handleLoadError(requestedPage, "Gagal Memuat Favorit", msg, msg);
                    return;
                }

                try {
                    Map<String, Object> responseMap = ApiUtils.readJson(response.body());
                    List<Map<String, Object>> parsedItems = new ArrayList<>();

                    if (responseMap != null && responseMap.get("data") instanceof List) {
                        List<Map<String, Object>> data =
                                (List<Map<String, Object>>) responseMap.get("data");

                        for (Map<String, Object> fav : data) {
                            if (!(fav.get("product") instanceof Map)) continue;

                            // Salin map produk supaya data asli tidak termutasi
                            Map<String, Object> product =
                                    new HashMap<>((Map<String, Object>) fav.get("product"));

                            // Simpan id FAVORIT (bukan id produk) untuk DELETE & deduplikasi
                            int favId = ApiUtils.getInt(fav, "id");
                            if (favId <= 0) favId = ApiUtils.getInt(fav, ProductAdapter.KEY_FAVORITE_ID);
                            if (favId > 0) {
                                product.put(ProductAdapter.KEY_FAVORITE_ID, favId);
                            }
                            parsedItems.add(product);
                        }
                    }

                    int responsePage = requestedPage;
                    int responseTotalPages = requestedPage;
                    if (responseMap != null && responseMap.get("meta") instanceof Map) {
                        Map<String, Object> meta = (Map<String, Object>) responseMap.get("meta");
                        int metaPage = ApiUtils.getInt(meta, "page");
                        int metaTotalPages = ApiUtils.getInt(meta, "total_pages");
                        if (metaPage > 0) responsePage = metaPage;
                        responseTotalPages = Math.max(0, metaTotalPages);
                        hasMorePages = responsePage < responseTotalPages;
                    } else {
                        hasMorePages = parsedItems.size() >= PAGE_LIMIT;
                    }

                    currentPage = responsePage;
                    totalPages = responseTotalPages;

                    if (requestedPage == 1) {
                        favoriteList.clear();
                        loadedFavoriteIds.clear();
                        for (Map<String, Object> product : parsedItems) {
                            int favId = ApiUtils.getInt(product, ProductAdapter.KEY_FAVORITE_ID);
                            if (favId <= 0 || loadedFavoriteIds.add(favId)) {
                                favoriteList.add(product);
                            }
                        }
                        adapter.notifyDataSetChanged();
                    } else {
                        int startPos = favoriteList.size();
                        int addedCount = 0;
                        for (Map<String, Object> product : parsedItems) {
                            int favId = ApiUtils.getInt(product, ProductAdapter.KEY_FAVORITE_ID);
                            if (favId <= 0 || loadedFavoriteIds.add(favId)) {
                                favoriteList.add(product);
                                addedCount++;
                            }
                        }
                        if (addedCount > 0) {
                            adapter.notifyItemRangeInserted(startPos, addedCount);
                        } else {
                            hasMorePages = false;
                        }
                    }

                    updateEmptyState();

                } catch (Exception e) {
                    Log.e(TAG, "Parsing favorit gagal: " + e.getMessage());
                    handleLoadError(requestedPage, "Gagal Membaca Data",
                            "Terjadi kendala saat memproses daftar favorit.", "Gagal membaca data");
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
        isLoading = false;
        if (rvFavorites != null) {
            rvFavorites.clearOnScrollListeners();
        }

        dismissSnackbar();
        swipeRefresh = null;
        rvFavorites = null;
        progressBar = null;
        progressLoadMore = null;
        layoutEmpty = null;
        tvEmptyTitle = null;
        tvEmpty = null;
        btnExplore = null;
        btnRetry = null;
        layoutManager = null;
    }
}
