package com.mygadget.app;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.bumptech.glide.Glide;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.radiobutton.MaterialRadioButton;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.mygadget.app.api.ApiClient;
import com.mygadget.app.api.ApiService;
import com.mygadget.app.models.ShippingDestination;
import com.mygadget.app.models.ShippingOption;
import com.mygadget.app.utils.ApiUtils;
import com.mygadget.app.utils.InsetsHelper;
import com.mygadget.app.utils.OrderStatusHelper;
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
 * Layar Checkout (Tahap 6, diperluas Revisi 6):
 * Memuat ulang isi keranjang dari server (GET api/cart), menampilkan ringkasan read-only,
 * form penerima + metode pembayaran, pencarian kota tujuan RajaOngkir (opsional) dan
 * opsi ongkir hibrida (asli bila tersedia, cadangan perkiraan bila tidak), lalu membuat
 * pesanan (POST api/orders).
 */
public class CheckoutActivity extends AppCompatActivity {

    private static final String TAG = "CHECKOUT";

    public static final String EXTRA_CREATED_ORDER_ID = "extra_created_order_id";
    public static final String EXTRA_CONFLICT_MESSAGE = "extra_conflict_message";

    /** Jeda setelah berhenti mengetik sebelum memanggil pencarian tujuan. */
    private static final long DESTINATION_DEBOUNCE_MS = 500L;
    /** Panjang minimal kata kunci pencarian tujuan (sama dengan aturan backend). */
    private static final int DESTINATION_MIN_CHARS = 3;

    private enum UiState { LOADING, CONTENT, EMPTY, ERROR }

    private View rootCheckout;
    private View scrollCheckout;
    private ProgressBar progressCheckout;
    private ProgressBar progressSubmit;
    private View layoutEmpty;
    private TextView tvEmptyTitle;
    private TextView tvEmptyDesc;
    private View btnExplore;
    private View btnRetry;

    private LinearLayout layoutCheckoutItems;
    private TextView tvCheckoutItemCount;
    private TextView tvCheckoutSubtotal;
    private TextView tvCheckoutShippingCost;
    private TextView tvCheckoutSummaryTotal;
    private TextView tvCheckoutTotalPrice;
    private TextView tvCheckoutTotalWeight;
    private View layoutShippingLoading;
    private View layoutShippingError;
    private TextView tvShippingError;
    private View btnShippingRetry;
    private LinearLayout layoutShippingOptions;
    private TextView tvShippingFallback;

    private TextInputLayout tilDestination;
    private TextInputEditText etDestination;
    private TextView tvDestinationStatus;
    private ProgressBar progressDestination;
    private LinearLayout layoutDestinationResults;
    private View layoutDestinationSelected;
    private TextView tvDestinationSelected;
    private MaterialButton btnDestinationChange;

    private TextInputLayout tilRecipientName;
    private TextInputLayout tilRecipientPhone;
    private TextInputLayout tilShippingAddress;
    private TextInputEditText etRecipientName;
    private TextInputEditText etRecipientPhone;
    private TextInputEditText etShippingAddress;
    private RadioGroup rgPaymentMethod;
    private MaterialButton btnPlaceOrder;
    private Snackbar activeSnackbar;

    private ApiService apiService;
    private Call<ResponseBody> loadCartCall;
    private Call<ResponseBody> loadShippingCall;
    private Call<ResponseBody> createOrderCall;
    private Call<ResponseBody> searchDestinationCall;

    private final Handler destinationHandler = new Handler(Looper.getMainLooper());
    private final Runnable destinationSearchRunnable = this::performDestinationSearch;
    private boolean suppressDestinationWatcher = false;

