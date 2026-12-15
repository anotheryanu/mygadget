package com.mygadget.app;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.RatingBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.mygadget.app.api.ApiClient;
import com.mygadget.app.api.ApiService;
import com.mygadget.app.utils.ApiUtils;
import com.mygadget.app.utils.InsetsHelper;
import com.mygadget.app.utils.TokenManager;

import java.util.HashMap;
import java.util.Map;

import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Layar Tulis / Edit Ulasan Produk.
 * Memuat my_review secara otomatis jika dibuka tanpa review_id (mis. dari Detail Pesanan).
 */
public class ReviewFormActivity extends AppCompatActivity {

    public static final String EXTRA_PRODUCT_ID = "extra_product_id";
    public static final String EXTRA_PRODUCT_NAME = "extra_product_name";
    public static final String EXTRA_REVIEW_ID = "extra_review_id";
    public static final String EXTRA_RATING = "extra_rating";
    public static final String EXTRA_COMMENT = "extra_comment";

    private static final String TAG = "REVIEW_FORM";
    private static final int MAX_COMMENT_LENGTH = 1000;

    private View rootReviewForm;
    private MaterialToolbar toolbar;
    private ProgressBar progressLoad;
    private RatingBar ratingBar;
    private TextView tvRatingHint;
    private TextInputLayout tilComment;
    private TextInputEditText etComment;
    private MaterialButton btnSave;
    private Snackbar activeSnackbar;

    private ApiService apiService;
    private Call<ResponseBody> prefillCall;
    private Call<ResponseBody> submitCall;

