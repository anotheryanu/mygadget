package com.mygadget.app;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.bumptech.glide.Glide;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.mygadget.app.api.ApiClient;
import com.mygadget.app.api.ApiService;
import com.mygadget.app.utils.ApiUtils;
import com.mygadget.app.utils.InsetsHelper;
import com.mygadget.app.utils.OrderStatusHelper;
import com.mygadget.app.utils.TokenManager;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Layar Detail Pengajuan Refund (GET api/refunds/{id}).
 * Dipakai bersama oleh pelanggan (hanya baca) dan admin (menampilkan info pelanggan + tombol Setujui/Tolak).
 */
public class RefundDetailActivity extends AppCompatActivity {

    public static final String EXTRA_REFUND_ID = "extra_refund_id";

    private static final String TAG = "DETAIL_REFUND";
    private static final int MIN_REJECT_NOTE_LENGTH = 5;

    private enum UiState { LOADING, CONTENT, ERROR }

    private View rootRefundDetail;
    private SwipeRefreshLayout swipeRefresh;
    private ProgressBar progressDetail;
    private View layoutError;
    private TextView tvError;

    private TextView tvRefundCode;
    private TextView tvRefundStatus;
    private TextView tvOrderCode;
    private TextView tvCreatedAt;
    private View sectionCustomer;
    private TextView tvCustomerName;
    private TextView tvCustomerEmail;
    private TextView tvReason;
    private TextView tvDesc;
    private View sectionEvidence;
    private ImageView imgEvidence;
    private LinearLayout containerItems;
    private TextView tvItemsAmount;
    private TextView tvShippingRefund;
    private TextView tvTotalRefund;
    private View cardAdminDecision;
    private TextView tvProcessedBy;
    private TextView tvProcessedAt;
    private TextView tvAdminNoteLabel;
    private TextView tvAdminNote;
    private View layoutAdminActions;
    private MaterialButton btnReject;
    private MaterialButton btnApprove;
    private Snackbar activeSnackbar;

    private ApiService apiService;
    private Call<ResponseBody> detailCall;
    private Call<ResponseBody> processCall;

