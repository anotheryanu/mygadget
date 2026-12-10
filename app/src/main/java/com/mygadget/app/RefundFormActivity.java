package com.mygadget.app;

import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.bumptech.glide.Glide;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.mygadget.app.api.ApiClient;
import com.mygadget.app.api.ApiService;
import com.mygadget.app.utils.ApiUtils;
import com.mygadget.app.utils.ImageCompressor;
import com.mygadget.app.utils.InsetsHelper;
import com.mygadget.app.utils.OrderStatusHelper;
import com.mygadget.app.utils.TokenManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.RequestBody;
import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Form Pengajuan Refund per Produk untuk pesanan berstatus selesai.
 * Mendukung pemilihan item + qty, alasan refund, deskripsi, dan upload foto bukti dari galeri.
 */
public class RefundFormActivity extends AppCompatActivity {

    public static final String EXTRA_ORDER_ID = "extra_order_id";

    private static final String TAG = "FORM_REFUND";
    private static final int MIN_DESC_LENGTH = 10;
    private static final int MAX_DESC_LENGTH = 500;

    private enum UiState { LOADING, CONTENT, EMPTY, ERROR }

    private static final class SelectableItem {
        final int orderItemId;
        final String productName;
        final long unitPrice;
        final int maxQty;
        final String imageUrl;
        boolean selected = false;
        int quantity = 1;

        SelectableItem(int orderItemId, String productName, long unitPrice, int maxQty, String imageUrl) {
            this.orderItemId = orderItemId;
            this.productName = productName;
            this.unitPrice = unitPrice;
            this.maxQty = maxQty;
            this.imageUrl = imageUrl;
        }
    }

    private View rootRefundForm;
    private View scrollRefundForm;
    private ProgressBar progressRefundForm;
    private View layoutEmpty;
    private TextView tvEmptyTitle;
    private TextView tvEmptyDesc;
    private MaterialButton btnRetry;
    private LinearLayout containerItems;
    private ChipGroup chipGroupReason;
    private TextInputLayout tilDescription;
    private TextInputEditText etDescription;
    private View cardPhotoPreview;
    private ImageView imgEvidencePreview;
    private MaterialButton btnPickPhoto;
    private TextView tvSelectedCount;
    private TextView tvEstimateAmount;
    private View layoutBottom;
    private MaterialButton btnSubmit;
    private Snackbar activeSnackbar;

    private final List<SelectableItem> selectableItems = new ArrayList<>();
    @Nullable
    private String selectedReason = null;
    @Nullable
    private Uri selectedImageUri = null;
    @Nullable
    private String uploadedEvidencePath = null;

    private ApiService apiService;
    private Call<ResponseBody> detailCall;
    private Call<ResponseBody> uploadCall;
    private Call<ResponseBody> submitCall;
    private final ExecutorService imageExecutor = Executors.newSingleThreadExecutor();

    private int orderId = 0;
    private boolean isSubmitting = false;

