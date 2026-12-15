package com.mygadget.app;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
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
import java.util.Locale;
import java.util.Map;

import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Layar Detail Pesanan:
 * GET api/orders/{id}, POST api/orders/{id}/midtrans, POST api/orders/{id}/payment-sync,
 * POST api/orders/{id}/pay (simulasi), dan POST api/orders/{id}/cancel.
 */
public class OrderDetailActivity extends AppCompatActivity {

    public static final String EXTRA_ORDER_ID = "extra_order_id";

    private static final String TAG = "DETAIL_PESANAN";

    private enum UiState { LOADING, CONTENT, ERROR }

    private enum ActionType { NONE, MIDTRANS, SIMULASI, CANCEL, COMPLETE }

    private View rootOrderDetail;
    private View layoutSyncBanner;
    private SwipeRefreshLayout swipeRefresh;
    private ProgressBar progressDetail;
    private View layoutError;
    private TextView tvError;
    private View layoutActions;
    private View groupWaitingActions;
    private View cardOrderTimeline;
    private LinearLayout containerOrderTimeline;
    private View cardCourierShipping;
    private TextView tvCourierName;
    private TextView tvTotalWeight;
    private TextView tvShippingFeeCard;
    private View rowDetailService;
    private TextView tvDetailService;
    private View rowDetailEtd;
    private TextView tvDetailEtd;
    private View rowDetailDestination;
    private TextView tvDetailDestination;
    private TextView tvDetailShippingSource;
    private View rowShippedAt;
    private TextView tvShippedAt;
    private TextView tvTrackingNumber;
    private MaterialButton btnCopyTrackingNumber;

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
    private TextView tvSubtotal;
    private TextView tvShippingCost;
    private TextView tvGrandTotal;
    private View cardOrderRefund;
    private TextView tvOrderRefundTotalRefunded;
    private TextView tvOrderRefundInfo;
    private MaterialButton btnOrderRequestRefund;
    private MaterialButton btnOrderViewRefunds;

    private MaterialButton btnPayMidtrans;
    private MaterialButton btnPayOrder;
    private MaterialButton btnCancelOrder;
    private MaterialButton btnCheckPaymentStatus;
    private MaterialButton btnCompleteOrder;
    private Snackbar activeSnackbar;
    private ActivityResultLauncher<Intent> paymentLauncher;
    private ActivityResultLauncher<Intent> refundLauncher;

    private OrderItemAdapter itemAdapter;
    private final List<Map<String, Object>> orderItems = new ArrayList<>();

    private ApiService apiService;
    private Call<ResponseBody> detailCall;
    private Call<ResponseBody> actionCall;
    private Call<ResponseBody> syncCall;

