package com.mygadget.app;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.mygadget.app.adapters.OrderItemAdapter;
import com.mygadget.app.api.ApiClient;
import com.mygadget.app.api.ApiService;
import com.mygadget.app.utils.ApiUtils;
import com.mygadget.app.utils.InsetsHelper;
import com.mygadget.app.utils.OrderStatusHelper;
import com.mygadget.app.utils.TokenManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Layar Detail Pesanan khusus Admin:
 * menerima JSON pesanan dari AdminOrdersActivity (tanpa endpoint detail admin terpisah)
 * dan memajukan status satu langkah melalui PUT api/admin/orders/{id}/status.
 */
public class AdminOrderDetailActivity extends AppCompatActivity {

    public static final String EXTRA_ORDER_JSON = "extra_order_json";
    public static final String EXTRA_CONFLICT_MESSAGE = "extra_conflict_message";

    private static final String TAG = "ADMIN_DETAIL_PESANAN";

    private View rootView;
    private View layoutActions;
    private View cardShipping;
    private TextView tvCourierName;
    private TextView tvTotalWeight;
    private TextView tvShippingFeeCard;
    private View rowService;
    private TextView tvService;
    private View rowEtd;
    private TextView tvEtd;
    private View rowDestination;
    private TextView tvDestination;
    private TextView tvShippingSource;
    private View rowShippedAt;
    private TextView tvShippedAt;
    private TextView tvTrackingNumber;
    private MaterialButton btnCopyTracking;
    private TextView tvSubtotal;
    private TextView tvShippingCost;
    private TextView tvGrandTotal;
    private TextView tvStatus;
    private TextView tvStatusNote;
    private MaterialButton btnAdvanceStatus;
    private Snackbar activeSnackbar;

    private ApiService apiService;
    private Call<ResponseBody> detailCall;
    private Call<ResponseBody> updateCall;

    private int orderId = 0;
    private String currentStatus = "";
    private String currentPaidVia = "";
    private String currentCourierName = "";
    private String currentShippingService = "";
    private String currentShippingEtd = "";
    private String currentShippingSource = "";
    private String currentDestinationLabel = "";
    private int currentTotalWeightGram = 0;
    private long currentSubtotal = 0L;
    private long currentShippingCost = 0L;
    private long currentTotalPrice = 0L;
    private String currentTrackingNumber = "";
    private String currentShippedAt = "";
    private boolean isUpdating = false;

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

        setContentView(R.layout.activity_admin_order_detail);

        rootView = findViewById(R.id.rootAdminOrderDetail);
        MaterialToolbar toolbar = findViewById(R.id.toolbarAdminOrderDetail);
        toolbar.setNavigationOnClickListener(v -> finish());
        InsetsHelper.setDarkStatusBarIcons(this, true);
        InsetsHelper.applyToolbarStatusBarInset(toolbar);

        layoutActions = findViewById(R.id.layoutAdminOrderActions);
        InsetsHelper.applyBottomNavBarInset(layoutActions);
        InsetsHelper.applyBottomNavBarInset(findViewById(R.id.scrollAdminOrderDetail));

        cardShipping = findViewById(R.id.cardAdminDetailShipping);
        tvCourierName = findViewById(R.id.tvAdminDetailCourierName);
        tvTotalWeight = findViewById(R.id.tvAdminDetailTotalWeight);
        tvShippingFeeCard = findViewById(R.id.tvAdminDetailShippingFeeCard);
        rowService = findViewById(R.id.rowAdminDetailService);
        tvService = findViewById(R.id.tvAdminDetailService);
        rowEtd = findViewById(R.id.rowAdminDetailEtd);
        tvEtd = findViewById(R.id.tvAdminDetailEtd);
        rowDestination = findViewById(R.id.rowAdminDetailDestination);
        tvDestination = findViewById(R.id.tvAdminDetailDestination);
        tvShippingSource = findViewById(R.id.tvAdminDetailShippingSource);
        rowShippedAt = findViewById(R.id.rowAdminDetailShippedAt);
        tvShippedAt = findViewById(R.id.tvAdminDetailShippedAt);
        tvTrackingNumber = findViewById(R.id.tvAdminDetailTrackingNumber);
        btnCopyTracking = findViewById(R.id.btnAdminCopyTracking);
        tvSubtotal = findViewById(R.id.tvAdminDetailSubtotal);
        tvShippingCost = findViewById(R.id.tvAdminDetailShippingCost);
        tvGrandTotal = findViewById(R.id.tvAdminDetailGrandTotal);
        tvStatus = findViewById(R.id.tvAdminDetailStatus);
        tvStatusNote = findViewById(R.id.tvAdminDetailStatusNote);
        btnAdvanceStatus = findViewById(R.id.btnAdminAdvanceStatus);

