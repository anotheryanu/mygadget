package com.mygadget.app;

import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;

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
import com.mygadget.app.adapters.OrderItemAdapter;
import com.mygadget.app.api.ApiClient;
import com.mygadget.app.api.ApiService;
import com.mygadget.app.utils.ApiUtils;
import com.mygadget.app.utils.InsetsHelper;
import com.mygadget.app.utils.OrderStatusHelper;
import com.mygadget.app.utils.TokenManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Layar Detail Pesanan (GET api/orders/{id}, POST api/orders/{id}/pay, POST api/orders/{id}/cancel).
 */
public class OrderDetailActivity extends AppCompatActivity {

    public static final String EXTRA_ORDER_ID = "extra_order_id";

    private static final String TAG = "DETAIL_PESANAN";

    private enum UiState { LOADING, CONTENT, ERROR }

    private View rootOrderDetail;
    private SwipeRefreshLayout swipeRefresh;
    private ProgressBar progressDetail;
    private View layoutError;
    private TextView tvError;
    private View layoutActions;

    private TextView tvOrderCode;
    private TextView tvOrderStatus;
    private TextView tvOrderDate;
    private TextView tvPaymentMethod;
    private View rowPaidAt;
    private TextView tvPaidAt;
    private TextView tvStatusNote;
    private TextView tvRecipientName;
    private TextView tvRecipientPhone;
    private TextView tvShippingAddress;
    private TextView tvTotalItems;
    private TextView tvGrandTotal;

    private MaterialButton btnPayOrder;
    private MaterialButton btnCancelOrder;
    private Snackbar activeSnackbar;

    private OrderItemAdapter itemAdapter;
    private final List<Map<String, Object>> orderItems = new ArrayList<>();

    private ApiService apiService;
    private Call<ResponseBody> detailCall;
    private Call<ResponseBody> actionCall;