    private int productId = 0;
    private int reviewId = 0;
    private boolean isLoadingExisting = false;
    private boolean isSubmitting = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_review_form);

        rootReviewForm = findViewById(R.id.rootReviewForm);
        toolbar = findViewById(R.id.toolbarReviewForm);
        toolbar.setNavigationOnClickListener(v -> finish());
        InsetsHelper.setDarkStatusBarIcons(this, true);
        InsetsHelper.applyToolbarStatusBarInset(toolbar);
        InsetsHelper.applyBottomNavAndImeInset(findViewById(R.id.scrollReviewForm));
        InsetsHelper.applyBottomNavBarInset(findViewById(R.id.layoutReviewFormBottom));

        TextView tvProductName = findViewById(R.id.tvReviewFormProductName);
        progressLoad = findViewById(R.id.progressReviewFormLoad);
        ratingBar = findViewById(R.id.ratingBarReviewForm);
        tvRatingHint = findViewById(R.id.tvReviewFormRatingHint);
        tilComment = findViewById(R.id.tilReviewComment);
        etComment = findViewById(R.id.etReviewComment);
        btnSave = findViewById(R.id.btnSaveReview);

        productId = getIntent().getIntExtra(EXTRA_PRODUCT_ID, 0);
        String productName = getIntent().getStringExtra(EXTRA_PRODUCT_NAME);
        reviewId = getIntent().getIntExtra(EXTRA_REVIEW_ID, 0);
        int initialRating = getIntent().getIntExtra(EXTRA_RATING, 0);
        String initialComment = getIntent().getStringExtra(EXTRA_COMMENT);

        if (productId <= 0) {
            Toast.makeText(this, "ID produk tidak valid", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        tvProductName.setText(productName != null && !productName.trim().isEmpty()
                ? productName.trim()
                : "Produk #" + productId);

        TokenManager tokenManager = new TokenManager(this);
        apiService = ApiClient.getClient(tokenManager).create(ApiService.class);

        ratingBar.setOnRatingBarChangeListener((bar, rating, fromUser) -> updateRatingHint(Math.round(rating)));
        etComment.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                tilComment.setError(null);
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        btnSave.setOnClickListener(v -> submitReview());

        if (reviewId > 0) {
            applyEditMode(reviewId, initialRating, initialComment);
        } else {
            updateRatingHint(0);
            loadExistingMyReview();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        InsetsHelper.setDarkStatusBarIcons(this, true);
    }

    private void applyEditMode(int existingId, int rating, String comment) {
        reviewId = existingId;
        toolbar.setTitle(R.string.review_form_title_edit);
        if (rating >= 1 && rating <= 5) {
            ratingBar.setRating(rating);
            updateRatingHint(rating);
        } else {
            updateRatingHint(0);
        }
        if (comment != null) {
            etComment.setText(comment);
            etComment.setSelection(comment.length());
        }
    }

    private void updateRatingHint(int stars) {
        if (stars >= 1 && stars <= 5) {
            tvRatingHint.setText(getString(R.string.review_rating_out_of, stars));
            tvRatingHint.setTextColor(ContextCompat.getColor(this, R.color.primary_navy));
        } else {
            tvRatingHint.setText(R.string.review_form_rating_hint);
            tvRatingHint.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        }
    }

    /** Periksa apakah user sudah punya ulasan untuk produk ini agar otomatis masuk mode edit. */
    private void loadExistingMyReview() {
        isLoadingExisting = true;
        progressLoad.setVisibility(View.VISIBLE);
        updateButtonState();

        if (prefillCall != null) prefillCall.cancel();
        prefillCall = apiService.getProductReviews(productId, 1, 1);
        prefillCall.enqueue(new Callback<ResponseBody>() {
            @Override
            @SuppressWarnings("unchecked")
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                isLoadingExisting = false;
                progressLoad.setVisibility(View.GONE);
                updateButtonState();
                if (response.code() == 401) return;

                if (response.isSuccessful() && response.body() != null) {
                    try {
                        Map<String, Object> body = ApiUtils.readJson(response.body());
                        if (body != null && body.get("summary") instanceof Map) {
                            Map<String, Object> summary = (Map<String, Object>) body.get("summary");
                            if (summary.get("my_review") instanceof Map) {
                                Map<String, Object> myReview = (Map<String, Object>) summary.get("my_review");
                                int existingId = ApiUtils.getInt(myReview, "id");
                                if (existingId > 0) {
                                    applyEditMode(
                                            existingId,
                                            ApiUtils.getInt(myReview, "rating"),
                                            ApiUtils.getString(myReview, "comment", "")
                                    );
                                }
                            }
                        }
                    } catch (Exception e) {
                        Log.w(TAG, "Gagal membaca my_review: " + e.getMessage());
                    }
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                isLoadingExisting = false;
                progressLoad.setVisibility(View.GONE);
                updateButtonState();
            }
        });
    }

    private void submitReview() {
        if (isSubmitting || isLoadingExisting) return;
        dismissSnackbar();

        int rating = Math.round(ratingBar.getRating());
        if (rating < 1 || rating > 5) {
            tvRatingHint.setText(R.string.review_form_rating_required);
            tvRatingHint.setTextColor(ContextCompat.getColor(this, R.color.status_error));
            showInfoSnackbar(getString(R.string.review_form_rating_required));
            return;
        }

        String rawComment = etComment.getText() != null ? etComment.getText().toString() : "";
        String comment = rawComment.trim();
        if (comment.length() > MAX_COMMENT_LENGTH) {
            tilComment.setError(getString(R.string.review_form_comment_too_long));
            return;
        }

        isSubmitting = true;
        updateButtonState();

        Map<String, Object> body = new HashMap<>();
        // Pastikan dikirim sebagai Integer (bilangan bulat 1-5), bukan Float/Double
        body.put("rating", Integer.valueOf(rating));
        body.put("comment", comment);

        if (submitCall != null) submitCall.cancel();
        submitCall = reviewId > 0
                ? apiService.updateReview(reviewId, body)
                : apiService.createReview(productId, body);

        submitCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                isSubmitting = false;
                updateButtonState();
                if (response.code() == 401) return;

                if (response.isSuccessful()) {
                    Toast.makeText(ReviewFormActivity.this, R.string.review_form_save_success, Toast.LENGTH_SHORT).show();
                    setResult(RESULT_OK);
                    finish();
                } else {
                    Map<String, Object> err = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(err, "Gagal menyimpan ulasan (HTTP " + response.code() + ")");
                    showInfoSnackbar(msg);
                    if (response.code() == 409 && reviewId <= 0) {
                        loadExistingMyReview();
                    }
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                isSubmitting = false;
                updateButtonState();
                Log.e(TAG, "Gagal koneksi simpan ulasan: " + t.getMessage());
                showRetrySnackbar(getString(R.string.error_network), ReviewFormActivity.this::submitReview);
            }
        });
    }

    private void updateButtonState() {
        boolean busy = isSubmitting || isLoadingExisting;
        btnSave.setEnabled(!busy);
        btnSave.setText(isSubmitting ? R.string.review_form_saving : R.string.review_form_save);
    }

    private void showInfoSnackbar(String message) {
        dismissSnackbar();
        activeSnackbar = Snackbar.make(rootReviewForm, message, Snackbar.LENGTH_LONG);
        activeSnackbar.show();
    }

    private void showRetrySnackbar(String message, Runnable retryAction) {
        dismissSnackbar();
        activeSnackbar = Snackbar.make(rootReviewForm, message, Snackbar.LENGTH_LONG)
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
        if (prefillCall != null) {
            prefillCall.cancel();
            prefillCall = null;
        }
        if (submitCall != null) {
            submitCall.cancel();
            submitCall = null;
        }
        dismissSnackbar();
        super.onDestroy();
    }
}
