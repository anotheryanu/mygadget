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
import com.mygadget.app.adapters.CartAdapter;
import com.mygadget.app.api.ApiClient;
import com.mygadget.app.api.ApiService;
import com.mygadget.app.utils.ApiUtils;
import com.mygadget.app.utils.InsetsHelper;
import com.mygadget.app.utils.TokenManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Layar Keranjang Belanja (Tahap 5):
 * GET api/cart, PUT api/cart/{id}, DELETE api/cart/{id}.
 */
public class CartActivity extends AppCompatActivity implements CartAdapter.OnCartItemActionListener {

    private static final String TAG = "KERANJANG";

    private enum UiState { LOADING, CONTENT, EMPTY, ERROR }

    private View rootCart;
    private SwipeRefreshLayout swipeRefresh;
    private RecyclerView rvCart;
    private ProgressBar progressCart;
    private View layoutEmpty;
    private TextView tvEmptyTitle;
    private TextView tvEmptyDesc;
    private View btnExplore;
    private View btnRetry;
    private TextView tvTotalPrice;
    private TextView tvStockNotice;
    private MaterialButton btnCheckout;
    private Snackbar activeSnackbar;
    private ActivityResultLauncher<Intent> checkoutLauncher;

    private CartAdapter adapter;
    private final List<Map<String, Object>> cartList = new ArrayList<>();

