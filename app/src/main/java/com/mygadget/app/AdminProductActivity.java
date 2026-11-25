package com.mygadget.app;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.snackbar.Snackbar;
import com.mygadget.app.adapters.AdminProductAdapter;
import com.mygadget.app.api.ApiClient;
import com.mygadget.app.api.ApiService;
import com.mygadget.app.utils.ApiUtils;
import com.mygadget.app.utils.InsetsHelper;
import com.mygadget.app.utils.TokenManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Admin Dashboard: daftar seluruh produk + aksi tambah/edit/hapus.
 * Backend tetap memvalidasi role admin (403 jika bukan admin).
 */
public class AdminProductActivity extends AppCompatActivity {

    private ApiService apiService;
    private Call<ResponseBody> loadCall;
    private Call<ResponseBody> deleteCall;
    private AdminProductAdapter adapter;
    private final List<Map<String, Object>> products = new ArrayList<>();

    private enum UiState { LOADING, CONTENT, EMPTY, ERROR }

    private SwipeRefreshLayout swipeRefresh;
    private RecyclerView rvProducts;
    private ProgressBar progressBar;
    private View layoutEmpty, btnRetry;
    private TextView tvEmptyTitle, tvEmpty;
    private Snackbar activeSnackbar;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_admin_product);

        MaterialToolbar toolbar = findViewById(R.id.toolbarAdmin);
        toolbar.setNavigationOnClickListener(v -> finish());
        InsetsHelper.setDarkStatusBarIcons(this, true);
        InsetsHelper.applyToolbarStatusBarInset(toolbar);

        TokenManager tokenManager = new TokenManager(this);
        apiService = ApiClient.getClient(tokenManager).create(ApiService.class);

        swipeRefresh = findViewById(R.id.swipeRefreshAdminProducts);
        rvProducts = findViewById(R.id.rvAdminProducts);
        progressBar = findViewById(R.id.progressAdmin);
        layoutEmpty = findViewById(R.id.layoutAdminProductsEmpty);
        tvEmptyTitle = findViewById(R.id.tvAdminEmptyTitle);
        tvEmpty = findViewById(R.id.tvAdminEmpty);
        btnRetry = findViewById(R.id.btnAdminProductsRetry);
        if (btnRetry != null) {
            btnRetry.setOnClickListener(v -> loadProducts());
        }

        swipeRefresh.setColorSchemeResources(R.color.primary_navy);
        swipeRefresh.setOnRefreshListener(this::loadProducts);

        rvProducts.setLayoutManager(new LinearLayoutManager(this));
        adapter = new AdminProductAdapter(products, new AdminProductAdapter.Listener() {
            @Override
            public void onEdit(Map<String, Object> product) {
                openForm(ApiUtils.getInt(product, "id"));
            }

            @Override
            public void onDelete(Map<String, Object> product) {
                confirmDelete(product);
            }
        });
        rvProducts.setAdapter(adapter);

        View fabAdd = findViewById(R.id.fabAddProduct);
        InsetsHelper.applyBottomNavBarInset(rvProducts);
        InsetsHelper.applyBottomNavBarMargin(fabAdd);
        fabAdd.setOnClickListener(v -> openForm(0));
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Dipanggil ulang setelah kembali dari form supaya daftar selalu segar.
        loadProducts();
    }

    private void openForm(int productId) {
        Intent intent = new Intent(this, ProductFormActivity.class);
        intent.putExtra(ProductFormActivity.EXTRA_PRODUCT_ID, productId);
        startActivity(intent);
    }

    private void loadProducts() {
        if (loadCall != null) {
            loadCall.cancel();
        }
        boolean pullRefreshing = swipeRefresh != null && swipeRefresh.isRefreshing();
        if (products.isEmpty()) {
            if (!pullRefreshing) {
                showState(UiState.LOADING, null, null);
            }
        } else {
            dismissSnackbar();
        }

        loadCall = apiService.getProducts(null, null, 100);
        loadCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(Call<ResponseBody> call, Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                if (swipeRefresh != null) swipeRefresh.setRefreshing(false);

                if (response.isSuccessful() && response.body() != null) {
                    try {
                        Map<String, Object> result = ApiUtils.readJson(response.body());
                        if (result != null && result.get("data") instanceof List) {
                            List<Map<String, Object>> data = (List<Map<String, Object>>) result.get("data");
                            products.clear();
                            products.addAll(data);
                            adapter.notifyDataSetChanged();
                            if (products.isEmpty()) {
                                showState(UiState.EMPTY, "Belum Ada Produk",
                                        "Tekan tombol + untuk menambah produk baru.");
                            } else {
                                showState(UiState.CONTENT, null, null);
                            }
                        } else {
                            handleLoadError("Gagal Memuat Data",
                                    "Format data produk tidak dikenali.", "Gagal memuat data");
                        }
                    } catch (Exception e) {
                        e.printStackTrace();
                        handleLoadError("Gagal Membaca Data",
                                "Terjadi kendala saat memproses daftar produk.", "Gagal membaca data");
                    }
                } else if (response.code() != 401) {
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(error, "Gagal memuat produk (HTTP " + response.code() + ")");
                    handleLoadError("Gagal Memuat Produk", msg, msg);
                }
            }

            @Override
            public void onFailure(Call<ResponseBody> call, Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                handleLoadError("Koneksi Gagal",
                        "Periksa jaringan Anda lalu coba muat ulang.", "Koneksi gagal");
            }
        });
    }

    private void showState(UiState state, String title, String message) {
        if (isFinishing() || isDestroyed()) return;

        if (state != UiState.LOADING && swipeRefresh != null && swipeRefresh.isRefreshing()) {
            swipeRefresh.setRefreshing(false);
        }
        if (state == UiState.CONTENT || state == UiState.EMPTY || state == UiState.LOADING) {
            dismissSnackbar();
        }

        progressBar.setVisibility(state == UiState.LOADING ? View.VISIBLE : View.GONE);
        rvProducts.setVisibility(state == UiState.CONTENT ? View.VISIBLE : View.INVISIBLE);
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
        if (isFinishing() || isDestroyed()) return;
        if (products.isEmpty()) {
            showState(UiState.ERROR, title, detailMessage);
        } else {
            showState(UiState.CONTENT, null, null);
            showErrorSnackbar(snackbarMessage);
        }
    }

    private void showErrorSnackbar(String message) {
        View root = findViewById(android.R.id.content);
        if (root == null) return;
        dismissSnackbar();
        activeSnackbar = Snackbar.make(root, message, Snackbar.LENGTH_LONG)
                .setAction("Coba Lagi", v -> loadProducts());
        activeSnackbar.show();
    }

    private void dismissSnackbar() {
        if (activeSnackbar != null) {
            activeSnackbar.dismiss();
            activeSnackbar = null;
        }
    }

    private void confirmDelete(Map<String, Object> product) {
        int id = ApiUtils.getInt(product, "id");
        String name = ApiUtils.getString(product, "name", "produk ini");

        new AlertDialog.Builder(this)
                .setTitle("Hapus Produk")
                .setMessage("Yakin ingin menghapus \"" + name + "\"? Tindakan ini tidak bisa dibatalkan.")
                .setNegativeButton("Batal", null)
                .setPositiveButton("Hapus", (dialog, which) -> deleteProduct(id))
                .show();
    }

    private void deleteProduct(int id) {
        setLoading(true);

        if (deleteCall != null) {
            deleteCall.cancel();
        }
        deleteCall = apiService.deleteProduct(id);
        deleteCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(Call<ResponseBody> call, Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                setLoading(false);

                if (response.isSuccessful()) {
                    Toast.makeText(AdminProductActivity.this, "Produk berhasil dihapus", Toast.LENGTH_SHORT).show();
                    loadProducts();
                } else if (response.code() != 401) {
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    Toast.makeText(AdminProductActivity.this,
                            ApiUtils.errorMessage(error, "Gagal menghapus produk (HTTP " + response.code() + ")"),
                            Toast.LENGTH_LONG).show();
                }
            }

            @Override
            public void onFailure(Call<ResponseBody> call, Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                setLoading(false);
                Toast.makeText(AdminProductActivity.this, "Koneksi gagal: " + t.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    @Override
    protected void onDestroy() {
        dismissSnackbar();
        if (loadCall != null) {
            loadCall.cancel();
            loadCall = null;
        }
        if (deleteCall != null) {
            deleteCall.cancel();
            deleteCall = null;
        }
        super.onDestroy();
    }

    private void setLoading(boolean loading) {
        if (!loading && swipeRefresh != null) {
            swipeRefresh.setRefreshing(false);
        }
        progressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
    }
}