    private final List<Map<String, Object>> cartItems = new ArrayList<>();
    private final List<ShippingOption> shippingOptions = new ArrayList<>();
    private final List<ShippingDestination> destinationResults = new ArrayList<>();
    @Nullable
    private ShippingOption selectedShippingOption = null;
    @Nullable
    private ShippingDestination selectedDestination = null;
    private long cartSubtotal = 0L;
    private int totalWeightGram = 0;
    private boolean isShippingLoaded = false;
    private boolean isSubmitting = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_checkout);

        rootCheckout = findViewById(R.id.rootCheckout);
        MaterialToolbar toolbar = findViewById(R.id.toolbarCheckout);
        toolbar.setNavigationOnClickListener(v -> finish());

        scrollCheckout = findViewById(R.id.scrollCheckout);
        View bottomBar = findViewById(R.id.layoutCheckoutBottomBar);
        InsetsHelper.setDarkStatusBarIcons(this, true);
        InsetsHelper.applyToolbarStatusBarInset(toolbar);
        InsetsHelper.applyBottomNavAndImeInset(scrollCheckout);
        InsetsHelper.applyBottomNavBarInset(bottomBar);

        progressCheckout = findViewById(R.id.progressCheckout);
        progressSubmit = findViewById(R.id.progressCheckoutSubmit);
        layoutEmpty = findViewById(R.id.layoutCheckoutEmpty);
        tvEmptyTitle = findViewById(R.id.tvCheckoutEmptyTitle);
        tvEmptyDesc = findViewById(R.id.tvCheckoutEmptyDesc);
        btnExplore = findViewById(R.id.btnCheckoutExplore);
        btnRetry = findViewById(R.id.btnCheckoutRetry);

        layoutCheckoutItems = findViewById(R.id.layoutCheckoutItems);
        tvCheckoutItemCount = findViewById(R.id.tvCheckoutItemCount);
        tvCheckoutSubtotal = findViewById(R.id.tvCheckoutSubtotal);
        tvCheckoutShippingCost = findViewById(R.id.tvCheckoutShippingCost);
        tvCheckoutSummaryTotal = findViewById(R.id.tvCheckoutSummaryTotal);
        tvCheckoutTotalPrice = findViewById(R.id.tvCheckoutTotalPrice);
        tvCheckoutTotalWeight = findViewById(R.id.tvCheckoutTotalWeight);
        layoutShippingLoading = findViewById(R.id.layoutShippingLoading);
        layoutShippingError = findViewById(R.id.layoutShippingError);
        tvShippingError = findViewById(R.id.tvShippingError);
        btnShippingRetry = findViewById(R.id.btnShippingRetry);
        layoutShippingOptions = findViewById(R.id.layoutShippingOptions);
        tvShippingFallback = findViewById(R.id.tvShippingFallback);

        tilDestination = findViewById(R.id.tilDestination);
        etDestination = findViewById(R.id.etDestination);
        tvDestinationStatus = findViewById(R.id.tvDestinationStatus);
        progressDestination = findViewById(R.id.progressDestination);
        layoutDestinationResults = findViewById(R.id.layoutDestinationResults);
        layoutDestinationSelected = findViewById(R.id.layoutDestinationSelected);
        tvDestinationSelected = findViewById(R.id.tvDestinationSelected);
        btnDestinationChange = findViewById(R.id.btnDestinationChange);

        tilRecipientName = findViewById(R.id.tilRecipientName);
        tilRecipientPhone = findViewById(R.id.tilRecipientPhone);
        tilShippingAddress = findViewById(R.id.tilShippingAddress);
        etRecipientName = findViewById(R.id.etRecipientName);
        etRecipientPhone = findViewById(R.id.etRecipientPhone);
        etShippingAddress = findViewById(R.id.etShippingAddress);
        rgPaymentMethod = findViewById(R.id.rgPaymentMethod);
        btnPlaceOrder = findViewById(R.id.btnPlaceOrder);

        TokenManager tokenManager = new TokenManager(this);
        apiService = ApiClient.getClient(tokenManager).create(ApiService.class);

        String savedName = tokenManager.getUserName().trim();
        if (!savedName.isEmpty() && etRecipientName != null) {
            etRecipientName.setText(savedName);
        }

        btnExplore.setOnClickListener(v -> openCatalogScreen());
        btnRetry.setOnClickListener(v -> loadCartSummary());
        if (btnShippingRetry != null) {
            btnShippingRetry.setOnClickListener(v -> loadShippingOptions());
        }
        btnPlaceOrder.setOnClickListener(v -> validateAndSubmitOrder());

        setupDestinationSearch();

        updatePriceSummaryUi();
        loadCartSummary();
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

        if (state == UiState.LOADING) {
            dismissSnackbar();
        }
        if (progressCheckout != null) {
            progressCheckout.setVisibility(state == UiState.LOADING ? View.VISIBLE : View.GONE);
        }
        if (scrollCheckout != null) {
            scrollCheckout.setVisibility(state == UiState.CONTENT ? View.VISIBLE : View.INVISIBLE);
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
        updateSubmitButtonState();
    }

    private void updateSubmitButtonState() {
        if (btnPlaceOrder == null) return;
        if (isSubmitting) {
            btnPlaceOrder.setEnabled(false);
            btnPlaceOrder.setText(R.string.checkout_submitting);
            if (progressSubmit != null) progressSubmit.setVisibility(View.VISIBLE);
        } else {
            boolean ready = !cartItems.isEmpty()
                    && isShippingLoaded
                    && selectedShippingOption != null
                    && scrollCheckout != null
                    && scrollCheckout.getVisibility() == View.VISIBLE;
            btnPlaceOrder.setEnabled(ready);
            btnPlaceOrder.setText(R.string.checkout_place_order);
            if (progressSubmit != null) progressSubmit.setVisibility(View.GONE);
        }
    }

    private void showRetrySnackbar(String message, Runnable retryAction) {
        if (isFinishing() || isDestroyed() || rootCheckout == null) return;
        dismissSnackbar();
        activeSnackbar = Snackbar.make(rootCheckout, message, Snackbar.LENGTH_LONG)
                .setAction(R.string.cart_retry, v -> retryAction.run());
        activeSnackbar.show();
    }

    private void showInfoSnackbar(String message) {
        if (isFinishing() || isDestroyed() || rootCheckout == null) return;
        dismissSnackbar();
        activeSnackbar = Snackbar.make(rootCheckout, message, Snackbar.LENGTH_LONG);
        activeSnackbar.show();
    }

    private void dismissSnackbar() {
        if (activeSnackbar != null) {
            activeSnackbar.dismiss();
            activeSnackbar = null;
        }
    }

    // ---------------- MUAT RINGKASAN KERANJANG (GET api/cart) ----------------

    private void loadCartSummary() {
        if (isFinishing() || isDestroyed() || apiService == null) return;

        if (loadCartCall != null) {
            loadCartCall.cancel();
        }
        if (cartItems.isEmpty()) {
            showState(UiState.LOADING, null, null);
        }

        loadCartCall = apiService.getCart();
        loadCartCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                if (response.code() == 401) return;

                if (!response.isSuccessful() || response.body() == null) {
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(error, "Gagal memuat ringkasan keranjang (HTTP " + response.code() + ")");
                    if (cartItems.isEmpty()) {
                        showState(UiState.ERROR, "Gagal Memuat Checkout", msg);
                    } else {
                        showRetrySnackbar(msg, CheckoutActivity.this::loadCartSummary);
                    }
                    return;
                }

                try {
                    Map<String, Object> parsed = ApiUtils.readJson(response.body());
                    List<Map<String, Object>> loaded = new ArrayList<>();
                    if (parsed != null && parsed.get("data") instanceof List) {
                        for (Object obj : (List<?>) parsed.get("data")) {
                            if (obj instanceof Map) {
                                @SuppressWarnings("unchecked")
                                Map<String, Object> row = new HashMap<>((Map<String, Object>) obj);
                                loaded.add(row);
                            }
                        }
                    }

                    cartItems.clear();
                    cartItems.addAll(loaded);

                    if (cartItems.isEmpty()) {
                        cartSubtotal = 0L;
                        selectedShippingOption = null;
                        isShippingLoaded = false;
                        updatePriceSummaryUi();
                        showState(UiState.EMPTY, getString(R.string.cart_empty_title), getString(R.string.cart_empty_desc));
                        return;
                    }

                    long subtotalPrice = 0L;
                    int totalItems = 0;
                    if (parsed != null && parsed.get("summary") instanceof Map) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> summary = (Map<String, Object>) parsed.get("summary");
                        subtotalPrice = ApiUtils.getLong(summary, "total_price");
                        totalItems = ApiUtils.getInt(summary, "total_items");
                    } else {
                        for (Map<String, Object> item : cartItems) {
                            int q = ApiUtils.getInt(item, "quantity");
                            totalItems += q;
                            subtotalPrice += item.containsKey("subtotal")
                                    ? ApiUtils.getLong(item, "subtotal")
                                    : ApiUtils.getLong(item, "price") * q;
                        }
                    }

                    cartSubtotal = subtotalPrice;
                    bindSummaryItems(totalItems, subtotalPrice);
                    showState(UiState.CONTENT, null, null);
                    loadShippingOptions();
                } catch (Exception e) {
                    if (BuildConfig.DEBUG) {
                        Log.e(TAG, "Parsing keranjang checkout gagal: " + e.getMessage());
                    }
                    if (cartItems.isEmpty()) {
                        showState(UiState.ERROR, "Gagal Membaca Data",
                                "Terjadi kendala saat membaca ringkasan keranjang.");
                    } else {
                        showRetrySnackbar("Gagal membaca data keranjang", CheckoutActivity.this::loadCartSummary);
                    }
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                if (cartItems.isEmpty()) {
                    showState(UiState.ERROR, "Koneksi Gagal",
                            "Periksa jaringan Anda lalu coba muat ulang.");
                } else {
                    showRetrySnackbar("Koneksi gagal", CheckoutActivity.this::loadCartSummary);
                }
            }
        });
    }

    private void bindSummaryItems(int totalItems, long totalPrice) {
        if (layoutCheckoutItems == null) return;
        layoutCheckoutItems.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(this);

        for (int i = 0; i < cartItems.size(); i++) {
            Map<String, Object> item = cartItems.get(i);
            View row = inflater.inflate(R.layout.item_checkout, layoutCheckoutItems, false);

            ImageView img = row.findViewById(R.id.imgCheckoutProduct);
            TextView tvName = row.findViewById(R.id.tvCheckoutItemName);
            TextView tvQtyPrice = row.findViewById(R.id.tvCheckoutItemQtyPrice);
            TextView tvSubtotal = row.findViewById(R.id.tvCheckoutItemSubtotal);

            String name = ApiUtils.getString(item, "name", "-");
            int qty = ApiUtils.getInt(item, "quantity");
            long unitPrice = ApiUtils.getLong(item, "price");
            long subtotal = item.containsKey("subtotal")
                    ? ApiUtils.getLong(item, "subtotal")
                    : unitPrice * qty;
            String imageUrl = ApiUtils.getString(item, "image_url", "");

            tvName.setText(name);
            tvQtyPrice.setText(getString(R.string.orders_qty_price, qty, ApiUtils.formatRupiah(unitPrice)));
            tvSubtotal.setText(ApiUtils.formatRupiah(subtotal));

            if (!imageUrl.isEmpty() && !isFinishing() && !isDestroyed()) {
                Glide.with(this)
                        .load(imageUrl)
                        .placeholder(R.drawable.ic_image_placeholder)
                        .error(R.drawable.ic_image_placeholder)
                        .into(img);
            } else {
                img.setImageResource(R.drawable.ic_image_placeholder);
            }

            layoutCheckoutItems.addView(row);
        }

        if (tvCheckoutItemCount != null) {
            tvCheckoutItemCount.setText(getString(R.string.orders_item_count, totalItems));
        }
        updatePriceSummaryUi();
    }

    // ---------------- PENCARIAN TUJUAN (GET api/shipping/destinations) ----------------

    private void setupDestinationSearch() {
        if (etDestination == null) return;

        etDestination.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) { }

            @Override
            public void afterTextChanged(Editable s) {
                if (suppressDestinationWatcher) return;
                destinationHandler.removeCallbacks(destinationSearchRunnable);
                String query = s != null ? s.toString().trim() : "";
                if (query.length() < DESTINATION_MIN_CHARS) {
                    cancelDestinationSearch();
                    hideDestinationResults();
                    if (tvDestinationStatus != null) {
                        tvDestinationStatus.setText(R.string.checkout_destination_helper);
                        tvDestinationStatus.setTextColor(ContextCompat.getColor(
                                CheckoutActivity.this, R.color.text_secondary));
                    }
                    return;
                }
                destinationHandler.postDelayed(destinationSearchRunnable, DESTINATION_DEBOUNCE_MS);
            }
        });

        etDestination.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                destinationHandler.removeCallbacks(destinationSearchRunnable);
                performDestinationSearch();
                return true;
            }
            return false;
        });

        if (btnDestinationChange != null) {
            btnDestinationChange.setOnClickListener(v -> clearSelectedDestination());
        }
    }

    private void cancelDestinationSearch() {
        destinationHandler.removeCallbacks(destinationSearchRunnable);
        if (searchDestinationCall != null) {
            searchDestinationCall.cancel();
            searchDestinationCall = null;
        }
        if (progressDestination != null) progressDestination.setVisibility(View.GONE);
    }

    private void performDestinationSearch() {
        if (isFinishing() || isDestroyed() || apiService == null) return;
        String query = etDestination != null && etDestination.getText() != null
                ? etDestination.getText().toString().trim()
                : "";
        if (query.length() < DESTINATION_MIN_CHARS) return;

        if (searchDestinationCall != null) {
            searchDestinationCall.cancel();
        }
        if (progressDestination != null) progressDestination.setVisibility(View.VISIBLE);
        hideDestinationResults();
        if (tvDestinationStatus != null) {
            tvDestinationStatus.setText(R.string.checkout_destination_searching);
            tvDestinationStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        }

        searchDestinationCall = apiService.searchDestinations(query);
        searchDestinationCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                if (progressDestination != null) progressDestination.setVisibility(View.GONE);
                if (response.code() == 401) return;

                if (response.code() == 503) {
                    showDestinationUnavailable();
                    return;
                }
                if (!response.isSuccessful() || response.body() == null) {
                    showDestinationUnavailable();
                    return;
                }

                try {
                    Map<String, Object> parsed = ApiUtils.readJson(response.body());
                    List<ShippingDestination> results = new ArrayList<>();
                    if (parsed != null && parsed.get("data") instanceof List) {
                        for (Object obj : (List<?>) parsed.get("data")) {
                            if (obj instanceof Map) {
                                @SuppressWarnings("unchecked")
                                ShippingDestination dest = ShippingDestination.fromMap((Map<String, Object>) obj);
                                if (dest != null) results.add(dest);
                            }
                        }
                    }
                    renderDestinationResults(results);
                } catch (Exception e) {
                    if (BuildConfig.DEBUG) {
                        Log.e(TAG, "Parsing hasil pencarian tujuan gagal: " + e.getMessage());
                    }
                    showDestinationUnavailable();
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                if (progressDestination != null) progressDestination.setVisibility(View.GONE);
                showDestinationUnavailable();
            }
        });
    }

    private void showDestinationUnavailable() {
        hideDestinationResults();
        if (tvDestinationStatus != null) {
            tvDestinationStatus.setText(R.string.checkout_destination_unavailable);
            tvDestinationStatus.setTextColor(ContextCompat.getColor(this, R.color.status_warning_text));
        }
    }

    private void renderDestinationResults(List<ShippingDestination> results) {
        destinationResults.clear();
        destinationResults.addAll(results);

        if (layoutDestinationResults == null) return;
        layoutDestinationResults.removeAllViews();

        if (results.isEmpty()) {
            if (tvDestinationStatus != null) {
                tvDestinationStatus.setText(R.string.checkout_destination_empty);
                tvDestinationStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
            }
            layoutDestinationResults.setVisibility(View.GONE);
            return;
        }

        if (tvDestinationStatus != null) {
            tvDestinationStatus.setText(R.string.checkout_destination_helper);
            tvDestinationStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        }

        LayoutInflater inflater = LayoutInflater.from(this);
        for (ShippingDestination dest : results) {
            View row = inflater.inflate(R.layout.item_destination, layoutDestinationResults, false);
            TextView tvLabel = row.findViewById(R.id.tvDestinationLabel);
            tvLabel.setText(dest.getLabel());
            row.setOnClickListener(v -> selectDestination(dest));
            layoutDestinationResults.addView(row);
        }
        layoutDestinationResults.setVisibility(View.VISIBLE);
    }

    private void hideDestinationResults() {
        if (layoutDestinationResults != null) {
            layoutDestinationResults.removeAllViews();
            layoutDestinationResults.setVisibility(View.GONE);
        }
    }

    private void selectDestination(@NonNull ShippingDestination destination) {
        selectedDestination = destination;
        hideDestinationResults();
        hideKeyboard();

        if (tilDestination != null) tilDestination.setError(null);
        if (tvDestinationStatus != null) {
            tvDestinationStatus.setText(R.string.checkout_destination_helper);
            tvDestinationStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        }

        // Kosongkan kolom ketik, tampilkan kartu tujuan terpilih.
        suppressDestinationWatcher = true;
        if (etDestination != null) etDestination.setText("");
        suppressDestinationWatcher = false;

        if (tvDestinationSelected != null) {
            tvDestinationSelected.setText(getString(R.string.checkout_destination_selected, destination.getLabel()));
        }
        if (layoutDestinationSelected != null) layoutDestinationSelected.setVisibility(View.VISIBLE);
        if (tilDestination != null) tilDestination.setVisibility(View.GONE);

        // Muat ulang opsi dengan tujuan baru; pilihan kurir lama otomatis dikosongkan.
        loadShippingOptions();
    }

    private void clearSelectedDestination() {
        selectedDestination = null;
        if (layoutDestinationSelected != null) layoutDestinationSelected.setVisibility(View.GONE);
        if (tilDestination != null) {
            tilDestination.setVisibility(View.VISIBLE);
            tilDestination.setError(null);
        }
        if (etDestination != null) etDestination.setText("");
        if (tvDestinationStatus != null) {
            tvDestinationStatus.setText(R.string.checkout_destination_helper);
            tvDestinationStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        }
        hideDestinationResults();
        if (etDestination != null) etDestination.requestFocus();

        // Kembali ke tarif perkiraan (tanpa tujuan).
        loadShippingOptions();
    }

    private void hideKeyboard() {
        if (etDestination == null) return;
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(etDestination.getWindowToken(), 0);
        }
        etDestination.clearFocus();
    }

    // ---------------- MUAT OPSI PENGIRIMAN (GET api/shipping/options) ----------------

    private void loadShippingOptions() {
        if (isFinishing() || isDestroyed() || apiService == null) return;

        if (loadShippingCall != null) {
            loadShippingCall.cancel();
        }
        isShippingLoaded = false;
        selectedShippingOption = null;
        shippingOptions.clear();
        if (layoutShippingOptions != null) layoutShippingOptions.removeAllViews();
        if (layoutShippingLoading != null) layoutShippingLoading.setVisibility(View.VISIBLE);
        if (layoutShippingError != null) layoutShippingError.setVisibility(View.GONE);
        if (tvShippingFallback != null) tvShippingFallback.setVisibility(View.GONE);
        if (tvCheckoutTotalWeight != null) tvCheckoutTotalWeight.setVisibility(View.GONE);
        updatePriceSummaryUi();
        updateSubmitButtonState();

        Integer destinationId = selectedDestination != null ? selectedDestination.getId() : null;
        loadShippingCall = apiService.getShippingOptions(destinationId);
        loadShippingCall.enqueue(new Callback<ResponseBody>() {
            @Override
            @SuppressWarnings("unchecked")
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                if (layoutShippingLoading != null) layoutShippingLoading.setVisibility(View.GONE);
                if (response.code() == 401) return;

                if (response.code() == 409) {
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.getString(error, "message",
                            "Keranjang kosong atau stok berubah. Silakan periksa kembali keranjang.");
                    Toast.makeText(CheckoutActivity.this, msg, Toast.LENGTH_LONG).show();
                    Intent result = new Intent();
                    result.putExtra(EXTRA_CONFLICT_MESSAGE, msg);
                    setResult(RESULT_CANCELED, result);
                    finish();
                    return;
                }

                if (!response.isSuccessful() || response.body() == null) {
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(error,
                            getString(R.string.checkout_shipping_error) + " (HTTP " + response.code() + ")");
                    showShippingErrorState(msg);
                    return;
                }

                try {
                    Map<String, Object> parsed = ApiUtils.readJson(response.body());
                    Map<String, Object> data = (parsed != null && parsed.get("data") instanceof Map)
                            ? (Map<String, Object>) parsed.get("data")
                            : null;
                    if (data == null) {
                        showShippingErrorState(getString(R.string.checkout_shipping_error));
                        return;
                    }

                    long serverSubtotal = ApiUtils.getLong(data, "subtotal");
                    if (serverSubtotal > 0L) {
                        cartSubtotal = serverSubtotal;
                    }
                    totalWeightGram = ApiUtils.getInt(data, "total_weight_gram");

                    List<ShippingOption> loadedOptions = new ArrayList<>();
                    Object rawOpts = data.get("options");
                    if (rawOpts instanceof List) {
                        for (Object obj : (List<?>) rawOpts) {
                            if (obj instanceof Map) {
                                ShippingOption opt = ShippingOption.fromMap((Map<String, Object>) obj);
                                if (opt != null) {
                                    loadedOptions.add(opt);
                                }
                            }
                        }
                    }

                    if (loadedOptions.isEmpty()) {
                        showShippingErrorState("Tidak ada opsi pengiriman yang tersedia saat ini.");
                        return;
                    }

                    shippingOptions.clear();
                    shippingOptions.addAll(loadedOptions);

                    // Pilih otomatis opsi termurah (daftar sudah berurutan dari server).
                    ShippingOption cheapest = shippingOptions.get(0);
                    for (int i = 1; i < shippingOptions.size(); i++) {
                        if (shippingOptions.get(i).getCost() < cheapest.getCost()) {
                            cheapest = shippingOptions.get(i);
                        }
                    }
                    selectedShippingOption = cheapest;
                    isShippingLoaded = true;

                    // Info cadangan: tujuan dipilih tetapi tarif asli tidak tersedia.
                    String fallbackReason = ApiUtils.getString(data, "fallback_reason", "").trim();
                    if (tvShippingFallback != null) {
                        tvShippingFallback.setVisibility(
                                fallbackReason.isEmpty() ? View.GONE : View.VISIBLE);
                    }

                    if (tvCheckoutTotalWeight != null && totalWeightGram > 0) {
                        tvCheckoutTotalWeight.setText(getString(
                                R.string.checkout_shipping_weight,
                                OrderStatusHelper.formatWeight(totalWeightGram)));
                        tvCheckoutTotalWeight.setVisibility(View.VISIBLE);
                    }

                    renderShippingOptions();
                    updatePriceSummaryUi();
                    updateSubmitButtonState();
                } catch (Exception e) {
                    if (BuildConfig.DEBUG) {
                        Log.e(TAG, "Parsing opsi pengiriman gagal: " + e.getMessage());
                    }
                    showShippingErrorState(getString(R.string.checkout_shipping_error));
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                if (layoutShippingLoading != null) layoutShippingLoading.setVisibility(View.GONE);
                showShippingErrorState(getString(R.string.error_network));
            }
        });
    }

    private void showShippingErrorState(String message) {
        isShippingLoaded = false;
        selectedShippingOption = null;
        if (layoutShippingOptions != null) layoutShippingOptions.removeAllViews();
        if (tvShippingError != null) tvShippingError.setText(message);
        if (layoutShippingError != null) layoutShippingError.setVisibility(View.VISIBLE);
        updatePriceSummaryUi();
        updateSubmitButtonState();
    }

    private void renderShippingOptions() {
        if (layoutShippingOptions == null) return;
        layoutShippingOptions.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(this);

        int colorSelectedStroke = ContextCompat.getColor(this, R.color.primary_navy);
        int colorDefaultStroke = ContextCompat.getColor(this, R.color.border_default);
        int colorSelectedBg = ContextCompat.getColor(this, R.color.light_blue);
        int colorDefaultBg = ContextCompat.getColor(this, R.color.surface_white);
        int strokeSelectedPx = Math.round(getResources().getDisplayMetrics().density * 2f);
        int strokeDefaultPx = getResources().getDimensionPixelSize(R.dimen.stroke_thin);

        for (ShippingOption option : shippingOptions) {
            View itemView = inflater.inflate(R.layout.item_shipping_option, layoutShippingOptions, false);
            MaterialCardView card = itemView.findViewById(R.id.cardShippingOption);
            MaterialRadioButton rb = itemView.findViewById(R.id.rbShippingOption);
            TextView tvName = itemView.findViewById(R.id.tvShippingOptionName);
            TextView tvBadge = itemView.findViewById(R.id.tvShippingOptionBadge);
            TextView tvService = itemView.findViewById(R.id.tvShippingOptionService);
            TextView tvEstimate = itemView.findViewById(R.id.tvShippingOptionEstimate);
            TextView tvCost = itemView.findViewById(R.id.tvShippingOptionCost);

            boolean isSelected = selectedShippingOption != null
                    && selectedShippingOption.getCode().equals(option.getCode());

            tvName.setText(option.getName());
            tvEstimate.setText(getString(R.string.checkout_shipping_estimate,
                    OrderStatusHelper.formatShippingEtd(option.getEstimateDays())));
            tvCost.setText(ApiUtils.formatRupiah(option.getCost()));
            rb.setChecked(isSelected);

            String service = option.getService();
            if (tvService != null) {
                if (service != null && !service.isEmpty()) {
                    tvService.setText(getString(R.string.checkout_shipping_service, service));
                    tvService.setVisibility(View.VISIBLE);
                } else {
                    tvService.setVisibility(View.GONE);
                }
            }

            // Label "Perkiraan" hanya untuk tarif simulasi.
            if (tvBadge != null) {
                tvBadge.setVisibility(option.isSimulasi() ? View.VISIBLE : View.GONE);
            }

            card.setStrokeColor(isSelected ? colorSelectedStroke : colorDefaultStroke);
            card.setStrokeWidth(isSelected ? strokeSelectedPx : strokeDefaultPx);
            card.setCardBackgroundColor(isSelected ? colorSelectedBg : colorDefaultBg);

            card.setOnClickListener(v -> {
                if (selectedShippingOption == null || !selectedShippingOption.getCode().equals(option.getCode())) {
                    selectedShippingOption = option;
                    renderShippingOptions();
                    updatePriceSummaryUi();
                    updateSubmitButtonState();
                }
            });

            layoutShippingOptions.addView(itemView);
        }
    }

    private void updatePriceSummaryUi() {
        long shippingCost = selectedShippingOption != null ? selectedShippingOption.getCost() : 0L;
        long totalPay = cartSubtotal + shippingCost;

        if (tvCheckoutSubtotal != null) {
            tvCheckoutSubtotal.setText(ApiUtils.formatRupiah(cartSubtotal));
        }
        if (tvCheckoutShippingCost != null) {
            tvCheckoutShippingCost.setText(selectedShippingOption != null
                    ? ApiUtils.formatRupiah(shippingCost)
                    : "-");
        }
        if (tvCheckoutSummaryTotal != null) {
            tvCheckoutSummaryTotal.setText(ApiUtils.formatRupiah(totalPay));
        }
        if (tvCheckoutTotalPrice != null) {
            tvCheckoutTotalPrice.setText(ApiUtils.formatRupiah(totalPay));
        }
    }

    // ---------------- BUAT PESANAN (POST api/orders) ----------------

    private void validateAndSubmitOrder() {
        if (isSubmitting || cartItems.isEmpty()) return;

        tilRecipientName.setError(null);
        tilRecipientPhone.setError(null);
        tilShippingAddress.setError(null);
        if (tilDestination != null) tilDestination.setError(null);

        String name = etRecipientName.getText() != null ? etRecipientName.getText().toString().trim() : "";
        String phone = etRecipientPhone.getText() != null ? etRecipientPhone.getText().toString().trim() : "";
        String address = etShippingAddress.getText() != null ? etShippingAddress.getText().toString().trim() : "";

        if (name.length() < 2 || name.length() > 100) {
            tilRecipientName.setError(getString(R.string.checkout_err_name));
            etRecipientName.requestFocus();
            return;
        }
        if (phone.length() < 8 || phone.length() > 20 || !phone.matches("^\\+?[0-9]+$")) {
            tilRecipientPhone.setError(getString(R.string.checkout_err_phone));
            etRecipientPhone.requestFocus();
            return;
        }
        if (address.length() < 10 || address.length() > 500) {
            tilShippingAddress.setError(getString(R.string.checkout_err_address));
            etShippingAddress.requestFocus();
            return;
        }

        if (selectedShippingOption == null || !isShippingLoaded) {
            showInfoSnackbar(getString(R.string.checkout_err_courier));
            return;
        }

        // Opsi RajaOngkir (kode berformat "kurir:service") wajib disertai tujuan.
        if (selectedShippingOption.getCode().contains(":") && selectedDestination == null) {
            focusDestinationField(getString(R.string.checkout_destination_err_required));
            return;
        }

        String paymentMethod = resolveSelectedPaymentMethod();
        if (paymentMethod == null) {
            showInfoSnackbar(getString(R.string.checkout_err_payment));
            return;
        }

        submitOrder(name, phone, address, paymentMethod, selectedShippingOption.getCode());
    }

    private void focusDestinationField(@Nullable String message) {
        if (tilDestination != null) {
            tilDestination.setVisibility(View.VISIBLE);
            if (message != null) tilDestination.setError(message);
        }
        if (layoutDestinationSelected != null) layoutDestinationSelected.setVisibility(View.GONE);
        if (etDestination != null) {
            etDestination.requestFocus();
        }
        if (scrollCheckout instanceof androidx.core.widget.NestedScrollView && tilDestination != null) {
            final androidx.core.widget.NestedScrollView scroll = (androidx.core.widget.NestedScrollView) scrollCheckout;
            final View target = tilDestination;
            scroll.post(() -> scroll.smoothScrollTo(0, target.getTop()));
        }
    }

    @Nullable
    private String resolveSelectedPaymentMethod() {
        if (rgPaymentMethod == null) return null;
        int checkedId = rgPaymentMethod.getCheckedRadioButtonId();
        if (checkedId == R.id.rbTransferBank) return OrderStatusHelper.PAYMENT_TRANSFER_BANK;
        if (checkedId == R.id.rbEWallet) return OrderStatusHelper.PAYMENT_E_WALLET;
        if (checkedId == R.id.rbCod) return OrderStatusHelper.PAYMENT_COD;
        return null;
    }

    private void submitOrder(String name, String phone, String address, String paymentMethod, String courierCode) {
        if (isFinishing() || isDestroyed() || apiService == null) return;
        isSubmitting = true;
        updateSubmitButtonState();

        Map<String, Object> body = new HashMap<>();
        body.put("recipient_name", name);
        body.put("recipient_phone", phone);
        body.put("shipping_address", address);
        body.put("payment_method", paymentMethod);
        body.put("courier_code", courierCode);
        if (selectedDestination != null) {
            body.put("destination_id", selectedDestination.getId());
            body.put("destination_label", selectedDestination.getLabel());
        }

        if (createOrderCall != null) {
            createOrderCall.cancel();
        }
        createOrderCall = apiService.createOrder(body);
        createOrderCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                isSubmitting = false;
                updateSubmitButtonState();

                if (response.code() == 401) return;

                if (response.isSuccessful() && response.body() != null) {
                    int createdOrderId = 0;
                    try {
                        Map<String, Object> parsed = ApiUtils.readJson(response.body());
                        if (parsed != null && parsed.get("data") instanceof Map) {
                            @SuppressWarnings("unchecked")
                            Map<String, Object> orderData = (Map<String, Object>) parsed.get("data");
                            createdOrderId = ApiUtils.getInt(orderData, "id");
                        }
                    } catch (Exception e) {
                        if (BuildConfig.DEBUG) {
                            Log.e(TAG, "Parsing respons checkout gagal: " + e.getMessage());
                        }
                    }

                    Toast.makeText(CheckoutActivity.this, R.string.checkout_success_toast, Toast.LENGTH_SHORT).show();
                    Intent result = new Intent();
                    result.putExtra(EXTRA_CREATED_ORDER_ID, createdOrderId);
                    setResult(RESULT_OK, result);
                    finish();
                } else if (response.code() == 409) {
                    // Ongkir tidak bisa diverifikasi / stok berubah / keranjang kosong.
                    // Tampilkan pesan server, muat ulang opsi, dan kosongkan pilihan kurir.
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.getString(error, "message",
                            "Ongkir tidak bisa diverifikasi atau stok berubah. Silakan pilih ulang kurir.");
                    showInfoSnackbar(msg);
                    loadShippingOptions();
                } else if (response.code() == 400) {
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(error, "Data pesanan belum lengkap.");
                    // Bila server menolak karena tujuan wajib, arahkan fokus ke kolom tujuan.
                    if (msg.toLowerCase(java.util.Locale.US).contains("tujuan")) {
                        focusDestinationField(msg);
                    }
                    showInfoSnackbar(msg);
                } else {
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(error, "Gagal membuat pesanan (HTTP " + response.code() + ")");
                    showInfoSnackbar(msg);
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                isSubmitting = false;
                updateSubmitButtonState();
                showRetrySnackbar("Koneksi gagal, pesanan belum dibuat",
                        () -> submitOrder(name, phone, address, paymentMethod, courierCode));
            }
        });
    }

    @Override
    protected void onDestroy() {
        destinationHandler.removeCallbacks(destinationSearchRunnable);
        if (loadCartCall != null) {
            loadCartCall.cancel();
            loadCartCall = null;
        }
        if (loadShippingCall != null) {
            loadShippingCall.cancel();
            loadShippingCall = null;
        }
        if (createOrderCall != null) {
            createOrderCall.cancel();
            createOrderCall = null;
        }
        if (searchDestinationCall != null) {
            searchDestinationCall.cancel();
            searchDestinationCall = null;
        }
        dismissSnackbar();
        super.onDestroy();
    }
}