    private int refundId = 0;
    private boolean isAdmin = false;
    private boolean isActionRunning = false;
    private String currentRefundCode = "";
    private String currentStatus = "";
    private long currentTotalRefund = 0L;
    private String currentEvidenceUrl = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_refund_detail);

        rootRefundDetail = findViewById(R.id.rootRefundDetail);
        MaterialToolbar toolbar = findViewById(R.id.toolbarRefundDetail);
        toolbar.setNavigationOnClickListener(v -> finish());
        InsetsHelper.setDarkStatusBarIcons(this, true);
        InsetsHelper.applyToolbarStatusBarInset(toolbar);

        swipeRefresh = findViewById(R.id.swipeRefreshRefundDetail);
        progressDetail = findViewById(R.id.progressRefundDetail);
        layoutError = findViewById(R.id.layoutRefundDetailError);
        tvError = findViewById(R.id.tvRefundDetailError);
        View btnRetry = findViewById(R.id.btnRefundDetailRetry);

        tvRefundCode = findViewById(R.id.tvRefundDetailCode);
        tvRefundStatus = findViewById(R.id.tvRefundDetailStatus);
        tvOrderCode = findViewById(R.id.tvRefundDetailOrderCode);
        tvCreatedAt = findViewById(R.id.tvRefundDetailCreatedAt);
        sectionCustomer = findViewById(R.id.sectionRefundCustomer);
        tvCustomerName = findViewById(R.id.tvRefundDetailCustomerName);
        tvCustomerEmail = findViewById(R.id.tvRefundDetailCustomerEmail);
        tvReason = findViewById(R.id.tvRefundDetailReason);
        tvDesc = findViewById(R.id.tvRefundDetailDesc);
        sectionEvidence = findViewById(R.id.sectionRefundEvidence);
        imgEvidence = findViewById(R.id.imgRefundDetailEvidence);
        containerItems = findViewById(R.id.containerRefundDetailItems);
        tvItemsAmount = findViewById(R.id.tvRefundDetailItemsAmount);
        tvShippingRefund = findViewById(R.id.tvRefundDetailShipping);
        tvTotalRefund = findViewById(R.id.tvRefundDetailTotal);
        cardAdminDecision = findViewById(R.id.cardRefundAdminDecision);
        tvProcessedBy = findViewById(R.id.tvRefundDetailProcessedBy);
        tvProcessedAt = findViewById(R.id.tvRefundDetailProcessedAt);
        tvAdminNoteLabel = findViewById(R.id.tvRefundDetailAdminNoteLabel);
        tvAdminNote = findViewById(R.id.tvRefundDetailAdminNote);
        layoutAdminActions = findViewById(R.id.layoutRefundAdminActions);
        btnReject = findViewById(R.id.btnRejectRefund);
        btnApprove = findViewById(R.id.btnApproveRefund);

        InsetsHelper.applyBottomNavBarInset(layoutAdminActions);
        InsetsHelper.applyBottomNavBarInset(findViewById(R.id.scrollRefundDetail));

        refundId = getIntent().getIntExtra(EXTRA_REFUND_ID, 0);
        if (refundId <= 0) {
            Toast.makeText(this, R.string.error_generic, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        TokenManager tokenManager = new TokenManager(this);
        isAdmin = "admin".equalsIgnoreCase(tokenManager.getUserRole());
        apiService = ApiClient.getClient(tokenManager).create(ApiService.class);

        swipeRefresh.setColorSchemeResources(R.color.primary_navy, R.color.primary_blue);
        swipeRefresh.setOnRefreshListener(() -> loadRefundDetail(false));
        btnRetry.setOnClickListener(v -> loadRefundDetail(true));

        imgEvidence.setOnClickListener(v -> showFullScreenEvidenceDialog());
        btnApprove.setOnClickListener(v -> showApproveDialog());
        btnReject.setOnClickListener(v -> showRejectDialog());

        loadRefundDetail(true);
    }

    private void loadRefundDetail(boolean showFullLoader) {
        if (detailCall != null) {
            detailCall.cancel();
        }
        dismissSnackbar();
        if (showFullLoader) {
            showState(UiState.LOADING, null);
        }

        detailCall = apiService.getRefundDetail(refundId);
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
                        Object dataObj = body != null ? body.get("data") : null;
                        if (!(dataObj instanceof Map)) {
                            showState(UiState.ERROR, getString(R.string.error_generic));
                            return;
                        }
                        bindRefundDetail((Map<String, Object>) dataObj);
                        showState(UiState.CONTENT, null);
                    } catch (Exception e) {
                        Log.e(TAG, "Gagal parse detail refund", e);
                        showState(UiState.ERROR, getString(R.string.error_generic));
                    }
                } else {
                    Map<String, Object> err = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(err, "Gagal memuat detail refund (HTTP " + response.code() + ")");
                    showState(UiState.ERROR, msg);
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                swipeRefresh.setRefreshing(false);
                Log.e(TAG, "Gagal koneksi detail refund: " + t.getMessage());
                showState(UiState.ERROR, getString(R.string.error_network));
            }
        });
    }

    @SuppressWarnings("unchecked")
    private void bindRefundDetail(@NonNull Map<String, Object> refund) {
        currentRefundCode = ApiUtils.getString(refund, "refund_code", "#" + refundId);
        currentStatus = ApiUtils.getString(refund, "status", "");
        String orderCode = ApiUtils.getString(refund, "order_code", "-");
        String createdAt = ApiUtils.getString(refund, "created_at", "");
        String customerName = ApiUtils.getString(refund, "customer_name", "").trim();
        String customerEmail = ApiUtils.getString(refund, "customer_email", "").trim();
        String reason = ApiUtils.getString(refund, "reason", "");
        String description = ApiUtils.getString(refund, "description", "-");
        currentEvidenceUrl = ApiUtils.getString(refund, "evidence_url", "").trim();
        long itemsAmount = ApiUtils.getLong(refund, "items_amount");
        long shippingRefund = ApiUtils.getLong(refund, "shipping_refund");
        currentTotalRefund = ApiUtils.getLong(refund, "total_refund");
        String adminNote = ApiUtils.getString(refund, "admin_note", "").trim();
        String processedByName = ApiUtils.getString(refund, "processed_by_name", "").trim();
        String processedAt = ApiUtils.getString(refund, "processed_at", "").trim();

        tvRefundCode.setText(currentRefundCode);
        OrderStatusHelper.applyRefundStatusBadge(tvRefundStatus, currentStatus);
        tvOrderCode.setText(getString(R.string.refund_item_order_code, orderCode));
        tvCreatedAt.setText(OrderStatusHelper.formatOrderDate(createdAt));

        if (isAdmin && (!customerName.isEmpty() || !customerEmail.isEmpty())) {
            sectionCustomer.setVisibility(View.VISIBLE);
            tvCustomerName.setText(customerName.isEmpty() ? "-" : customerName);
            tvCustomerEmail.setText(customerEmail);
            tvCustomerEmail.setVisibility(customerEmail.isEmpty() ? View.GONE : View.VISIBLE);
        } else {
            sectionCustomer.setVisibility(View.GONE);
        }

        tvReason.setText(OrderStatusHelper.formatRefundReason(this, reason));
        tvDesc.setText(description.isEmpty() ? "-" : description);

        if (!currentEvidenceUrl.isEmpty()) {
            sectionEvidence.setVisibility(View.VISIBLE);
            Glide.with(this)
                    .load(currentEvidenceUrl)
                    .placeholder(R.drawable.ic_image_placeholder)
                    .error(R.drawable.ic_image_placeholder)
                    .centerCrop()
                    .into(imgEvidence);
        } else {
            sectionEvidence.setVisibility(View.GONE);
        }

        containerItems.removeAllViews();
        Object rawItems = refund.get("items");
        if (rawItems instanceof List) {
            List<?> itemList = (List<?>) rawItems;
            LayoutInflater inflater = LayoutInflater.from(this);
            int count = itemList.size();
            for (int i = 0; i < count; i++) {
                Object obj = itemList.get(i);
                if (!(obj instanceof Map)) continue;
                Map<String, Object> item = (Map<String, Object>) obj;
                View row = inflater.inflate(R.layout.item_refund_detail_item, containerItems, false);
                ImageView img = row.findViewById(R.id.imgRefundDetailItem);
                TextView tvName = row.findViewById(R.id.tvRefundDetailItemName);
                TextView tvQtyPrice = row.findViewById(R.id.tvRefundDetailItemQtyPrice);
                TextView tvAmount = row.findViewById(R.id.tvRefundDetailItemAmount);
                View divider = row.findViewById(R.id.dividerRefundDetailItem);

                String prodName = ApiUtils.getString(item, "product_name", "-");
                int qty = ApiUtils.getInt(item, "quantity");
                long unitPrice = ApiUtils.getLong(item, "unit_price");
                long amount = ApiUtils.getLong(item, "amount");
                String imgUrl = ApiUtils.getString(item, "image_url", "").trim();

                tvName.setText(prodName);
                tvQtyPrice.setText(getString(R.string.orders_qty_price, qty, ApiUtils.formatRupiah(unitPrice)));
                tvAmount.setText(ApiUtils.formatRupiah(amount));
                divider.setVisibility(i == count - 1 ? View.GONE : View.VISIBLE);

                if (!imgUrl.isEmpty()) {
                    Glide.with(this)
                            .load(imgUrl)
                            .placeholder(R.drawable.ic_image_placeholder)
                            .error(R.drawable.ic_image_placeholder)
                            .centerCrop()
                            .into(img);
                } else {
                    img.setImageResource(R.drawable.ic_image_placeholder);
                }
                containerItems.addView(row);
            }
        }

        tvItemsAmount.setText(ApiUtils.formatRupiah(itemsAmount));
        tvShippingRefund.setText(ApiUtils.formatRupiah(shippingRefund));
        tvTotalRefund.setText(ApiUtils.formatRupiah(currentTotalRefund));

        boolean hasDecision = !adminNote.isEmpty() || !processedAt.isEmpty() || !processedByName.isEmpty();
        if (hasDecision) {
            cardAdminDecision.setVisibility(View.VISIBLE);
            if (!processedByName.isEmpty()) {
                tvProcessedBy.setText(getString(R.string.refund_detail_processed_by, processedByName));
                tvProcessedBy.setVisibility(View.VISIBLE);
            } else {
                tvProcessedBy.setVisibility(View.GONE);
            }
            if (!processedAt.isEmpty()) {
                tvProcessedAt.setText(getString(R.string.refund_detail_processed_at, OrderStatusHelper.formatOrderDate(processedAt)));
                tvProcessedAt.setVisibility(View.VISIBLE);
            } else {
                tvProcessedAt.setVisibility(View.GONE);
            }
            if (!adminNote.isEmpty()) {
                tvAdminNoteLabel.setVisibility(View.VISIBLE);
                tvAdminNote.setText(adminNote);
                tvAdminNote.setVisibility(View.VISIBLE);
            } else {
                tvAdminNoteLabel.setVisibility(View.GONE);
                tvAdminNote.setVisibility(View.GONE);
            }
        } else {
            cardAdminDecision.setVisibility(View.GONE);
        }

        boolean showAdminBar = isAdmin && OrderStatusHelper.REFUND_STATUS_PENDING.equals(currentStatus);
        layoutAdminActions.setVisibility(showAdminBar ? View.VISIBLE : View.GONE);
    }

    private void showFullScreenEvidenceDialog() {
        if (currentEvidenceUrl.isEmpty()) return;
        ImageView preview = new ImageView(this);
        preview.setAdjustViewBounds(true);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        preview.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        Glide.with(this)
                .load(currentEvidenceUrl)
                .placeholder(R.drawable.ic_image_placeholder)
                .error(R.drawable.ic_image_placeholder)
                .into(preview);

        new AlertDialog.Builder(this)
                .setTitle(R.string.refund_detail_evidence_title)
                .setView(preview)
                .setPositiveButton(R.string.refund_photo_dialog_close, null)
                .show();
    }

    private void showApproveDialog() {
        if (isActionRunning) return;
        new AlertDialog.Builder(this)
                .setTitle(R.string.refund_approve_dialog_title)
                .setMessage(getString(R.string.refund_approve_dialog_message,
                        currentRefundCode, ApiUtils.formatRupiah(currentTotalRefund)))
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.refund_action_approve, (d, which) ->
                        processRefund("setuju", null))
                .show();
    }

    private void showRejectDialog() {
        if (isActionRunning) return;
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_admin_reject_refund, null);
        TextInputLayout tilNote = dialogView.findViewById(R.id.tilRejectRefundNote);
        TextInputEditText etNote = dialogView.findViewById(R.id.etRejectRefundNote);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.refund_reject_dialog_title)
                .setView(dialogView)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.refund_action_reject, null)
                .create();

        dialog.setOnShowListener(d -> {
            Button positiveBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            positiveBtn.setEnabled(false);

            etNote.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) { }

                @Override
                public void afterTextChanged(Editable s) {
                    String text = s != null ? s.toString().trim() : "";
                    boolean valid = text.length() >= MIN_REJECT_NOTE_LENGTH;
                    positiveBtn.setEnabled(valid);
                    if (!text.isEmpty() && !valid) {
                        tilNote.setError(getString(R.string.refund_reject_note_error));
                    } else {
                        tilNote.setError(null);
                    }
                }
            });

            positiveBtn.setOnClickListener(v -> {
                String note = etNote.getText() != null ? etNote.getText().toString().trim() : "";
                if (note.length() < MIN_REJECT_NOTE_LENGTH) {
                    tilNote.setError(getString(R.string.refund_reject_note_error));
                    return;
                }
                dialog.dismiss();
                processRefund("tolak", note);
            });
        });

        dialog.show();
    }

    private void processRefund(@NonNull String action, @Nullable String adminNote) {
        if (isActionRunning) return;
        if (processCall != null) {
            processCall.cancel();
        }
        dismissSnackbar();
        isActionRunning = true;
        btnApprove.setEnabled(false);
        btnReject.setEnabled(false);

        Map<String, Object> body = new HashMap<>();
        body.put("action", action);
        if (adminNote != null && !adminNote.isEmpty()) {
            body.put("admin_note", adminNote);
        }

        processCall = apiService.processAdminRefund(refundId, body);
        processCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                isActionRunning = false;
                btnApprove.setEnabled(true);
                btnReject.setEnabled(true);
                if (response.code() == 401) return;

                if (response.isSuccessful()) {
                    setResult(RESULT_OK);
                    showInfoSnackbar(getString("setuju".equals(action)
                            ? R.string.refund_approved_success
                            : R.string.refund_rejected_success));
                    loadRefundDetail(false);
                } else {
                    Map<String, Object> err = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(err, "Gagal memproses refund (HTTP " + response.code() + ")");
                    showInfoSnackbar(msg);
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                isActionRunning = false;
                btnApprove.setEnabled(true);
                btnReject.setEnabled(true);
                Log.e(TAG, "Gagal koneksi proses refund: " + t.getMessage());
                showInfoSnackbar(getString(R.string.error_network));
            }
        });
    }

    private void showState(UiState state, @Nullable String errorMessage) {
        progressDetail.setVisibility(state == UiState.LOADING ? View.VISIBLE : View.GONE);
        swipeRefresh.setVisibility(state == UiState.CONTENT ? View.VISIBLE : View.GONE);
        layoutError.setVisibility(state == UiState.ERROR ? View.VISIBLE : View.GONE);
        if (state == UiState.ERROR) {
            tvError.setText(errorMessage != null ? errorMessage : getString(R.string.error_network));
            layoutAdminActions.setVisibility(View.GONE);
        }
    }

    private void showInfoSnackbar(@NonNull String message) {
        if (rootRefundDetail == null) return;
        dismissSnackbar();
        activeSnackbar = Snackbar.make(rootRefundDetail, message, Snackbar.LENGTH_LONG);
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
        if (processCall != null) {
            processCall.cancel();
            processCall = null;
        }
    }
}