    private ActivityResultLauncher<String> pickImageLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_refund_form);

        rootRefundForm = findViewById(R.id.rootRefundForm);
        MaterialToolbar toolbar = findViewById(R.id.toolbarRefundForm);
        toolbar.setNavigationOnClickListener(v -> finish());
        InsetsHelper.setDarkStatusBarIcons(this, true);
        InsetsHelper.applyToolbarStatusBarInset(toolbar);

        scrollRefundForm = findViewById(R.id.scrollRefundForm);
        progressRefundForm = findViewById(R.id.progressRefundForm);
        layoutEmpty = findViewById(R.id.layoutRefundFormEmpty);
        tvEmptyTitle = findViewById(R.id.tvRefundFormEmptyTitle);
        tvEmptyDesc = findViewById(R.id.tvRefundFormEmptyDesc);
        btnRetry = findViewById(R.id.btnRefundFormRetry);
        containerItems = findViewById(R.id.containerRefundItems);
        chipGroupReason = findViewById(R.id.chipGroupRefundReason);
        tilDescription = findViewById(R.id.tilRefundDescription);
        etDescription = findViewById(R.id.etRefundDescription);
        cardPhotoPreview = findViewById(R.id.cardRefundPhotoPreview);
        imgEvidencePreview = findViewById(R.id.imgRefundEvidencePreview);
        btnPickPhoto = findViewById(R.id.btnPickRefundPhoto);
        tvSelectedCount = findViewById(R.id.tvRefundSelectedCount);
        tvEstimateAmount = findViewById(R.id.tvRefundEstimateAmount);
        layoutBottom = findViewById(R.id.layoutRefundFormBottom);
        btnSubmit = findViewById(R.id.btnSubmitRefund);

        InsetsHelper.applyBottomNavAndImeInset(layoutBottom);

        orderId = getIntent().getIntExtra(EXTRA_ORDER_ID, 0);
        if (orderId <= 0) {
            Toast.makeText(this, R.string.error_generic, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        TokenManager tokenManager = new TokenManager(this);
        apiService = ApiClient.getClient(tokenManager).create(ApiService.class);

        pickImageLauncher = registerForActivityResult(
                new ActivityResultContracts.GetContent(),
                uri -> {
                    if (isFinishing() || isDestroyed() || uri == null) return;
                    selectedImageUri = uri;
                    uploadedEvidencePath = null; // Foto berubah, wajib upload ulang
                    cardPhotoPreview.setVisibility(View.VISIBLE);
                    btnPickPhoto.setText(R.string.refund_form_change_photo);
                    Glide.with(this)
                            .load(uri)
                            .centerCrop()
                            .placeholder(R.drawable.ic_image_placeholder)
                            .into(imgEvidencePreview);
                    updateSubmitState();
                }
        );

        chipGroupReason.setOnCheckedStateChangeListener((group, checkedIds) -> {
            int checkedId = checkedIds.isEmpty() ? View.NO_ID : checkedIds.get(0);
            selectedReason = mapChipToReason(checkedId);
            updateSubmitState();
        });

        etDescription.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) { }

            @Override
            public void afterTextChanged(Editable s) {
                String text = s != null ? s.toString().trim() : "";
                if (!text.isEmpty() && (text.length() < MIN_DESC_LENGTH || text.length() > MAX_DESC_LENGTH)) {
                    tilDescription.setError(getString(R.string.refund_form_desc_error));
                } else {
                    tilDescription.setError(null);
                }
                updateSubmitState();
            }
        });

        btnPickPhoto.setOnClickListener(v -> {
            if (!isSubmitting) {
                pickImageLauncher.launch("image/*");
            }
        });

        btnRetry.setOnClickListener(v -> loadOrderItems());
        btnSubmit.setOnClickListener(v -> handleSubmit());

        loadOrderItems();
    }

    @Nullable
    private String mapChipToReason(int chipId) {
        if (chipId == R.id.chipReasonDefect) return OrderStatusHelper.REFUND_REASON_DEFECT;
        if (chipId == R.id.chipReasonShippingDamage) return OrderStatusHelper.REFUND_REASON_SHIPPING_DAMAGE;
        if (chipId == R.id.chipReasonWrongItem) return OrderStatusHelper.REFUND_REASON_WRONG_ITEM;
        if (chipId == R.id.chipReasonOther) return OrderStatusHelper.REFUND_REASON_OTHER;
        return null;
    }

    private void loadOrderItems() {
        if (detailCall != null) {
            detailCall.cancel();
        }
        dismissSnackbar();
        showState(UiState.LOADING, null);

        detailCall = apiService.getOrderDetail(orderId);
        detailCall.enqueue(new Callback<ResponseBody>() {
            @Override
            @SuppressWarnings("unchecked")
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                if (response.code() == 401) return;

                if (response.isSuccessful() && response.body() != null) {
                    try {
                        Map<String, Object> body = ApiUtils.readJson(response.body());
                        Object dataObj = body != null ? body.get("data") : null;
                        if (!(dataObj instanceof Map)) {
                            showState(UiState.ERROR, getString(R.string.error_generic));
                            return;
                        }
                        Map<String, Object> order = (Map<String, Object>) dataObj;
                        selectableItems.clear();
                        Object rawItems = order.get("items");
                        if (rawItems instanceof List) {
                            for (Object obj : (List<?>) rawItems) {
                                if (!(obj instanceof Map)) continue;
                                Map<String, Object> item = (Map<String, Object>) obj;
                                int refundableQty = ApiUtils.getInt(item, "refundable_qty");
                                if (refundableQty <= 0) continue;
                                int itemId = ApiUtils.getInt(item, "id");
                                String name = ApiUtils.getString(item, "product_name", "-");
                                long unitPrice = ApiUtils.getLong(item, "unit_price");
                                String imageUrl = ApiUtils.getString(item, "image_url", "");
                                selectableItems.add(new SelectableItem(itemId, name, unitPrice, refundableQty, imageUrl));
                            }
                        }

                        if (selectableItems.isEmpty()) {
                            showState(UiState.EMPTY, null);
                        } else {
                            renderSelectableItems();
                            updateSummaryAndSubmit();
                            showState(UiState.CONTENT, null);
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Gagal parse detail pesanan untuk refund", e);
                        showState(UiState.ERROR, getString(R.string.error_generic));
                    }
                } else {
                    Map<String, Object> err = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(err, "Gagal memuat pesanan (HTTP " + response.code() + ")");
                    showState(UiState.ERROR, msg);
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                Log.e(TAG, "Gagal koneksi detail pesanan refund: " + t.getMessage());
                showState(UiState.ERROR, getString(R.string.error_network));
            }
        });
    }

    private void renderSelectableItems() {
        containerItems.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(this);
        int count = selectableItems.size();
        for (int i = 0; i < count; i++) {
            SelectableItem item = selectableItems.get(i);
            View row = inflater.inflate(R.layout.item_refund_selectable, containerItems, false);

            MaterialCheckBox cbSelect = row.findViewById(R.id.cbRefundItemSelect);
            ImageView imgProduct = row.findViewById(R.id.imgRefundSelectProduct);
            TextView tvName = row.findViewById(R.id.tvRefundSelectName);
            TextView tvPrice = row.findViewById(R.id.tvRefundSelectPrice);
            TextView tvMax = row.findViewById(R.id.tvRefundSelectMax);
            MaterialButton btnMinus = row.findViewById(R.id.btnRefundQtyMinus);
            TextView tvQty = row.findViewById(R.id.tvRefundQtyValue);
            MaterialButton btnPlus = row.findViewById(R.id.btnRefundQtyPlus);
            View divider = row.findViewById(R.id.dividerRefundSelectItem);

            tvName.setText(item.productName);
            tvPrice.setText(ApiUtils.formatRupiah(item.unitPrice));
            tvMax.setText(getString(R.string.refund_form_max_qty, item.maxQty));
            tvQty.setText(String.valueOf(item.quantity));
            divider.setVisibility(i == count - 1 ? View.GONE : View.VISIBLE);

            if (!item.imageUrl.trim().isEmpty()) {
                Glide.with(this)
                        .load(item.imageUrl)
                        .placeholder(R.drawable.ic_image_placeholder)
                        .error(R.drawable.ic_image_placeholder)
                        .centerCrop()
                        .into(imgProduct);
            } else {
                imgProduct.setImageResource(R.drawable.ic_image_placeholder);
            }

            Runnable syncRowButtons = () -> {
                tvQty.setText(String.valueOf(item.quantity));
                btnMinus.setEnabled(item.selected && item.quantity > 1);
                btnPlus.setEnabled(item.selected && item.quantity < item.maxQty);
            };
            syncRowButtons.run();

            cbSelect.setChecked(item.selected);
            cbSelect.setOnCheckedChangeListener((buttonView, isChecked) -> {
                item.selected = isChecked;
                syncRowButtons.run();
                updateSummaryAndSubmit();
            });

            btnMinus.setOnClickListener(v -> {
                if (item.selected && item.quantity > 1) {
                    item.quantity--;
                    syncRowButtons.run();
                    updateSummaryAndSubmit();
                }
            });

            btnPlus.setOnClickListener(v -> {
                if (item.selected && item.quantity < item.maxQty) {
                    item.quantity++;
                    syncRowButtons.run();
                    updateSummaryAndSubmit();
                }
            });

            containerItems.addView(row);
        }
    }

    private void updateSummaryAndSubmit() {
        int selectedProducts = 0;
        int selectedUnits = 0;
        long estimate = 0L;
        for (SelectableItem item : selectableItems) {
            if (item.selected) {
                selectedProducts++;
                selectedUnits += item.quantity;
                estimate += item.unitPrice * item.quantity;
            }
        }
        tvSelectedCount.setText(getString(R.string.refund_form_selected_count, selectedProducts, selectedUnits));
        tvEstimateAmount.setText(ApiUtils.formatRupiah(estimate));
        updateSubmitState();
    }

    private void updateSubmitState() {
        boolean hasSelectedItem = false;
        for (SelectableItem item : selectableItems) {
            if (item.selected) {
                hasSelectedItem = true;
                break;
            }
        }
        String desc = etDescription.getText() != null ? etDescription.getText().toString().trim() : "";
        boolean validDesc = desc.length() >= MIN_DESC_LENGTH && desc.length() <= MAX_DESC_LENGTH;
        boolean hasReason = selectedReason != null && !selectedReason.isEmpty();
        boolean hasPhoto = selectedImageUri != null || (uploadedEvidencePath != null && !uploadedEvidencePath.isEmpty());

        btnSubmit.setEnabled(!isSubmitting && hasSelectedItem && hasReason && validDesc && hasPhoto);
    }

    private void handleSubmit() {
        if (isSubmitting) return;
        dismissSnackbar();

        List<Map<String, Object>> itemsPayload = new ArrayList<>();
        for (SelectableItem item : selectableItems) {
            if (item.selected) {
                Map<String, Object> entry = new HashMap<>();
                entry.put("order_item_id", item.orderItemId);
                entry.put("quantity", item.quantity);
                itemsPayload.add(entry);
            }
        }
        String desc = etDescription.getText() != null ? etDescription.getText().toString().trim() : "";
        if (itemsPayload.isEmpty() || selectedReason == null || desc.length() < MIN_DESC_LENGTH || desc.length() > MAX_DESC_LENGTH) {
            updateSubmitState();
            return;
        }
        if (uploadedEvidencePath == null && selectedImageUri == null) {
            updateSubmitState();
            return;
        }

        setSubmittingState(true, uploadedEvidencePath == null
                ? getString(R.string.refund_form_uploading)
                : getString(R.string.refund_form_submitting));

        if (uploadedEvidencePath != null && !uploadedEvidencePath.isEmpty()) {
            submitRefundRequest(uploadedEvidencePath, desc, itemsPayload);
        } else {
            compressAndUploadEvidence(selectedImageUri, desc, itemsPayload);
        }
    }

    private void compressAndUploadEvidence(@NonNull Uri uri,
                                           @NonNull String desc,
                                           @NonNull List<Map<String, Object>> itemsPayload) {
        imageExecutor.execute(() -> {
            try {
                ImageCompressor.Result compressed = ImageCompressor.compress(getApplicationContext(), uri);
                if (isFinishing() || isDestroyed()) return;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    uploadEvidenceBytes(compressed, desc, itemsPayload);
                });
            } catch (Exception e) {
                Log.e(TAG, "Gagal kompres foto bukti refund", e);
                if (isFinishing() || isDestroyed()) return;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    setSubmittingState(false, getString(R.string.refund_form_submit));
                    showErrorSnackbar(e.getMessage() != null ? e.getMessage() : getString(R.string.error_generic));
                });
            }
        });
    }

    private void uploadEvidenceBytes(@NonNull ImageCompressor.Result compressed,
                                     @NonNull String desc,
                                     @NonNull List<Map<String, Object>> itemsPayload) {
        if (uploadCall != null) {
            uploadCall.cancel();
        }
        MediaType mediaType = MediaType.parse(compressed.mimeType);
        RequestBody reqBody = RequestBody.create(compressed.bytes, mediaType);
        MultipartBody.Part part = MultipartBody.Part.createFormData(
                "image", "refund_" + System.currentTimeMillis() + "." + compressed.extension, reqBody);

        uploadCall = apiService.uploadRefundEvidence(part);
        uploadCall.enqueue(new Callback<ResponseBody>() {
            @Override
            @SuppressWarnings("unchecked")
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                if (response.code() == 401) return;

                if (response.isSuccessful() && response.body() != null) {
                    try {
                        Map<String, Object> body = ApiUtils.readJson(response.body());
                        Object dataObj = body != null ? body.get("data") : null;
                        String evidencePath = "";
                        if (dataObj instanceof Map) {
                            evidencePath = ApiUtils.getString((Map<String, Object>) dataObj, "evidence_url", "").trim();
                        }
                        if (evidencePath.isEmpty()) {
                            setSubmittingState(false, getString(R.string.refund_form_submit));
                            showErrorSnackbar(getString(R.string.error_generic));
                            return;
                        }
                        uploadedEvidencePath = evidencePath;
                        setSubmittingState(true, getString(R.string.refund_form_submitting));
                        submitRefundRequest(evidencePath, desc, itemsPayload);
                    } catch (Exception e) {
                        Log.e(TAG, "Gagal parse respons upload bukti refund", e);
                        setSubmittingState(false, getString(R.string.refund_form_submit));
                        showErrorSnackbar(getString(R.string.error_generic));
                    }
                } else {
                    Map<String, Object> err = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(err, "Gagal mengunggah foto bukti (HTTP " + response.code() + ")");
                    setSubmittingState(false, getString(R.string.refund_form_submit));
                    showErrorSnackbar(msg);
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                Log.e(TAG, "Gagal koneksi upload bukti refund: " + t.getMessage());
                setSubmittingState(false, getString(R.string.refund_form_submit));
                showErrorSnackbar(getString(R.string.error_network));
            }
        });
    }

    private void submitRefundRequest(@NonNull String evidencePath,
                                     @NonNull String desc,
                                     @NonNull List<Map<String, Object>> itemsPayload) {
        if (submitCall != null) {
            submitCall.cancel();
        }
        Map<String, Object> payload = new HashMap<>();
        payload.put("reason", selectedReason);
        payload.put("description", desc);
        payload.put("evidence_url", evidencePath);
        payload.put("items", itemsPayload);

        submitCall = apiService.createRefund(orderId, payload);
        submitCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                if (response.code() == 401) return;

                if (response.isSuccessful()) {
                    Toast.makeText(RefundFormActivity.this, R.string.refund_form_success, Toast.LENGTH_SHORT).show();
                    setResult(RESULT_OK);
                    finish();
                } else {
                    Map<String, Object> err = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(err, "Gagal mengirim pengajuan refund (HTTP " + response.code() + ")");
                    setSubmittingState(false, getString(R.string.refund_form_submit));
                    showErrorSnackbar(msg);
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                Log.e(TAG, "Gagal koneksi kirim refund: " + t.getMessage());
                setSubmittingState(false, getString(R.string.refund_form_submit));
                showErrorSnackbar(getString(R.string.error_network));
            }
        });
    }

    private void setSubmittingState(boolean submitting, @NonNull String buttonText) {
        isSubmitting = submitting;
        btnSubmit.setText(buttonText);
        btnPickPhoto.setEnabled(!submitting);
        etDescription.setEnabled(!submitting);
        updateSubmitState();
    }

    private void showState(UiState state, @Nullable String errorMessage) {
        progressRefundForm.setVisibility(state == UiState.LOADING ? View.VISIBLE : View.GONE);
        scrollRefundForm.setVisibility(state == UiState.CONTENT ? View.VISIBLE : View.GONE);
        layoutBottom.setVisibility(state == UiState.CONTENT ? View.VISIBLE : View.GONE);

        if (state == UiState.EMPTY) {
            layoutEmpty.setVisibility(View.VISIBLE);
            tvEmptyTitle.setText(R.string.refund_form_empty_title);
            tvEmptyDesc.setText(R.string.refund_form_empty_desc);
            btnRetry.setVisibility(View.GONE);
        } else if (state == UiState.ERROR) {
            layoutEmpty.setVisibility(View.VISIBLE);
            tvEmptyTitle.setText(R.string.error_load_title);
            tvEmptyDesc.setText(errorMessage != null ? errorMessage : getString(R.string.error_network));
            btnRetry.setVisibility(View.VISIBLE);
        } else {
            layoutEmpty.setVisibility(View.GONE);
        }
    }

    private void showErrorSnackbar(@NonNull String message) {
        if (rootRefundForm == null) return;
        dismissSnackbar();
        activeSnackbar = Snackbar.make(rootRefundForm, message, Snackbar.LENGTH_LONG);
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
        if (uploadCall != null) {
            uploadCall.cancel();
            uploadCall = null;
        }
        if (submitCall != null) {
            submitCall.cancel();
            submitCall = null;
        }
        imageExecutor.shutdownNow();
    }
}