    private int orderId = 0;
    private String currentStatus = "";
    private String currentPaidVia = "";
    private String currentTrackingNumber = "";
    private boolean midtransPending = false;
    private boolean hasLoadedContent = false;
    private boolean isActionRunning = false;
    private boolean isSyncRunning = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_order_detail);

        rootOrderDetail = findViewById(R.id.rootOrderDetail);
        layoutSyncBanner = findViewById(R.id.layoutOrderSyncBanner);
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
        groupWaitingActions = findViewById(R.id.groupOrderWaitingActions);
        cardOrderTimeline = findViewById(R.id.cardOrderTimeline);
        containerOrderTimeline = findViewById(R.id.containerOrderTimeline);
        cardCourierShipping = findViewById(R.id.cardDetailCourierShipping);
        tvCourierName = findViewById(R.id.tvDetailCourierName);
        tvTotalWeight = findViewById(R.id.tvDetailTotalWeight);
        tvShippingFeeCard = findViewById(R.id.tvDetailShippingFeeCard);
        rowDetailService = findViewById(R.id.rowDetailService);
        tvDetailService = findViewById(R.id.tvDetailService);
        rowDetailEtd = findViewById(R.id.rowDetailEtd);
        tvDetailEtd = findViewById(R.id.tvDetailEtd);
        rowDetailDestination = findViewById(R.id.rowDetailDestination);
        tvDetailDestination = findViewById(R.id.tvDetailDestination);
        tvDetailShippingSource = findViewById(R.id.tvDetailShippingSource);
        rowShippedAt = findViewById(R.id.rowDetailShippedAt);
        tvShippedAt = findViewById(R.id.tvDetailShippedAt);
        tvTrackingNumber = findViewById(R.id.tvDetailTrackingNumber);
        btnCopyTrackingNumber = findViewById(R.id.btnCopyTrackingNumber);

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
        tvSubtotal = findViewById(R.id.tvDetailSubtotal);
        tvShippingCost = findViewById(R.id.tvDetailShippingCost);
        tvGrandTotal = findViewById(R.id.tvDetailGrandTotal);
        cardOrderRefund = findViewById(R.id.cardOrderRefund);
        tvOrderRefundTotalRefunded = findViewById(R.id.tvOrderRefundTotalRefunded);
        tvOrderRefundInfo = findViewById(R.id.tvOrderRefundInfo);
        btnOrderRequestRefund = findViewById(R.id.btnOrderRequestRefund);
        btnOrderViewRefunds = findViewById(R.id.btnOrderViewRefunds);

        btnPayMidtrans = findViewById(R.id.btnPayMidtrans);
        btnPayOrder = findViewById(R.id.btnPayOrder);
        btnCancelOrder = findViewById(R.id.btnCancelOrder);
        btnCheckPaymentStatus = findViewById(R.id.btnCheckPaymentStatus);
        btnCompleteOrder = findViewById(R.id.btnCompleteOrder);

        paymentLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (isFinishing() || isDestroyed()) return;
                    // Sinkronisasi selalu dijalankan setiap kembali dari layar WebView (apa pun hasilnya)
                    syncPaymentStatus();
                }
        );

        refundLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (result.getResultCode() == RESULT_OK) {
                        loadOrderDetail(false);
                    }
                }
        );

        if (btnOrderRequestRefund != null) {
            btnOrderRequestRefund.setOnClickListener(v -> {
                Intent intent = new Intent(OrderDetailActivity.this, RefundFormActivity.class);
                intent.putExtra(RefundFormActivity.EXTRA_ORDER_ID, orderId);
                refundLauncher.launch(intent);
            });
        }
        if (btnOrderViewRefunds != null) {
            btnOrderViewRefunds.setOnClickListener(v -> {
                Intent intent = new Intent(OrderDetailActivity.this, RefundListActivity.class);
                startActivity(intent);
            });
        }

        RecyclerView rvItems = findViewById(R.id.rvOrderDetailItems);
        rvItems.setLayoutManager(new LinearLayoutManager(this));
        itemAdapter = new OrderItemAdapter(this, orderItems);
        itemAdapter.setOnReviewItemClickListener((pid, pname) -> {
            Intent intent = new Intent(OrderDetailActivity.this, ReviewFormActivity.class);
            intent.putExtra(ReviewFormActivity.EXTRA_PRODUCT_ID, pid);
            intent.putExtra(ReviewFormActivity.EXTRA_PRODUCT_NAME, pname);
            startActivity(intent);
        });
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

        btnPayMidtrans.setOnClickListener(v -> {
            if (!isBusy()) executeMidtransPayment();
        });
        btnPayOrder.setOnClickListener(v -> {
            if (!isBusy()) showPayConfirmDialog();
        });
        btnCancelOrder.setOnClickListener(v -> {
            if (!isBusy()) showCancelConfirmDialog();
        });
        btnCheckPaymentStatus.setOnClickListener(v -> {
            if (!isBusy()) syncPaymentStatus();
        });
        btnCompleteOrder.setOnClickListener(v -> {
            if (!isBusy()) showCompleteConfirmDialog();
        });
        if (btnCopyTrackingNumber != null) {
            btnCopyTrackingNumber.setOnClickListener(v -> copyTrackingNumber());
        }

        loadOrderDetail(true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        InsetsHelper.setDarkStatusBarIcons(this, true);
    }

    private boolean isBusy() {
        return isActionRunning || isSyncRunning;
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
        currentPaidVia = ApiUtils.getString(order, "paid_via", "");
        midtransPending = Boolean.TRUE.equals(order.get("midtrans_pending"));
        String createdAt = ApiUtils.getString(order, "created_at", "");
        String paidAt = ApiUtils.getString(order, "paid_at", "");
        String paymentMethod = ApiUtils.getString(order, "payment_method", "");
        String recipientName = ApiUtils.getString(order, "recipient_name", "-");
        String recipientPhone = ApiUtils.getString(order, "recipient_phone", "-");
        String shippingAddress = ApiUtils.getString(order, "shipping_address", "-");
        int totalItems = ApiUtils.getInt(order, "total_items");
        long totalPrice = ApiUtils.getLong(order, "total_price");
        long subtotal = order.containsKey("subtotal") ? ApiUtils.getLong(order, "subtotal") : totalPrice;
        long shippingCost = ApiUtils.getLong(order, "shipping_cost");
        String courierName = ApiUtils.getString(order, "shipping_courier_name", "").trim();
        int totalWeightGram = ApiUtils.getInt(order, "total_weight_gram");
        String trackingNumber = ApiUtils.getString(order, "tracking_number", "").trim();
        String shippedAt = ApiUtils.getString(order, "shipped_at", "").trim();
        // Revisi 6: field ongkir RajaOngkir (bisa null pada pesanan lama).
        String shippingService = ApiUtils.getString(order, "shipping_service", "").trim();
        String shippingEtd = ApiUtils.getString(order, "shipping_etd", "").trim();
        String shippingSource = ApiUtils.getString(order, "shipping_source", "").trim();
        String destinationLabel = ApiUtils.getString(order, "shipping_destination_label", "").trim();
        currentTrackingNumber = trackingNumber;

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

        // Kartu Pengiriman: disembunyikan untuk pesanan lama tanpa kurir
        if (cardCourierShipping != null) {
            if (!courierName.isEmpty()) {
                cardCourierShipping.setVisibility(View.VISIBLE);
                tvCourierName.setText(OrderStatusHelper.formatCourierWithService(courierName, shippingService));
                tvTotalWeight.setText(OrderStatusHelper.formatWeight(totalWeightGram));
                tvShippingFeeCard.setText(ApiUtils.formatRupiah(shippingCost));

                // Revisi 6: layanan, estimasi, tujuan, dan sumber tarif (semua null-safe).
                if (rowDetailService != null) {
                    if (!shippingService.isEmpty()) {
                        tvDetailService.setText(shippingService);
                        rowDetailService.setVisibility(View.VISIBLE);
                    } else {
                        rowDetailService.setVisibility(View.GONE);
                    }
                }
                if (rowDetailEtd != null) {
                    if (!shippingEtd.isEmpty()) {
                        tvDetailEtd.setText(OrderStatusHelper.formatShippingEtd(shippingEtd));
                        rowDetailEtd.setVisibility(View.VISIBLE);
                    } else {
                        rowDetailEtd.setVisibility(View.GONE);
                    }
                }
                if (rowDetailDestination != null) {
                    if (!destinationLabel.isEmpty()) {
                        tvDetailDestination.setText(destinationLabel);
                        rowDetailDestination.setVisibility(View.VISIBLE);
                    } else {
                        rowDetailDestination.setVisibility(View.GONE);
                    }
                }
                if (tvDetailShippingSource != null) {
                    if (!shippingSource.isEmpty()) {
                        tvDetailShippingSource.setText(
                                OrderStatusHelper.getShippingSourceLabel(this, shippingSource));
                        tvDetailShippingSource.setVisibility(View.VISIBLE);
                    } else {
                        tvDetailShippingSource.setVisibility(View.GONE);
                    }
                }

                if (!shippedAt.isEmpty()) {
                    rowShippedAt.setVisibility(View.VISIBLE);
                    tvShippedAt.setText(OrderStatusHelper.formatOrderDate(shippedAt));
                } else {
                    rowShippedAt.setVisibility(View.GONE);
                }

                if (!trackingNumber.isEmpty()) {
                    tvTrackingNumber.setText(trackingNumber);
                    tvTrackingNumber.setTextColor(ContextCompat.getColor(this, R.color.primary_navy));
                    tvTrackingNumber.setTypeface(null, Typeface.BOLD);
                    btnCopyTrackingNumber.setVisibility(View.VISIBLE);
                } else {
                    tvTrackingNumber.setText(R.string.order_detail_tracking_empty);
                    tvTrackingNumber.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
                    tvTrackingNumber.setTypeface(null, Typeface.NORMAL);
                    btnCopyTrackingNumber.setVisibility(View.GONE);
                }
            } else {
                cardCourierShipping.setVisibility(View.GONE);
            }
        }

        tvRecipientName.setText(recipientName);
        tvRecipientPhone.setText(recipientPhone);
        tvShippingAddress.setText(shippingAddress);
        tvTotalItems.setText(getString(R.string.orders_item_count, Math.max(totalItems, 0)));
        if (tvSubtotal != null) {
            tvSubtotal.setText(ApiUtils.formatRupiah(subtotal));
        }
        if (tvShippingCost != null) {
            tvShippingCost.setText(ApiUtils.formatRupiah(shippingCost));
        }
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
        itemAdapter.setAllowReview(OrderStatusHelper.STATUS_DONE.equals(currentStatus));
        itemAdapter.notifyDataSetChanged();

        renderStatusTimeline(order.get("status_history"));
        bindRefundInfo(order.get("refund_info"));
        updateActionVisibility();
    }

    @SuppressWarnings("unchecked")
    private void bindRefundInfo(@Nullable Object rawRefundInfo) {
        if (cardOrderRefund == null) return;
        if (!OrderStatusHelper.STATUS_DONE.equals(currentStatus) || !(rawRefundInfo instanceof Map)) {
            cardOrderRefund.setVisibility(View.GONE);
            return;
        }

        Map<String, Object> refundInfo = (Map<String, Object>) rawRefundInfo;
        boolean refundable = Boolean.TRUE.equals(refundInfo.get("refundable"));
        boolean hasPending = Boolean.TRUE.equals(refundInfo.get("has_pending"));
        long totalRefunded = ApiUtils.getLong(refundInfo, "total_refunded");
        String deadline = ApiUtils.getString(refundInfo, "deadline", "").trim();

        boolean hasAnyRefundableItem = false;
        for (Map<String, Object> item : orderItems) {
            if (ApiUtils.getInt(item, "refundable_qty") > 0) {
                hasAnyRefundableItem = true;
                break;
            }
        }

        cardOrderRefund.setVisibility(View.VISIBLE);

        if (totalRefunded > 0) {
            tvOrderRefundTotalRefunded.setText(getString(
                    R.string.order_refund_total_refunded, ApiUtils.formatRupiah(totalRefunded)));
            tvOrderRefundTotalRefunded.setVisibility(View.VISIBLE);
        } else {
            tvOrderRefundTotalRefunded.setVisibility(View.GONE);
        }

        if (refundable) {
            if (!deadline.isEmpty()) {
                tvOrderRefundInfo.setText(getString(
                        R.string.order_refund_deadline, OrderStatusHelper.formatOrderDate(deadline)));
                tvOrderRefundInfo.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
                tvOrderRefundInfo.setVisibility(View.VISIBLE);
            } else {
                tvOrderRefundInfo.setVisibility(View.GONE);
            }
            btnOrderRequestRefund.setVisibility(View.VISIBLE);
            btnOrderViewRefunds.setVisibility(totalRefunded > 0 ? View.VISIBLE : View.GONE);
        } else if (hasPending) {
            tvOrderRefundInfo.setText(R.string.order_refund_pending_note);
            tvOrderRefundInfo.setTextColor(ContextCompat.getColor(this, R.color.status_warning_text));
            tvOrderRefundInfo.setVisibility(View.VISIBLE);
            btnOrderRequestRefund.setVisibility(View.GONE);
            btnOrderViewRefunds.setVisibility(View.VISIBLE);
        } else {
            tvOrderRefundInfo.setText(hasAnyRefundableItem
                    ? R.string.order_refund_expired_note
                    : R.string.order_refund_all_refunded_note);
            tvOrderRefundInfo.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
            tvOrderRefundInfo.setVisibility(View.VISIBLE);
            btnOrderRequestRefund.setVisibility(View.GONE);
            btnOrderViewRefunds.setVisibility(totalRefunded > 0 ? View.VISIBLE : View.GONE);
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

    /** Merender daftar vertikal timeline Lacak Pesanan (lama di atas, terbaru/saat ini di bawah). */
    @SuppressWarnings("unchecked")
    private void renderStatusTimeline(@Nullable Object rawHistory) {
        containerOrderTimeline.removeAllViews();
        if (!(rawHistory instanceof List)) {
            cardOrderTimeline.setVisibility(View.GONE);
            return;
        }

        List<Map<String, Object>> history = new ArrayList<>();
        for (Object obj : (List<?>) rawHistory) {
            if (obj instanceof Map) {
                history.add((Map<String, Object>) obj);
            }
        }

        if (history.isEmpty()) {
            cardOrderTimeline.setVisibility(View.GONE);
            return;
        }

        LayoutInflater inflater = LayoutInflater.from(this);
        int count = history.size();
        for (int i = 0; i < count; i++) {
            Map<String, Object> entry = history.get(i);
            boolean isFirst = (i == 0);
            boolean isLast = (i == count - 1);

            View row = inflater.inflate(R.layout.item_order_timeline, containerOrderTimeline, false);
            View lineTop = row.findViewById(R.id.viewTimelineLineTop);
            View dot = row.findViewById(R.id.viewTimelineDot);
            View lineBottom = row.findViewById(R.id.viewTimelineLineBottom);
            View layoutText = row.findViewById(R.id.layoutTimelineText);
            TextView tvRowStatus = row.findViewById(R.id.tvTimelineStatus);
            TextView tvCurrentBadge = row.findViewById(R.id.tvTimelineCurrentBadge);
            TextView tvRowTime = row.findViewById(R.id.tvTimelineTime);
            TextView tvRowNote = row.findViewById(R.id.tvTimelineNote);

            lineTop.setVisibility(isFirst ? View.INVISIBLE : View.VISIBLE);
            lineBottom.setVisibility(isLast ? View.INVISIBLE : View.VISIBLE);

            String entryStatus = ApiUtils.getString(entry, "status", "");
            String entryActor = ApiUtils.getString(entry, "actor_role", "");
            String entryTime = ApiUtils.getString(entry, "created_at", "");
            String entryNote = ApiUtils.getString(entry, "note", "").trim();

            tvRowStatus.setText(OrderStatusHelper.getStatusLabel(this, entryStatus));

            if (isLast) {
                dot.setBackgroundResource(R.drawable.bg_timeline_dot_active);
                tvRowStatus.setTextColor(ContextCompat.getColor(this, R.color.primary_navy));
                tvRowStatus.setTypeface(null, Typeface.BOLD);
                tvCurrentBadge.setVisibility(View.VISIBLE);
                layoutText.setPadding(0, 0, 0, 0);
            } else {
                dot.setBackgroundResource(R.drawable.bg_timeline_dot_inactive);
                tvRowStatus.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
                tvRowStatus.setTypeface(null, Typeface.NORMAL);
                tvCurrentBadge.setVisibility(View.GONE);
            }

            String formattedTime = OrderStatusHelper.formatOrderDate(entryTime);
            String formattedActor = OrderStatusHelper.formatActorRole(this, entryActor);
            if (!formattedActor.isEmpty()) {
                tvRowTime.setText(getString(R.string.order_timeline_time_actor, formattedTime, formattedActor));
            } else {
                tvRowTime.setText(formattedTime);
            }

            if (!entryNote.isEmpty()) {
                tvRowNote.setText(entryNote);
                tvRowNote.setVisibility(View.VISIBLE);
            } else {
                tvRowNote.setVisibility(View.GONE);
            }

            containerOrderTimeline.addView(row);
        }

        cardOrderTimeline.setVisibility(View.VISIBLE);
    }

    private void updateActionVisibility() {
        boolean isWaiting = OrderStatusHelper.STATUS_WAITING.equals(currentStatus);
        boolean isShipped = OrderStatusHelper.STATUS_SHIPPED.equals(currentStatus);

        layoutActions.setVisibility((isWaiting || isShipped) ? View.VISIBLE : View.GONE);
        groupWaitingActions.setVisibility(isWaiting ? View.VISIBLE : View.GONE);
        btnCheckPaymentStatus.setVisibility((isWaiting && midtransPending) ? View.VISIBLE : View.GONE);
        btnCompleteOrder.setVisibility(isShipped ? View.VISIBLE : View.GONE);

        if (isWaiting) {
            tvStatusNote.setVisibility(View.GONE);
        } else {
            tvStatusNote.setText(OrderStatusHelper.getFriendlyStatusNote(this, currentStatus, currentPaidVia));
            tvStatusNote.setVisibility(View.VISIBLE);
        }
        if (isWaiting || isShipped) {
            updateButtonsEnabled();
        }
    }

    // ---------------- BAYAR DENGAN MIDTRANS (No. 26) ----------------

    private void executeMidtransPayment() {
        if (isBusy()) return;
        dismissSnackbar();
        setActionLoading(true, ActionType.MIDTRANS);

        if (actionCall != null) actionCall.cancel();
        actionCall = apiService.createMidtransPayment(orderId);
        actionCall.enqueue(new Callback<ResponseBody>() {
            @Override
            @SuppressWarnings("unchecked")
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                setActionLoading(false, ActionType.NONE);
                if (response.code() == 401) return;

                if (response.isSuccessful() && response.body() != null) {
                    try {
                        Map<String, Object> body = ApiUtils.readJson(response.body());
                        String redirectUrl = "";
                        if (body != null && body.get("data") instanceof Map) {
                            Map<String, Object> data = (Map<String, Object>) body.get("data");
                            redirectUrl = ApiUtils.getString(data, "redirect_url", "").trim();
                        }
                        if (redirectUrl.toLowerCase(Locale.US).startsWith("https://")) {
                            Intent intent = new Intent(OrderDetailActivity.this, PaymentWebViewActivity.class);
                            intent.putExtra(PaymentWebViewActivity.EXTRA_REDIRECT_URL, redirectUrl);
                            intent.putExtra(PaymentWebViewActivity.EXTRA_ORDER_ID, orderId);
                            paymentLauncher.launch(intent);
                        } else {
                            showInfoSnackbar(getString(R.string.payment_invalid_url));
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Gagal parse respons Midtrans", e);
                        showInfoSnackbar(getString(R.string.error_generic));
                    }
                } else {
                    int code = response.code();
                    Map<String, Object> err = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(err, "Gagal menyiapkan pembayaran Midtrans (HTTP " + code + ")");
                    if (code == 503 || code == 502) {
                        showInfoSnackbar(getString(R.string.order_midtrans_fallback_hint, msg));
                    } else {
                        showInfoSnackbar(msg);
                        if (code == 409) {
                            loadOrderDetail(false);
                        }
                    }
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                setActionLoading(false, ActionType.NONE);
                Log.e(TAG, "Gagal koneksi Midtrans: " + t.getMessage());
                showRetrySnackbar(getString(R.string.error_network), OrderDetailActivity.this::executeMidtransPayment);
            }
        });
    }

    // ---------------- SINKRONISASI STATUS PEMBAYARAN (No. 27) ----------------

    private void syncPaymentStatus() {
        // Cegah permintaan sinkronisasi tumpang-tindih (maksimal satu sync aktif pada satu waktu)
        if (isSyncRunning) return;
        isSyncRunning = true;
        layoutSyncBanner.setVisibility(View.VISIBLE);
        updateButtonsEnabled();

        if (syncCall != null) syncCall.cancel();
        syncCall = apiService.syncPayment(orderId);
        syncCall.enqueue(new Callback<ResponseBody>() {
            @Override
            @SuppressWarnings("unchecked")
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                isSyncRunning = false;
                layoutSyncBanner.setVisibility(View.GONE);
                updateButtonsEnabled();
                if (response.code() == 401) return;

                if (response.isSuccessful() && response.body() != null) {
                    String paymentState = "";
                    try {
                        Map<String, Object> body = ApiUtils.readJson(response.body());
                        if (body != null && body.get("data") instanceof Map) {
                            Map<String, Object> data = (Map<String, Object>) body.get("data");
                            paymentState = ApiUtils.getString(data, "payment_state", "").trim().toLowerCase(Locale.US);
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Gagal parse respons payment-sync", e);
                    }

                    loadOrderDetail(false);
                    switch (paymentState) {
                        case "paid":
                            showInfoSnackbar(getString(R.string.order_sync_paid));
                            break;
                        case "pending":
                            showInfoSnackbar(getString(R.string.order_sync_pending));
                            break;
                        case "failed":
                            showInfoSnackbar(getString(R.string.order_sync_failed));
                            break;
                        default:
                            showInfoSnackbar(getString(R.string.order_sync_unknown));
                            break;
                    }
                } else {
                    int code = response.code();
                    Map<String, Object> err = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(err, "Gagal memeriksa pembayaran (HTTP " + code + ")");
                    if (code >= 400 && code < 500) {
                        showInfoSnackbar(msg);
                        loadOrderDetail(false);
                    } else {
                        showRetrySnackbar(msg, OrderDetailActivity.this::syncPaymentStatus);
                    }
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                isSyncRunning = false;
                layoutSyncBanner.setVisibility(View.GONE);
                updateButtonsEnabled();
                Log.e(TAG, "Gagal koneksi payment-sync: " + t.getMessage());
                showRetrySnackbar(getString(R.string.error_network), OrderDetailActivity.this::syncPaymentStatus);
            }
        });
    }

    // ---------------- BAYAR SIMULASI (No. 24) & BATAL (No. 25) ----------------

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
        if (isBusy()) return;
        setActionLoading(true, ActionType.SIMULASI);

        if (actionCall != null) actionCall.cancel();
        actionCall = apiService.payOrder(orderId);
        actionCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                setActionLoading(false, ActionType.NONE);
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
                setActionLoading(false, ActionType.NONE);
                Log.e(TAG, "Gagal bayar pesanan: " + t.getMessage());
                showRetrySnackbar(getString(R.string.error_network), OrderDetailActivity.this::executePayOrder);
            }
        });
    }

    private void executeCancelOrder() {
        if (isBusy()) return;
        setActionLoading(true, ActionType.CANCEL);

        if (actionCall != null) actionCall.cancel();
        actionCall = apiService.cancelOrder(orderId);
        actionCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                setActionLoading(false, ActionType.NONE);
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
                setActionLoading(false, ActionType.NONE);
                Log.e(TAG, "Gagal batal pesanan: " + t.getMessage());
                showRetrySnackbar(getString(R.string.error_network), OrderDetailActivity.this::executeCancelOrder);
            }
        });
    }

    // ---------------- PESANAN DITERIMA (No. 30) ----------------

    private void showCompleteConfirmDialog() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.order_complete_confirm_title)
                .setMessage(R.string.order_complete_confirm_msg)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.order_complete_confirm_ok, (d, which) -> executeCompleteOrder())
                .show();
    }

    private void executeCompleteOrder() {
        if (isBusy()) return;
        dismissSnackbar();
        setActionLoading(true, ActionType.COMPLETE);

        if (actionCall != null) actionCall.cancel();
        actionCall = apiService.completeOrder(orderId);
        actionCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                setActionLoading(false, ActionType.NONE);
                if (response.code() == 401) return;

                if (response.isSuccessful()) {
                    showInfoSnackbar(getString(R.string.order_complete_success));
                    loadOrderDetail(false);
                } else {
                    Map<String, Object> err = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(err, "Gagal menyelesaikan pesanan (HTTP " + response.code() + ")");
                    showInfoSnackbar(msg);
                    if (response.code() >= 400 && response.code() < 500) {
                        loadOrderDetail(false);
                    }
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                setActionLoading(false, ActionType.NONE);
                Log.e(TAG, "Gagal konfirmasi pesanan diterima: " + t.getMessage());
                showRetrySnackbar(getString(R.string.error_network), OrderDetailActivity.this::executeCompleteOrder);
            }
        });
    }

    private void setActionLoading(boolean loading, ActionType type) {
        isActionRunning = loading;
        updateButtonsEnabled();
        if (loading) {
            if (type == ActionType.MIDTRANS) {
                btnPayMidtrans.setText(R.string.order_action_pay_midtrans_loading);
            } else if (type == ActionType.SIMULASI) {
                btnPayOrder.setText(R.string.order_action_processing);
            } else if (type == ActionType.CANCEL) {
                btnCancelOrder.setText(R.string.order_action_processing);
            } else if (type == ActionType.COMPLETE) {
                btnCompleteOrder.setText(R.string.order_action_processing);
            }
        } else {
            btnPayMidtrans.setText(R.string.order_action_pay_midtrans);
            btnPayOrder.setText(R.string.order_action_pay_simulation);
            btnCancelOrder.setText(R.string.order_action_cancel);
            btnCompleteOrder.setText(R.string.order_action_complete);
        }
    }

    private void updateButtonsEnabled() {
        boolean enabled = !isBusy();
        btnPayMidtrans.setEnabled(enabled);
        btnPayOrder.setEnabled(enabled);
        btnCancelOrder.setEnabled(enabled);
        btnCheckPaymentStatus.setEnabled(enabled);
        btnCompleteOrder.setEnabled(enabled);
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
        if (syncCall != null) {
            syncCall.cancel();
            syncCall = null;
        }
    }
}