        apiService = ApiClient.getClient(tokenManager).create(ApiService.class);

        String rawJson = getIntent().getStringExtra(EXTRA_ORDER_JSON);
        Map<String, Object> order = null;
        try {
            order = ApiUtils.parseJsonMap(rawJson);
        } catch (Exception e) {
            Log.e(TAG, "Gagal parse JSON pesanan admin", e);
        }

        if (order == null || ApiUtils.getInt(order, "id") <= 0) {
            Toast.makeText(this, R.string.error_generic, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        bindOrder(order);
        loadFullOrderDetail();

        if (btnCopyTracking != null) {
            btnCopyTracking.setOnClickListener(v -> copyTrackingNumber());
        }
        btnAdvanceStatus.setOnClickListener(v -> {
            if (!isUpdating) {
                confirmAdvanceStatus();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        InsetsHelper.setDarkStatusBarIcons(this, true);
    }

    @SuppressWarnings("unchecked")
    private void bindOrder(@NonNull Map<String, Object> order) {
        orderId = ApiUtils.getInt(order, "id");
        currentStatus = ApiUtils.getString(order, "status", "");
        currentPaidVia = ApiUtils.getString(order, "paid_via", "");

        String orderCode = ApiUtils.getString(order, "order_code", "#" + orderId);
        String createdAt = ApiUtils.getString(order, "created_at", "");
        String paidAt = ApiUtils.getString(order, "paid_at", "");
        String paymentMethod = ApiUtils.getString(order, "payment_method", "");
        String customerName = ApiUtils.getString(order, "customer_name", "-");
        String customerEmail = ApiUtils.getString(order, "customer_email", "-");
        String recipientName = ApiUtils.getString(order, "recipient_name", "-");
        String recipientPhone = ApiUtils.getString(order, "recipient_phone", "-");
        String shippingAddress = ApiUtils.getString(order, "shipping_address", "-");
        long totalPrice = ApiUtils.getLong(order, "total_price");
        long shippingCost = ApiUtils.getLong(order, "shipping_cost");
        long subtotal = order.containsKey("subtotal")
                ? ApiUtils.getLong(order, "subtotal")
                : Math.max(0L, totalPrice - shippingCost);
        currentTotalPrice = totalPrice;
        currentShippingCost = shippingCost;
        currentSubtotal = subtotal;
        currentCourierName = ApiUtils.getString(order, "shipping_courier_name", "").trim();
        currentTotalWeightGram = ApiUtils.getInt(order, "total_weight_gram");
        currentTrackingNumber = ApiUtils.getString(order, "tracking_number", "").trim();
        currentShippedAt = ApiUtils.getString(order, "shipped_at", "").trim();
        // Revisi 6: field ongkir RajaOngkir (null-safe untuk pesanan lama).
        currentShippingService = ApiUtils.getString(order, "shipping_service", "").trim();
        currentShippingEtd = ApiUtils.getString(order, "shipping_etd", "").trim();
        currentShippingSource = ApiUtils.getString(order, "shipping_source", "").trim();
        currentDestinationLabel = ApiUtils.getString(order, "shipping_destination_label", "").trim();

        ((TextView) findViewById(R.id.tvAdminDetailCode)).setText(orderCode);
        ((TextView) findViewById(R.id.tvAdminDetailDate)).setText(OrderStatusHelper.formatOrderDate(createdAt));
        ((TextView) findViewById(R.id.tvAdminDetailPaymentMethod))
                .setText(OrderStatusHelper.formatPaymentMethod(this, paymentMethod));

        View rowPaidVia = findViewById(R.id.rowAdminDetailPaidVia);
        TextView tvPaidVia = findViewById(R.id.tvAdminDetailPaidVia);
        if ("midtrans".equalsIgnoreCase(currentPaidVia)) {
            rowPaidVia.setVisibility(View.VISIBLE);
            tvPaidVia.setText(R.string.admin_order_paid_via_midtrans);
        } else if ("simulasi".equalsIgnoreCase(currentPaidVia)) {
            rowPaidVia.setVisibility(View.VISIBLE);
            tvPaidVia.setText(R.string.admin_order_paid_via_simulasi);
        } else {
            rowPaidVia.setVisibility(View.GONE);
        }

        View rowPaidAt = findViewById(R.id.rowAdminDetailPaidAt);
        TextView tvPaidAt = findViewById(R.id.tvAdminDetailPaidAt);
        if (!paidAt.trim().isEmpty()) {
            rowPaidAt.setVisibility(View.VISIBLE);
            tvPaidAt.setText(OrderStatusHelper.formatOrderDate(paidAt));
        } else {
            rowPaidAt.setVisibility(View.GONE);
        }

        ((TextView) findViewById(R.id.tvAdminDetailCustomerName)).setText(customerName);
        ((TextView) findViewById(R.id.tvAdminDetailCustomerEmail)).setText(customerEmail);
        ((TextView) findViewById(R.id.tvAdminDetailRecipientName)).setText(recipientName);
        ((TextView) findViewById(R.id.tvAdminDetailRecipientPhone)).setText(recipientPhone);
        ((TextView) findViewById(R.id.tvAdminDetailShippingAddress)).setText(shippingAddress);

        List<Map<String, Object>> items = new ArrayList<>();
        int computedItems = 0;
        Object rawItems = order.get("items");
        if (rawItems instanceof List) {
            for (Object obj : (List<?>) rawItems) {
                if (obj instanceof Map) {
                    Map<String, Object> itemMap = (Map<String, Object>) obj;
                    items.add(itemMap);
                    computedItems += ApiUtils.getInt(itemMap, "quantity");
                }
            }
        }
        int totalItems = ApiUtils.getInt(order, "total_items");
        if (totalItems <= 0) {
            totalItems = computedItems;
        }

        RecyclerView rvItems = findViewById(R.id.rvAdminDetailItems);
        rvItems.setLayoutManager(new LinearLayoutManager(this));
        rvItems.setAdapter(new OrderItemAdapter(this, items));

        ((TextView) findViewById(R.id.tvAdminDetailTotalItems))
                .setText(getString(R.string.orders_item_count, Math.max(totalItems, 0)));

        updateShippingAndPaymentUi();
        updateStatusUi();
    }

    /** Memuat detail lengkap dari GET api/orders/{id} (admin diizinkan) agar kurir, berat, subtotal, dan shipped_at lengkap. */
    private void loadFullOrderDetail() {
        if (orderId <= 0 || apiService == null) return;
        if (detailCall != null) {
            detailCall.cancel();
        }
        detailCall = apiService.getOrderDetail(orderId);
        detailCall.enqueue(new Callback<ResponseBody>() {
            @Override
            @SuppressWarnings("unchecked")
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                if (response.code() == 401 || !response.isSuccessful() || response.body() == null) return;

                try {
                    Map<String, Object> body = ApiUtils.readJson(response.body());
                    if (body != null && body.get("data") instanceof Map) {
                        Map<String, Object> data = (Map<String, Object>) body.get("data");
                        String serverStatus = ApiUtils.getString(data, "status", "").trim();
                        if (!serverStatus.isEmpty()) {
                            currentStatus = serverStatus;
                        }
                        String serverPaidVia = ApiUtils.getString(data, "paid_via", "").trim();
                        if (!serverPaidVia.isEmpty()) {
                            currentPaidVia = serverPaidVia;
                        }
                        currentTotalPrice = ApiUtils.getLong(data, "total_price");
                        currentShippingCost = ApiUtils.getLong(data, "shipping_cost");
                        currentSubtotal = data.containsKey("subtotal")
                                ? ApiUtils.getLong(data, "subtotal")
                                : currentTotalPrice;
                        currentCourierName = ApiUtils.getString(data, "shipping_courier_name", "").trim();
                        currentTotalWeightGram = ApiUtils.getInt(data, "total_weight_gram");
                        currentTrackingNumber = ApiUtils.getString(data, "tracking_number", "").trim();
                        currentShippedAt = ApiUtils.getString(data, "shipped_at", "").trim();
                        currentShippingService = ApiUtils.getString(data, "shipping_service", "").trim();
                        currentShippingEtd = ApiUtils.getString(data, "shipping_etd", "").trim();
                        currentShippingSource = ApiUtils.getString(data, "shipping_source", "").trim();
                        currentDestinationLabel = ApiUtils.getString(data, "shipping_destination_label", "").trim();

                        updateShippingAndPaymentUi();
                        updateStatusUi();
                    }
                } catch (Exception e) {
                    Log.e(TAG, "Gagal parse detail lengkap pesanan admin", e);
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                // Tetap tampilkan data awal dari EXTRA_ORDER_JSON jika pemuatan detail tambahan gagal
            }
        });
    }

    private void updateShippingAndPaymentUi() {
        if (cardShipping != null) {
            if (!currentCourierName.isEmpty() || !currentTrackingNumber.isEmpty()) {
                cardShipping.setVisibility(View.VISIBLE);
                tvCourierName.setText(currentCourierName.isEmpty()
                        ? "-"
                        : OrderStatusHelper.formatCourierWithService(currentCourierName, currentShippingService));
                tvTotalWeight.setText(OrderStatusHelper.formatWeight(currentTotalWeightGram));
                tvShippingFeeCard.setText(ApiUtils.formatRupiah(currentShippingCost));

                // Revisi 6: layanan, estimasi, tujuan, sumber tarif (null-safe).
                if (rowService != null) {
                    if (!currentShippingService.isEmpty()) {
                        tvService.setText(currentShippingService);
                        rowService.setVisibility(View.VISIBLE);
                    } else {
                        rowService.setVisibility(View.GONE);
                    }
                }
                if (rowEtd != null) {
                    if (!currentShippingEtd.isEmpty()) {
                        tvEtd.setText(OrderStatusHelper.formatShippingEtd(currentShippingEtd));
                        rowEtd.setVisibility(View.VISIBLE);
                    } else {
                        rowEtd.setVisibility(View.GONE);
                    }
                }
                if (rowDestination != null) {
                    if (!currentDestinationLabel.isEmpty()) {
                        tvDestination.setText(currentDestinationLabel);
                        rowDestination.setVisibility(View.VISIBLE);
                    } else {
                        rowDestination.setVisibility(View.GONE);
                    }
                }
                if (tvShippingSource != null) {
                    if (!currentShippingSource.isEmpty()) {
                        tvShippingSource.setText(
                                OrderStatusHelper.getShippingSourceLabel(this, currentShippingSource));
                        tvShippingSource.setVisibility(View.VISIBLE);
                    } else {
                        tvShippingSource.setVisibility(View.GONE);
                    }
                }

                if (!currentShippedAt.isEmpty()) {
                    rowShippedAt.setVisibility(View.VISIBLE);
                    tvShippedAt.setText(OrderStatusHelper.formatOrderDate(currentShippedAt));
                } else {
                    rowShippedAt.setVisibility(View.GONE);
                }

                if (!currentTrackingNumber.isEmpty()) {
                    tvTrackingNumber.setText(currentTrackingNumber);
                    tvTrackingNumber.setTextColor(ContextCompat.getColor(this, R.color.primary_navy));
                    tvTrackingNumber.setTypeface(null, Typeface.BOLD);
                    btnCopyTracking.setVisibility(View.VISIBLE);
                } else {
                    tvTrackingNumber.setText(R.string.order_detail_tracking_empty);
                    tvTrackingNumber.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
                    tvTrackingNumber.setTypeface(null, Typeface.NORMAL);
                    btnCopyTracking.setVisibility(View.GONE);
                }
            } else {
                cardShipping.setVisibility(View.GONE);
            }
        }

        if (tvSubtotal != null) {
            tvSubtotal.setText(ApiUtils.formatRupiah(currentSubtotal));
        }
        if (tvShippingCost != null) {
            tvShippingCost.setText(ApiUtils.formatRupiah(currentShippingCost));
        }
        if (tvGrandTotal != null) {
            tvGrandTotal.setText(ApiUtils.formatRupiah(currentTotalPrice));
        }
    }

    private void copyTrackingNumber() {
        if (currentTrackingNumber.isEmpty()) return;
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            ClipData clip = ClipData.newPlainText(getString(R.string.order_detail_tracking_label), currentTrackingNumber);
            clipboard.setPrimaryClip(clip);
            showInfoSnackbar(getString(R.string.order_tracking_copied));
        }
    }

    private void updateStatusUi() {
        OrderStatusHelper.applyStatusBadge(tvStatus, currentStatus);

        if (OrderStatusHelper.STATUS_PAID.equals(currentStatus)) {
            layoutActions.setVisibility(View.VISIBLE);
            btnAdvanceStatus.setText(R.string.admin_order_action_ship);
            btnAdvanceStatus.setEnabled(!isUpdating);
            tvStatusNote.setVisibility(View.GONE);
        } else if (OrderStatusHelper.STATUS_SHIPPED.equals(currentStatus)) {
            layoutActions.setVisibility(View.VISIBLE);
            btnAdvanceStatus.setText(R.string.admin_order_action_complete);
            btnAdvanceStatus.setEnabled(!isUpdating);
            tvStatusNote.setVisibility(View.GONE);
        } else if (OrderStatusHelper.STATUS_WAITING.equals(currentStatus)) {
            layoutActions.setVisibility(View.GONE);
            tvStatusNote.setText(R.string.admin_order_waiting_note);
            tvStatusNote.setVisibility(View.VISIBLE);
        } else {
            layoutActions.setVisibility(View.GONE);
            tvStatusNote.setText(OrderStatusHelper.getFriendlyStatusNote(this, currentStatus, currentPaidVia));
            tvStatusNote.setVisibility(View.VISIBLE);
        }
    }

    private void confirmAdvanceStatus() {
        if (OrderStatusHelper.STATUS_PAID.equals(currentStatus)) {
            showShipOrderDialog();
        } else if (OrderStatusHelper.STATUS_SHIPPED.equals(currentStatus)) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.admin_order_confirm_complete_title)
                    .setMessage(R.string.admin_order_confirm_complete_msg)
                    .setNegativeButton(R.string.action_cancel, null)
                    .setPositiveButton(R.string.admin_order_confirm_ok,
                            (d, which) -> executeStatusUpdate(OrderStatusHelper.STATUS_DONE, null))
                    .show();
        }
    }

    /** Dialog input Nomor Resi wajib saat admin mengubah status dari dibayar -> dikirim. */
    private void showShipOrderDialog() {
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_admin_ship_order, null);
        TextView tvCourier = dialogView.findViewById(R.id.tvDialogShipCourier);
        TextInputLayout tilTracking = dialogView.findViewById(R.id.tilDialogTrackingNumber);
        TextInputEditText etTracking = dialogView.findViewById(R.id.etDialogTrackingNumber);

        String courierDisplay = currentCourierName.isEmpty()
                ? "-"
                : OrderStatusHelper.formatCourierWithService(currentCourierName, currentShippingService);
        tvCourier.setText(getString(R.string.admin_ship_dialog_courier, courierDisplay));

        etTracking.setFilters(new InputFilter[]{
                new InputFilter.AllCaps(),
                new InputFilter.LengthFilter(30)
        });

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.admin_ship_dialog_title)
                .setView(dialogView)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.admin_ship_dialog_submit, null)
                .create();

        dialog.setOnShowListener(d -> {
            Button btnSubmit = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            btnSubmit.setEnabled(false);

            etTracking.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                }

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                }

                @Override
                public void afterTextChanged(Editable s) {
                    String raw = s != null ? s.toString().trim() : "";
                    boolean valid = OrderStatusHelper.isValidTrackingNumber(raw);
                    btnSubmit.setEnabled(valid);
                    if (raw.isEmpty() || valid) {
                        tilTracking.setError(null);
                    } else {
                        tilTracking.setError(getString(R.string.admin_ship_dialog_tracking_error));
                    }
                }
            });

            btnSubmit.setOnClickListener(v -> {
                String raw = etTracking.getText() != null ? etTracking.getText().toString().trim() : "";
                if (!OrderStatusHelper.isValidTrackingNumber(raw)) {
                    tilTracking.setError(getString(R.string.admin_ship_dialog_tracking_error));
                    return;
                }
                String upperTracking = raw.toUpperCase(Locale.US);
                dialog.dismiss();
                executeStatusUpdate(OrderStatusHelper.STATUS_SHIPPED, upperTracking);
            });
        });

        dialog.show();
    }

    private void executeStatusUpdate(@NonNull String targetStatus, @Nullable String trackingNumber) {
        if (isUpdating) return;
        dismissSnackbar();
        setUpdating(true);

        Map<String, Object> body = new HashMap<>();
        body.put("status", targetStatus);
        if (trackingNumber != null && !trackingNumber.trim().isEmpty()) {
            body.put("tracking_number", trackingNumber.trim());
        }

        if (updateCall != null) updateCall.cancel();
        updateCall = apiService.updateAdminOrderStatus(orderId, body);
        updateCall.enqueue(new Callback<ResponseBody>() {
            @Override
            @SuppressWarnings("unchecked")
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                setUpdating(false);

                if (response.code() == 401) return;
                if (response.code() == 403) {
                    redirectNonAdmin();
                    return;
                }

                if (response.isSuccessful()) {
                    String updatedStatus = targetStatus;
                    if (response.body() != null) {
                        try {
                            Map<String, Object> resMap = ApiUtils.readJson(response.body());
                            if (resMap != null && resMap.get("data") instanceof Map) {
                                Map<String, Object> data = (Map<String, Object>) resMap.get("data");
                                String serverStatus = ApiUtils.getString(data, "status", "");
                                if (!serverStatus.trim().isEmpty()) {
                                    updatedStatus = serverStatus.trim();
                                }
                                String serverTracking = ApiUtils.getString(data, "tracking_number", "").trim();
                                if (!serverTracking.isEmpty()) {
                                    currentTrackingNumber = serverTracking;
                                }
                                String serverShippedAt = ApiUtils.getString(data, "shipped_at", "").trim();
                                if (!serverShippedAt.isEmpty()) {
                                    currentShippedAt = serverShippedAt;
                                }
                            }
                        } catch (Exception ignored) {
                        }
                    }

                    currentStatus = updatedStatus;
                    if (OrderStatusHelper.STATUS_SHIPPED.equals(currentStatus)
                            && currentTrackingNumber.isEmpty()
                            && trackingNumber != null) {
                        currentTrackingNumber = trackingNumber.trim().toUpperCase(Locale.US);
                    }
                    setResult(RESULT_OK);
                    updateShippingAndPaymentUi();
                    updateStatusUi();

                    String statusLabel = OrderStatusHelper.STATUS_SHIPPED.equals(currentStatus)
                            ? getString(R.string.order_status_shipped)
                            : getString(R.string.order_status_done);
                    showInfoSnackbar(getString(R.string.admin_order_update_success, statusLabel));
                } else {
                    int code = response.code();
                    Map<String, Object> err = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(err, "Gagal memperbarui status (HTTP " + code + ")");

                    if (code == 409) {
                        // Status di server mungkin sudah berubah (oleh pelanggan/admin lain):
                        // kirim pesan ke layar daftar agar daftar langsung dimuat ulang.
                        Intent resultData = new Intent();
                        resultData.putExtra(EXTRA_CONFLICT_MESSAGE, msg);
                        setResult(RESULT_OK, resultData);
                        finish();
                    } else {
                        showInfoSnackbar(msg);
                    }
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                setUpdating(false);
                Log.e(TAG, "Gagal koneksi ubah status admin: " + t.getMessage());
                showRetrySnackbar(getString(R.string.error_network),
                        () -> executeStatusUpdate(targetStatus, trackingNumber));
            }
        });
    }

    private void setUpdating(boolean updating) {
        isUpdating = updating;
        btnAdvanceStatus.setEnabled(!updating);
        if (updating) {
            btnAdvanceStatus.setText(R.string.order_action_processing);
        } else {
            updateStatusUi();
        }
    }

    private void showInfoSnackbar(String message) {
        if (rootView == null) return;
        dismissSnackbar();
        activeSnackbar = Snackbar.make(rootView, message, Snackbar.LENGTH_LONG);
        activeSnackbar.show();
    }

    private void showRetrySnackbar(String message, Runnable retryAction) {
        if (rootView == null) return;
        dismissSnackbar();
        activeSnackbar = Snackbar.make(rootView, message, Snackbar.LENGTH_LONG)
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
        if (detailCall != null) {
            detailCall.cancel();
            detailCall = null;
        }
        if (updateCall != null) {
            updateCall.cancel();
            updateCall = null;
        }
    }
}