    private int orderId = 0;
    private String currentStatus = "";
    private boolean hasLoadedContent = false;
    private boolean isActionRunning = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_order_detail);

        rootOrderDetail = findViewById(R.id.rootOrderDetail);
        MaterialToolbar toolbar = findViewById(R.id.toolbarOrderDetail);
        toolbar.setNavigationOnClickListener(v -> finish());
        InsetsHelper.setDarkStatusBarIcons(this, true);
        InsetsHelper.applyToolbarStatusBarInset(toolbar);

        swipeRefresh = findViewById(R.id.swipeRefreshOrderDetail);
        progressDetail = findViewById(R.id.progressOrderDetail);
        layoutError = findViewById(R.id.layoutOrderDetailError);
        tvError = findViewById(R.id.tvOrderDetailError);
        View btnRetry = findViewById(R.id.btnOrderDetailRetry);
        layoutActions = findViewById(R.id.layoutOrderDetailActions);

        InsetsHelper.applyBottomNavBarInset(layoutActions);
        InsetsHelper.applyBottomNavBarInset(findViewById(R.id.scrollOrderDetail));

        tvOrderCode = findViewById(R.id.tvDetailOrderCode);
        tvOrderStatus = findViewById(R.id.tvDetailOrderStatus);
        tvOrderDate = findViewById(R.id.tvDetailOrderDate);
        tvPaymentMethod = findViewById(R.id.tvDetailPaymentMethod);
        rowPaidAt = findViewById(R.id.rowDetailPaidAt);
        tvPaidAt = findViewById(R.id.tvDetailPaidAt);
        tvStatusNote = findViewById(R.id.tvDetailStatusNote);
        tvRecipientName = findViewById(R.id.tvDetailRecipientName);
        tvRecipientPhone = findViewById(R.id.tvDetailRecipientPhone);
        tvShippingAddress = findViewById(R.id.tvDetailShippingAddress);
        tvTotalItems = findViewById(R.id.tvDetailTotalItems);
        tvGrandTotal = findViewById(R.id.tvDetailGrandTotal);

        btnPayOrder = findViewById(R.id.btnPayOrder);
        btnCancelOrder = findViewById(R.id.btnCancelOrder);

        RecyclerView rvItems = findViewById(R.id.rvOrderDetailItems);
        rvItems.setLayoutManager(new LinearLayoutManager(this));
        itemAdapter = new OrderItemAdapter(this, orderItems);
        rvItems.setAdapter(itemAdapter);

        TokenManager tokenManager = new TokenManager(this);
        apiService = ApiClient.getClient(tokenManager).create(ApiService.class);

        orderId = getIntent().getIntExtra(EXTRA_ORDER_ID, 0);
        if (orderId <= 0) {
            showState(UiState.ERROR, "ID pesanan tidak valid.");
            return;
        }

        swipeRefresh.setColorSchemeResources(R.color.primary_navy, R.color.primary_blue);
        swipeRefresh.setOnRefreshListener(() -> loadOrderDetail(false));
        btnRetry.setOnClickListener(v -> loadOrderDetail(true));

        btnPayOrder.setOnClickListener(v -> {
            if (!isActionRunning) showPayConfirmDialog();
        });
        btnCancelOrder.setOnClickListener(v -> {
            if (!isActionRunning) showCancelConfirmDialog();
        });

        loadOrderDetail(true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        InsetsHelper.setDarkStatusBarIcons(this, true);
    }

    private void loadOrderDetail(boolean showFullLoader) {
        if (detailCall != null) {
            detailCall.cancel();
        }
        if (showFullLoader && !hasLoadedContent) {
            showState(UiState.LOADING, null);
        }

        detailCall = apiService.getOrderDetail(orderId);
        detailCall.enqueue(new Callback<ResponseBody>() {
            @Override
            @SuppressWarnings("unchecked")
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                swipeRefresh.setRefreshing(false);
                if (response.code() == 401) return;

                if (response.isSuccessful() && response.body() != null) {
                    try {
                        Map<String, Object> body = ApiUtils.readJson(response.body());
                        if (body != null && body.get("data") instanceof Map) {
                            bindOrderDetail((Map<String, Object>) body.get("data"));
                            hasLoadedContent = true;
                            showState(UiState.CONTENT, null);
                        } else {
                            handleLoadError(getString(R.string.error_generic));
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Gagal parse detail pesanan", e);
                        handleLoadError(getString(R.string.error_generic));
                    }
                } else {
                    Map<String, Object> err = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(err, "Gagal memuat detail pesanan (HTTP " + response.code() + ")");
                    handleLoadError(msg);
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                swipeRefresh.setRefreshing(false);
                Log.e(TAG, "Gagal koneksi detail pesanan: " + t.getMessage());
                handleLoadError(getString(R.string.error_network));
            }
        });
    }

    @SuppressWarnings("unchecked")
    private void bindOrderDetail(@NonNull Map<String, Object> order) {
        String orderCode = ApiUtils.getString(order, "order_code", "#" + orderId);
        currentStatus = ApiUtils.getString(order, "status", "");
        String createdAt = ApiUtils.getString(order, "created_at", "");
        String paidAt = ApiUtils.getString(order, "paid_at", "");
        String paymentMethod = ApiUtils.getString(order, "payment_method", "");
        String recipientName = ApiUtils.getString(order, "recipient_name", "-");
        String recipientPhone = ApiUtils.getString(order, "recipient_phone", "-");
        String shippingAddress = ApiUtils.getString(order, "shipping_address", "-");
        int totalItems = ApiUtils.getInt(order, "total_items");
        long totalPrice = ApiUtils.getLong(order, "total_price");

        tvOrderCode.setText(orderCode);
        OrderStatusHelper.applyStatusBadge(tvOrderStatus, currentStatus);
        tvOrderDate.setText(OrderStatusHelper.formatOrderDate(createdAt));
        tvPaymentMethod.setText(OrderStatusHelper.formatPaymentMethod(this, paymentMethod));

        if (!paidAt.trim().isEmpty()) {
            rowPaidAt.setVisibility(View.VISIBLE);
            tvPaidAt.setText(OrderStatusHelper.formatOrderDate(paidAt));
        } else {
            rowPaidAt.setVisibility(View.GONE);
        }

        tvRecipientName.setText(recipientName);
        tvRecipientPhone.setText(recipientPhone);
        tvShippingAddress.setText(shippingAddress);
        tvTotalItems.setText(getString(R.string.orders_item_count, Math.max(totalItems, 0)));
        tvGrandTotal.setText(ApiUtils.formatRupiah(totalPrice));

        orderItems.clear();
        Object rawItems = order.get("items");
        if (rawItems instanceof List) {
            for (Object obj : (List<?>) rawItems) {
                if (obj instanceof Map) {
                    orderItems.add((Map<String, Object>) obj);
                }
            }
        }
        itemAdapter.notifyDataSetChanged();

        updateActionVisibility();
    }

    private void updateActionVisibility() {
        boolean canAct = OrderStatusHelper.STATUS_WAITING.equals(currentStatus);
        layoutActions.setVisibility(canAct ? View.VISIBLE : View.GONE);
        if (canAct) {
            tvStatusNote.setVisibility(View.GONE);
        } else {
            tvStatusNote.setText(OrderStatusHelper.getFriendlyStatusNote(this, currentStatus));
            tvStatusNote.setVisibility(View.VISIBLE);
        }
    }

    private void showPayConfirmDialog() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.order_pay_confirm_title)
                .setMessage(R.string.order_pay_confirm_msg)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.order_pay_confirm_ok, (d, which) -> executePayOrder())
                .show();
    }

    private void showCancelConfirmDialog() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.order_cancel_confirm_title)
                .setMessage(R.string.order_cancel_confirm_msg)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.order_cancel_confirm_ok, (d, which) -> executeCancelOrder())
                .show();
    }

    private void executePayOrder() {
        if (isActionRunning) return;
        setActionLoading(true, true);

        if (actionCall != null) actionCall.cancel();
        actionCall = apiService.payOrder(orderId);
        actionCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                setActionLoading(false, true);
                if (response.code() == 401) return;

                if (response.isSuccessful()) {
                    showInfoSnackbar(getString(R.string.order_pay_success));
                    loadOrderDetail(false);
                } else {
                    Map<String, Object> err = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(err, "Pembayaran gagal (HTTP " + response.code() + ")");
                    showInfoSnackbar(msg);
                    if (response.code() >= 400 && response.code() < 500) {
                        loadOrderDetail(false);
                    }
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                setActionLoading(false, true);
                Log.e(TAG, "Gagal bayar pesanan: " + t.getMessage());
                showRetrySnackbar(getString(R.string.error_network), OrderDetailActivity.this::executePayOrder);
            }
        });
    }

    private void executeCancelOrder() {
        if (isActionRunning) return;
        setActionLoading(true, false);

        if (actionCall != null) actionCall.cancel();
        actionCall = apiService.cancelOrder(orderId);
        actionCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                setActionLoading(false, false);
                if (response.code() == 401) return;

                if (response.isSuccessful()) {
                    showInfoSnackbar(getString(R.string.order_cancel_success));
                    loadOrderDetail(false);
                } else {
                    Map<String, Object> err = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(err, "Pembatalan gagal (HTTP " + response.code() + ")");
                    showInfoSnackbar(msg);
                    if (response.code() >= 400 && response.code() < 500) {
                        loadOrderDetail(false);
                    }
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                setActionLoading(false, false);
                Log.e(TAG, "Gagal batal pesanan: " + t.getMessage());
                showRetrySnackbar(getString(R.string.error_network), OrderDetailActivity.this::executeCancelOrder);
            }
        });
    }

    private void setActionLoading(boolean loading, boolean isPayAction) {
        isActionRunning = loading;
        btnPayOrder.setEnabled(!loading);
        btnCancelOrder.setEnabled(!loading);
        if (loading) {
            if (isPayAction) {
                btnPayOrder.setText(R.string.order_action_processing);
            } else {
                btnCancelOrder.setText(R.string.order_action_processing);
            }
        } else {
            btnPayOrder.setText(R.string.order_action_pay);
            btnCancelOrder.setText(R.string.order_action_cancel);
        }
    }

    private void handleLoadError(String message) {
        if (!hasLoadedContent) {
            showState(UiState.ERROR, message);
        } else {
            showState(UiState.CONTENT, null);
        }
        showRetrySnackbar(message, () -> loadOrderDetail(!hasLoadedContent));
    }

    private void showState(UiState state, @Nullable String errorMessage) {
        progressDetail.setVisibility(state == UiState.LOADING ? View.VISIBLE : View.GONE);
        swipeRefresh.setVisibility(state == UiState.CONTENT ? View.VISIBLE : View.GONE);
        layoutError.setVisibility(state == UiState.ERROR ? View.VISIBLE : View.GONE);
        if (state == UiState.ERROR) {
            tvError.setText(errorMessage != null ? errorMessage : getString(R.string.error_network));
            layoutActions.setVisibility(View.GONE);
        } else if (state == UiState.LOADING) {
            layoutActions.setVisibility(View.GONE);
        }
    }

    private void showInfoSnackbar(String message) {
        if (rootOrderDetail == null) return;
        dismissSnackbar();
        activeSnackbar = Snackbar.make(rootOrderDetail, message, Snackbar.LENGTH_LONG);
        activeSnackbar.show();
    }

    private void showRetrySnackbar(String message, Runnable retryAction) {
        if (rootOrderDetail == null) return;
        dismissSnackbar();
        activeSnackbar = Snackbar.make(rootOrderDetail, message, Snackbar.LENGTH_LONG)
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
        if (detailCall != null) {
            detailCall.cancel();
            detailCall = null;
        }
        if (actionCall != null) {
            actionCall.cancel();
            actionCall = null;
        }
    }
}