    private ApiService apiService;
    private Call<ResponseBody> loadCall;
    private final Map<Integer, Call<ResponseBody>> activeItemCalls = new HashMap<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_cart);

        rootCart = findViewById(R.id.rootCart);
        MaterialToolbar toolbar = findViewById(R.id.toolbarCart);
        toolbar.setNavigationOnClickListener(v -> finish());
        InsetsHelper.setDarkStatusBarIcons(this, true);
        InsetsHelper.applyToolbarStatusBarInset(toolbar);
        InsetsHelper.applyBottomNavBarInset(findViewById(R.id.layoutCartBottomBar));

        swipeRefresh = findViewById(R.id.swipeRefreshCart);
        rvCart = findViewById(R.id.rvCart);
        progressCart = findViewById(R.id.progressCart);
        layoutEmpty = findViewById(R.id.layoutCartEmpty);
        tvEmptyTitle = findViewById(R.id.tvCartEmptyTitle);
        tvEmptyDesc = findViewById(R.id.tvCartEmptyDesc);
        btnExplore = findViewById(R.id.btnCartExplore);
        btnRetry = findViewById(R.id.btnCartRetry);
        tvTotalPrice = findViewById(R.id.tvCartTotalPrice);
        tvStockNotice = findViewById(R.id.tvCartStockNotice);
        btnCheckout = findViewById(R.id.btnCartCheckout);

        checkoutLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (isFinishing() || isDestroyed()) return;
                    Intent data = result.getData();
                    if (result.getResultCode() == RESULT_OK) {
                        int orderId = data != null
                                ? data.getIntExtra(CheckoutActivity.EXTRA_CREATED_ORDER_ID, 0)
                                : 0;
                        if (orderId > 0) {
                            Intent detailIntent = new Intent(CartActivity.this, OrderDetailActivity.class);
                            detailIntent.putExtra(OrderDetailActivity.EXTRA_ORDER_ID, orderId);
                            startActivity(detailIntent);
                        } else {
                            startActivity(new Intent(CartActivity.this, OrderHistoryActivity.class));
                        }
                        // Tutup CartActivity agar tombol Back dari Detail Pesanan tidak kembali ke keranjang kosong
                        finish();
                    } else if (data != null) {
                        String conflictMsg = data.getStringExtra(CheckoutActivity.EXTRA_CONFLICT_MESSAGE);
                        if (conflictMsg != null && !conflictMsg.trim().isEmpty()) {
                            showInfoSnackbar(conflictMsg);
                        }
                    }
                }
        );

        rvCart.setLayoutManager(new LinearLayoutManager(this));
        adapter = new CartAdapter(cartList, this);
        rvCart.setAdapter(adapter);

        TokenManager tokenManager = new TokenManager(this);
        apiService = ApiClient.getClient(tokenManager).create(ApiService.class);

        swipeRefresh.setColorSchemeResources(R.color.primary_navy);
        swipeRefresh.setOnRefreshListener(() -> loadCart(true));

        btnExplore.setOnClickListener(v -> openCatalogScreen());
        btnRetry.setOnClickListener(v -> loadCart(false));
        btnCheckout.setOnClickListener(v -> {
            if (!cartList.isEmpty() && !hasStockIssue()) {
                checkoutLauncher.launch(new Intent(CartActivity.this, CheckoutActivity.class));
            }
        });

        updateTotalUi(0L);
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadCart(false);
    }

    private void openCatalogScreen() {
        Intent intent = new Intent(this, MainActivity.class);
        intent.putExtra(MainActivity.EXTRA_OPEN_CATALOG, true);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
        finish();
    }

    // ---------------- STATE UI ----------------

    private void showState(UiState state, @Nullable String title, @Nullable String message) {
        if (isFinishing() || isDestroyed()) return;

        if (state != UiState.LOADING && swipeRefresh != null && swipeRefresh.isRefreshing()) {
            swipeRefresh.setRefreshing(false);
        }
        if (state == UiState.LOADING) {
            dismissSnackbar();
        }

        if (progressCart != null) {
            progressCart.setVisibility(state == UiState.LOADING ? View.VISIBLE : View.GONE);
        }
        if (rvCart != null) {
            rvCart.setVisibility(state == UiState.CONTENT ? View.VISIBLE : View.INVISIBLE);
        }
        if (layoutEmpty != null) {
            boolean showOverlay = (state == UiState.EMPTY || state == UiState.ERROR);
            layoutEmpty.setVisibility(showOverlay ? View.VISIBLE : View.GONE);
            if (showOverlay) {
                if (tvEmptyTitle != null && title != null) tvEmptyTitle.setText(title);
                if (tvEmptyDesc != null && message != null) tvEmptyDesc.setText(message);
                if (btnExplore != null) {
                    btnExplore.setVisibility(state == UiState.EMPTY ? View.VISIBLE : View.GONE);
                }
                if (btnRetry != null) {
                    btnRetry.setVisibility(state == UiState.ERROR ? View.VISIBLE : View.GONE);
                }
            }
        }

        updateCheckoutAvailability(state == UiState.CONTENT);
    }

    private boolean hasStockIssue() {
        for (Map<String, Object> item : cartList) {
            int qty = ApiUtils.getInt(item, "quantity");
            int stock = ApiUtils.getInt(item, "stock");
            if (stock <= 0 || qty > stock) {
                return true;
            }
        }
        return false;
    }

    private void updateCheckoutAvailability(boolean isContentVisible) {
        boolean stockProblem = !cartList.isEmpty() && hasStockIssue();
        if (tvStockNotice != null) {
            tvStockNotice.setVisibility(isContentVisible && stockProblem ? View.VISIBLE : View.GONE);
        }
        if (btnCheckout != null) {
            btnCheckout.setEnabled(isContentVisible && !cartList.isEmpty() && !stockProblem);
        }
    }

    private void updateEmptyOrContentState() {
        if (cartList.isEmpty()) {
            updateTotalUi(0L);
            showState(UiState.EMPTY, getString(R.string.cart_empty_title), getString(R.string.cart_empty_desc));
        } else {
            recalculateTotalFromList();
            showState(UiState.CONTENT, null, null);
        }
    }

    private void recalculateTotalFromList() {
        long total = 0L;
        for (Map<String, Object> item : cartList) {
            if (item.containsKey("subtotal")) {
                total += ApiUtils.getLong(item, "subtotal");
            } else {
                total += ApiUtils.getLong(item, "price") * ApiUtils.getInt(item, "quantity");
            }
        }
        updateTotalUi(total);
    }

    private void updateTotalUi(long totalPrice) {
        if (tvTotalPrice != null) {
            tvTotalPrice.setText(ApiUtils.formatRupiah(totalPrice));
        }
        updateCheckoutAvailability(rvCart != null && rvCart.getVisibility() == View.VISIBLE);
    }

    private void handleLoadError(String title, String detailMessage, String snackbarMessage) {
        if (isFinishing() || isDestroyed()) return;
        if (cartList.isEmpty()) {
            showState(UiState.ERROR, title, detailMessage);
        } else {
            showState(UiState.CONTENT, null, null);
            showRetrySnackbar(snackbarMessage, () -> loadCart(false));
        }
    }

    private void showInfoSnackbar(String message) {
        if (isFinishing() || isDestroyed() || rootCart == null) return;
        dismissSnackbar();
        activeSnackbar = Snackbar.make(rootCart, message, Snackbar.LENGTH_LONG);
        activeSnackbar.show();
    }

    private void showRetrySnackbar(String message, Runnable retryAction) {
        if (isFinishing() || isDestroyed() || rootCart == null) return;
        dismissSnackbar();
        activeSnackbar = Snackbar.make(rootCart, message, Snackbar.LENGTH_LONG)
                .setAction(R.string.cart_retry, v -> retryAction.run());
        activeSnackbar.show();
    }

    private void dismissSnackbar() {
        if (activeSnackbar != null) {
            activeSnackbar.dismiss();
            activeSnackbar = null;
        }
    }

    // ---------------- MUAT KERANJANG (GET api/cart) ----------------

    private void loadCart(boolean fromPullToRefresh) {
        if (isFinishing() || isDestroyed() || apiService == null) return;

        if (loadCall != null) {
            loadCall.cancel();
        }
        if (cartList.isEmpty() && !fromPullToRefresh) {
            showState(UiState.LOADING, null, null);
        } else if (!fromPullToRefresh) {
            dismissSnackbar();
        }

        loadCall = apiService.getCart();
        loadCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                if (response.code() == 401) return; // Ditangani global oleh ApiClient

                if (!response.isSuccessful() || response.body() == null) {
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(error, "Gagal memuat keranjang (HTTP " + response.code() + ")");
                    handleLoadError("Gagal Memuat Keranjang", msg, msg);
                    return;
                }

                try {
                    Map<String, Object> parsed = ApiUtils.readJson(response.body());
                    List<Map<String, Object>> newItems = new ArrayList<>();
                    if (parsed != null && parsed.get("data") instanceof List) {
                        List<?> rawList = (List<?>) parsed.get("data");
                        for (Object obj : rawList) {
                            if (obj instanceof Map) {
                                @SuppressWarnings("unchecked")
                                Map<String, Object> row = new HashMap<>((Map<String, Object>) obj);
                                newItems.add(row);
                            }
                        }
                    }

                    cartList.clear();
                    cartList.addAll(newItems);
                    adapter.clearBusy();
                    adapter.notifyDataSetChanged();

                    if (cartList.isEmpty()) {
                        updateTotalUi(0L);
                        showState(UiState.EMPTY, getString(R.string.cart_empty_title), getString(R.string.cart_empty_desc));
                    } else {
                        long summaryTotal = -1L;
                        if (parsed != null && parsed.get("summary") instanceof Map) {
                            @SuppressWarnings("unchecked")
                            Map<String, Object> summary = (Map<String, Object>) parsed.get("summary");
                            if (summary.containsKey("total_price")) {
                                summaryTotal = ApiUtils.getLong(summary, "total_price");
                            }
                        }
                        if (summaryTotal >= 0L) {
                            updateTotalUi(summaryTotal);
                        } else {
                            recalculateTotalFromList();
                        }
                        showState(UiState.CONTENT, null, null);
                    }
                } catch (Exception e) {
                    if (BuildConfig.DEBUG) {
                        Log.e(TAG, "Parsing keranjang gagal: " + e.getMessage());
                    }
                    handleLoadError("Gagal Membaca Data",
                            "Terjadi kendala saat memproses isi keranjang.", "Gagal membaca data keranjang");
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                handleLoadError("Koneksi Gagal",
                        "Periksa jaringan Anda lalu coba muat ulang.", "Koneksi gagal");
            }
        });
    }

    // ---------------- UBAH JUMLAH (PUT api/cart/{id}) ----------------

    @Override
    public void onQuantityChange(int cartItemId, int newQuantity) {
        if (isFinishing() || isDestroyed() || apiService == null) return;
        if (adapter.isItemBusy(cartItemId)) return;

        adapter.setItemBusy(cartItemId, true);

        Map<String, Object> body = new HashMap<>();
        body.put("quantity", newQuantity);

        Call<ResponseBody> call = apiService.updateCartItem(cartItemId, body);
        activeItemCalls.put(cartItemId, call);
        call.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> c, @NonNull Response<ResponseBody> response) {
                activeItemCalls.remove(cartItemId);
                if (isFinishing() || isDestroyed() || c.isCanceled()) return;
                adapter.setItemBusy(cartItemId, false);
                if (response.code() == 401) return;

                if (response.isSuccessful() && response.body() != null) {
                    try {
                        Map<String, Object> parsed = ApiUtils.readJson(response.body());
                        if (parsed != null && parsed.get("data") instanceof Map) {
                            @SuppressWarnings("unchecked")
                            Map<String, Object> updated = new HashMap<>((Map<String, Object>) parsed.get("data"));
                            int pos = adapter.findPositionById(cartItemId);
                            if (pos >= 0) {
                                cartList.set(pos, updated);
                                adapter.notifyItemChanged(pos);
                                recalculateTotalFromList();
                                return;
                            }
                        }
                    } catch (Exception e) {
                        if (BuildConfig.DEBUG) {
                            Log.e(TAG, "Parsing PUT keranjang gagal: " + e.getMessage());
                        }
                    }
                    loadCart(false);
                } else if (response.code() == 409) {
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.getString(error, "message", "Stok produk tidak mencukupi");
                    showInfoSnackbar(msg);
                    loadCart(false);
                } else if (response.code() == 404) {
                    loadCart(false);
                } else {
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(error, "Gagal mengubah jumlah (HTTP " + response.code() + ")");
                    showInfoSnackbar(msg);
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> c, @NonNull Throwable t) {
                activeItemCalls.remove(cartItemId);
                if (isFinishing() || isDestroyed() || c.isCanceled()) return;
                adapter.setItemBusy(cartItemId, false);
                showInfoSnackbar("Koneksi gagal, jumlah belum diperbarui");
            }
        });
    }

    // ---------------- HAPUS ITEM (DELETE api/cart/{id}) ----------------

    @Override
    public void onDeleteRequested(int cartItemId, String productName) {
        if (isFinishing() || isDestroyed()) return;
        if (adapter.isItemBusy(cartItemId)) return;

        new AlertDialog.Builder(this)
                .setTitle(R.string.cart_delete_title)
                .setMessage(getString(R.string.cart_delete_message, productName))
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_delete, (dialog, which) -> deleteCartItem(cartItemId))
                .show();
    }

    private void deleteCartItem(int cartItemId) {
        if (isFinishing() || isDestroyed() || apiService == null) return;
        if (adapter.isItemBusy(cartItemId)) return;

        adapter.setItemBusy(cartItemId, true);

        Call<ResponseBody> call = apiService.deleteCartItem(cartItemId);
        activeItemCalls.put(cartItemId, call);
        call.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> c, @NonNull Response<ResponseBody> response) {
                activeItemCalls.remove(cartItemId);
                if (isFinishing() || isDestroyed() || c.isCanceled()) return;
                adapter.setItemBusy(cartItemId, false);
                if (response.code() == 401) return;

                if (response.isSuccessful()) {
                    int pos = adapter.findPositionById(cartItemId);
                    if (pos >= 0) {
                        cartList.remove(pos);
                        adapter.notifyItemRemoved(pos);
                    }
                    updateEmptyOrContentState();
                    showInfoSnackbar(getString(R.string.cart_item_deleted));
                } else if (response.code() == 404) {
                    loadCart(false);
                } else {
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(error, "Gagal menghapus item (HTTP " + response.code() + ")");
                    showInfoSnackbar(msg);
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> c, @NonNull Throwable t) {
                activeItemCalls.remove(cartItemId);
                if (isFinishing() || isDestroyed() || c.isCanceled()) return;
                adapter.setItemBusy(cartItemId, false);
                showInfoSnackbar("Koneksi gagal, item belum terhapus");
            }
        });
    }

    @Override
    protected void onDestroy() {
        if (loadCall != null) {
            loadCall.cancel();
            loadCall = null;
        }
        for (Call<ResponseBody> c : activeItemCalls.values()) {
            if (c != null) c.cancel();
        }
        activeItemCalls.clear();
        dismissSnackbar();
        super.onDestroy();
    }
}
