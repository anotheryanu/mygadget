package com.mygadget.app;

import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.snackbar.Snackbar;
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
    private TextView tvStatus;
    private TextView tvStatusNote;
    private MaterialButton btnAdvanceStatus;
    private Snackbar activeSnackbar;

    private ApiService apiService;
    private Call<ResponseBody> updateCall;

    private int orderId = 0;
    private String currentStatus = "";
    private String currentPaidVia = "";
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
        ((TextView) findViewById(R.id.tvAdminDetailGrandTotal)).setText(ApiUtils.formatRupiah(totalPrice));

        updateStatusUi();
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
        final String targetStatus;
        final int titleRes;
        final int msgRes;

        if (OrderStatusHelper.STATUS_PAID.equals(currentStatus)) {
            targetStatus = OrderStatusHelper.STATUS_SHIPPED;
            titleRes = R.string.admin_order_confirm_ship_title;
            msgRes = R.string.admin_order_confirm_ship_msg;
        } else if (OrderStatusHelper.STATUS_SHIPPED.equals(currentStatus)) {
            targetStatus = OrderStatusHelper.STATUS_DONE;
            titleRes = R.string.admin_order_confirm_complete_title;
            msgRes = R.string.admin_order_confirm_complete_msg;
        } else {
            return;
        }

        new AlertDialog.Builder(this)
                .setTitle(titleRes)
                .setMessage(msgRes)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.admin_order_confirm_ok, (d, which) -> executeStatusUpdate(targetStatus))
                .show();
    }

    private void executeStatusUpdate(@NonNull String targetStatus) {
        if (isUpdating) return;
        dismissSnackbar();
        setUpdating(true);

        Map<String, Object> body = new HashMap<>();
        body.put("status", targetStatus);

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
                            }
                        } catch (Exception ignored) {
                        }
                    }

                    currentStatus = updatedStatus;
                    setResult(RESULT_OK);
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
                showRetrySnackbar(getString(R.string.error_network), () -> executeStatusUpdate(targetStatus));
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
        if (updateCall != null) {
            updateCall.cancel();
            updateCall = null;
        }
    }
}
