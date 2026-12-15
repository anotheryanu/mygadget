package com.mygadget.app;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.bumptech.glide.Glide;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.snackbar.Snackbar;
import com.mygadget.app.adapters.ProductAdapter;
import com.mygadget.app.adapters.ReviewAdapter;
import com.mygadget.app.api.ApiClient;
import com.mygadget.app.api.ApiService;
import com.mygadget.app.utils.ApiUtils;
import com.mygadget.app.utils.InsetsHelper;
import com.mygadget.app.utils.OrderStatusHelper;
import com.mygadget.app.utils.TokenManager;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class DetailProductActivity extends AppCompatActivity {

    private static final int FAVORITES_CHECK_LIMIT = 100;

    private ImageView imgDetail;
    private ImageButton btnTopFavorite;
    private TextView tvCategory, tvName, tvBrand, tvPrice, tvStock, tvDesc, tvSpecs, tvDetailError;
    private LinearLayout layoutSpecs;
    private View layoutDetailError;
    private View layoutDetailBottomBar;
    private MaterialButton btnFavorite;
    private MaterialButton btnAddToCart;
    private ProgressBar progressDetail;
    private Snackbar activeSnackbar;

    // Section Ulasan
    private View dividerDetailReviews;
    private View sectionDetailReviews;
    private ProgressBar progressDetailReviews;
    private TextView tvDetailRatingAvg;
    private TextView tvDetailRatingCount;
    private LinearLayout layoutDetailRatingDistribution;
    private MaterialButton btnDetailWriteReview;
    private TextView tvDetailReviewPolicy;
    private LinearLayout layoutDetailLatestReviews;
    private TextView tvDetailReviewsEmpty;
    private MaterialButton btnDetailSeeAllReviews;

    private TokenManager tokenManager;
    private ApiService apiService;

    private int productId;
    private String productName = "";
    private int productStock = 0;
    private boolean isProductLoaded = false;
    private boolean isAddingToCart = false;
    private int favoriteId = 0;
    private boolean isFavorite = false;
    private boolean isCheckingFavorite = false;
    private boolean isTogglingFavorite = false;
    private boolean hasLoadedReviewsOnce = false;
    private boolean hasReviewContent = false;
    private Map<String, Object> myReviewData = null;

    private Call<ResponseBody> detailCall;
    private Call<ResponseBody> favoriteCheckCall;
    private Call<ResponseBody> favoriteActionCall;
    private Call<ResponseBody> cartActionCall;
    private Call<ResponseBody> reviewsCall;
    private ActivityResultLauncher<Intent> reviewActivityLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_detail_product);

        MaterialToolbar toolbar = findViewById(R.id.toolbarDetail);
        toolbar.setNavigationOnClickListener(v -> finish());
        InsetsHelper.setDarkStatusBarIcons(this, true);
        InsetsHelper.applyToolbarStatusBarInset(toolbar);
        InsetsHelper.applyBottomNavBarInset(findViewById(R.id.layoutDetailBottomBar));

        imgDetail = findViewById(R.id.imgDetail);
        btnTopFavorite = findViewById(R.id.btnTopFavorite);
        tvCategory = findViewById(R.id.tvDetailCategory);
        tvName = findViewById(R.id.tvDetailName);
        tvBrand = findViewById(R.id.tvDetailBrand);
        tvPrice = findViewById(R.id.tvDetailPrice);
        tvStock = findViewById(R.id.tvDetailStock);
        tvDesc = findViewById(R.id.tvDetailDesc);
        tvSpecs = findViewById(R.id.tvDetailSpecs);
        layoutSpecs = findViewById(R.id.layoutDetailSpecs);
        layoutDetailError = findViewById(R.id.layoutDetailError);
        layoutDetailBottomBar = findViewById(R.id.layoutDetailBottomBar);
        tvDetailError = findViewById(R.id.tvDetailError);
        btnFavorite = findViewById(R.id.btnAddFavorite);
        btnAddToCart = findViewById(R.id.btnAddToCart);
        progressDetail = findViewById(R.id.progressDetail);

        dividerDetailReviews = findViewById(R.id.dividerDetailReviews);
        sectionDetailReviews = findViewById(R.id.sectionDetailReviews);
        progressDetailReviews = findViewById(R.id.progressDetailReviews);
        tvDetailRatingAvg = findViewById(R.id.tvDetailRatingAvg);
        tvDetailRatingCount = findViewById(R.id.tvDetailRatingCount);
        layoutDetailRatingDistribution = findViewById(R.id.layoutDetailRatingDistribution);
        btnDetailWriteReview = findViewById(R.id.btnDetailWriteReview);
        tvDetailReviewPolicy = findViewById(R.id.tvDetailReviewPolicy);
        layoutDetailLatestReviews = findViewById(R.id.layoutDetailLatestReviews);
        tvDetailReviewsEmpty = findViewById(R.id.tvDetailReviewsEmpty);
        btnDetailSeeAllReviews = findViewById(R.id.btnDetailSeeAllReviews);

        tokenManager = new TokenManager(this);
        apiService = ApiClient.getClient(tokenManager).create(ApiService.class);

        reviewActivityLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (!isFinishing() && !isDestroyed() && productId > 0) {
                        loadProductReviews();
                    }
                }
        );

        productId = getIntent().getIntExtra("product_id", 0);
        int hintedFavoriteId = getIntent().getIntExtra(ProductAdapter.KEY_FAVORITE_ID, 0);
        if (hintedFavoriteId > 0) {
            favoriteId = hintedFavoriteId;
            isFavorite = true;
        }

        btnFavorite.setOnClickListener(v -> toggleFavorite());
        if (btnAddToCart != null) {
            btnAddToCart.setOnClickListener(v -> addToCart());
        }
        if (btnTopFavorite != null) {
            btnTopFavorite.setOnClickListener(v -> toggleFavorite());
        }
        if (btnDetailWriteReview != null) {
            btnDetailWriteReview.setOnClickListener(v -> openReviewForm());
        }
        if (btnDetailSeeAllReviews != null) {
            btnDetailSeeAllReviews.setOnClickListener(v -> openAllReviews());
        }
        View btnRetry = findViewById(R.id.btnDetailRetry);
        if (btnRetry != null) {
            btnRetry.setOnClickListener(v -> {
                if (productId > 0) {
                    loadProductDetail(productId);
                    checkFavoriteStatus(1);
                    loadProductReviews();
                }
            });
        }
        updateFavoriteButtonUi();
        updateAddToCartButtonUi();

        if (productId > 0) {
            loadProductDetail(productId);
            checkFavoriteStatus(1);
            loadProductReviews();
        } else {
            Toast.makeText(this, "ID Produk tidak valid", Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        InsetsHelper.setDarkStatusBarIcons(this, true);
        if (hasLoadedReviewsOnce && productId > 0) {
            loadProductReviews();
        }
    }

    // ---------------- TOGGLE FAVORIT ----------------

    private void checkFavoriteStatus(int page) {
        if (!tokenManager.isLoggedIn()) {
            isCheckingFavorite = false;
            updateFavoriteButtonUi();
            return;
        }

        if (page == 1) {
            isCheckingFavorite = true;
            updateFavoriteButtonUi();
        }

        if (favoriteCheckCall != null) {
            favoriteCheckCall.cancel();
        }
        favoriteCheckCall = apiService.getFavorites(page, FAVORITES_CHECK_LIMIT);
        favoriteCheckCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                if (response.code() == 401) return;

                if (response.isSuccessful() && response.body() != null) {
                    try {
                        Map<String, Object> result = ApiUtils.readJson(response.body());
                        if (result != null && result.get("data") instanceof List) {
                            List<?> items = (List<?>) result.get("data");
                            for (Object obj : items) {
                                if (!(obj instanceof Map)) continue;
                                Map<String, Object> fav = (Map<String, Object>) obj;
                                int favProductId = ApiUtils.getInt(fav, "product_id");
                                if (favProductId <= 0 && fav.get("product") instanceof Map) {
                                    favProductId = ApiUtils.getInt((Map<String, Object>) fav.get("product"), "id");
                                }
                                if (favProductId == productId) {
                                    int id = ApiUtils.getInt(fav, "id");
                                    if (id <= 0) id = ApiUtils.getInt(fav, ProductAdapter.KEY_FAVORITE_ID);
                                    favoriteId = id;
                                    isFavorite = id > 0;
                                    isCheckingFavorite = false;
                                    updateFavoriteButtonUi();
                                    return;
                                }
                            }

                            int totalPages = 1;
                            if (result.get("meta") instanceof Map) {
                                totalPages = ApiUtils.getInt((Map<String, Object>) result.get("meta"), "total_pages");
                            }
                            if (page < totalPages) {
                                checkFavoriteStatus(page + 1);
                                return;
                            }
                        }

                        favoriteId = 0;
                        isFavorite = false;
                    } catch (Exception e) {
                        if (BuildConfig.DEBUG) {
                            Log.d("DETAIL_API", "Cek favorit gagal parsing: " + e.getMessage());
                        }
                    }
                }

                isCheckingFavorite = false;
                updateFavoriteButtonUi();
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                isCheckingFavorite = false;
                updateFavoriteButtonUi();
            }
        });
    }

    private void toggleFavorite() {
        if (isCheckingFavorite || isTogglingFavorite) return;
        if (!tokenManager.isLoggedIn()) {
            Toast.makeText(this, "Silakan login untuk mengelola favorit", Toast.LENGTH_SHORT).show();
            return;
        }

        if (isFavorite && favoriteId > 0) {
            removeFromFavorite(favoriteId);
        } else {
            addToFavorite();
        }
    }

    private void addToFavorite() {
        isTogglingFavorite = true;
        updateFavoriteButtonUi();

        Map<String, Object> body = new HashMap<>();
        body.put("product_id", productId);

        if (favoriteActionCall != null) {
            favoriteActionCall.cancel();
        }
        favoriteActionCall = apiService.addFavorite(body);
        favoriteActionCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                isTogglingFavorite = false;

                if (response.code() == 401) return;

                if (response.isSuccessful()) {
                    int createdFavId = 0;
                    if (response.body() != null) {
                        try {
                            Map<String, Object> result = ApiUtils.readJson(response.body());
                            if (result != null && result.get("data") instanceof Map) {
                                createdFavId = ApiUtils.getInt((Map<String, Object>) result.get("data"), "id");
                            }
                        } catch (Exception ignored) {
                        }
                    }
                    isFavorite = true;
                    favoriteId = createdFavId;
                    updateFavoriteButtonUi();
                    Toast.makeText(DetailProductActivity.this, "Berhasil ditambahkan ke Favorit", Toast.LENGTH_SHORT).show();
                    if (favoriteId <= 0) {
                        checkFavoriteStatus(1);
                    }
                } else if (response.code() == 409) {
                    isFavorite = true;
                    updateFavoriteButtonUi();
                    Toast.makeText(DetailProductActivity.this, "Produk sudah ada di Favorit", Toast.LENGTH_SHORT).show();
                    checkFavoriteStatus(1);
                } else {
                    updateFavoriteButtonUi();
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    Toast.makeText(DetailProductActivity.this,
                            ApiUtils.errorMessage(error, "Gagal menambahkan ke favorit (HTTP " + response.code() + ")"),
                            Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                isTogglingFavorite = false;
                updateFavoriteButtonUi();
                Toast.makeText(DetailProductActivity.this, "Koneksi gagal, coba lagi", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void removeFromFavorite(int targetFavoriteId) {
        isTogglingFavorite = true;
        updateFavoriteButtonUi();

        if (favoriteActionCall != null) {
            favoriteActionCall.cancel();
        }
        favoriteActionCall = apiService.removeFavorite(targetFavoriteId);
        favoriteActionCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                isTogglingFavorite = false;

                if (response.code() == 401) return;

                if (response.isSuccessful() || response.code() == 404) {
                    favoriteId = 0;
                    isFavorite = false;
                    updateFavoriteButtonUi();
                    Toast.makeText(DetailProductActivity.this, "Berhasil dihapus dari Favorit", Toast.LENGTH_SHORT).show();
                } else {
                    updateFavoriteButtonUi();
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    Toast.makeText(DetailProductActivity.this,
                            ApiUtils.errorMessage(error, "Gagal menghapus favorit (HTTP " + response.code() + ")"),
                            Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                isTogglingFavorite = false;
                updateFavoriteButtonUi();
                Toast.makeText(DetailProductActivity.this, "Koneksi gagal, favorit belum terhapus", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void updateFavoriteButtonUi() {
        if (btnFavorite == null) return;

        boolean busy = isCheckingFavorite || isTogglingFavorite;
        btnFavorite.setEnabled(!busy);
        btnFavorite.setAlpha(busy ? 0.5f : 1.0f);
        if (btnTopFavorite != null) {
            btnTopFavorite.setEnabled(!busy);
            btnTopFavorite.setAlpha(busy ? 0.5f : 1.0f);
            btnTopFavorite.setImageResource(
                    isFavorite ? R.drawable.ic_favorite_filled : R.drawable.ic_favorite_border);
        }

        if (isFavorite) {
            btnFavorite.setContentDescription("Hapus dari Favorit");
            btnFavorite.setIconResource(R.drawable.ic_favorite_filled);
            btnFavorite.setBackgroundTintList(ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.status_error_bg)));
            btnFavorite.setStrokeColor(ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.status_error)));
            btnFavorite.setIconTint(ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.status_error)));
        } else {
            btnFavorite.setContentDescription("Tambah ke Favorit");
            btnFavorite.setIconResource(R.drawable.ic_favorite_border);
            btnFavorite.setBackgroundTintList(ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.surface_white)));
            btnFavorite.setStrokeColor(ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.primary_navy)));
            btnFavorite.setIconTint(ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.primary_navy)));
        }
    }

    // ---------------- TAMBAH KE KERANJANG ----------------

    private void updateAddToCartButtonUi() {
        if (btnAddToCart == null) return;

        if (isAddingToCart) {
            btnAddToCart.setEnabled(false);
            btnAddToCart.setText(R.string.cart_adding);
            return;
        }

        if (!isProductLoaded) {
            btnAddToCart.setEnabled(false);
            btnAddToCart.setText(R.string.cart_add_to_cart);
            return;
        }

        if (productStock <= 0) {
            btnAddToCart.setEnabled(false);
            btnAddToCart.setText(R.string.cart_stock_out);
            btnAddToCart.setBackgroundTintList(ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.border_default)));
            btnAddToCart.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
            btnAddToCart.setIconTint(ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.text_secondary)));
        } else {
            btnAddToCart.setEnabled(true);
            btnAddToCart.setText(R.string.cart_add_to_cart);
            btnAddToCart.setBackgroundTintList(ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.primary_navy)));
            btnAddToCart.setTextColor(ContextCompat.getColor(this, R.color.white));
            btnAddToCart.setIconTint(ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.white)));
        }
    }

    private void addToCart() {
        if (isAddingToCart || !isProductLoaded || productStock <= 0 || productId <= 0) return;
        if (!tokenManager.isLoggedIn()) {
            Toast.makeText(this, "Silakan login untuk menambahkan ke keranjang", Toast.LENGTH_SHORT).show();
            return;
        }

        isAddingToCart = true;
        updateAddToCartButtonUi();

        Map<String, Object> body = new HashMap<>();
        body.put("product_id", productId);
        body.put("quantity", 1);

        if (cartActionCall != null) {
            cartActionCall.cancel();
        }
        cartActionCall = apiService.addToCart(body);
        cartActionCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                isAddingToCart = false;
                updateAddToCartButtonUi();

                if (response.code() == 401) return;

                if (response.isSuccessful()) {
                    showCartSnackbar(getString(R.string.cart_added_snackbar), true);
                } else if (response.code() == 409) {
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.getString(error, "message", "Stok produk tidak mencukupi");
                    showCartSnackbar(msg, false);
                } else {
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(error, "Gagal menambahkan ke keranjang (HTTP " + response.code() + ")");
                    showCartSnackbar(msg, false);
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                isAddingToCart = false;
                updateAddToCartButtonUi();
                showCartSnackbar("Koneksi gagal, coba lagi", false);
            }
        });
    }

    private void showCartSnackbar(String message, boolean withViewCartAction) {
        if (isFinishing() || isDestroyed()) return;
        View anchor = findViewById(android.R.id.content);
        if (anchor == null) return;
        if (activeSnackbar != null) {
            activeSnackbar.dismiss();
            activeSnackbar = null;
        }
        activeSnackbar = Snackbar.make(anchor, message, Snackbar.LENGTH_LONG);
        if (layoutDetailBottomBar != null) {
            activeSnackbar.setAnchorView(layoutDetailBottomBar);
        }
        if (withViewCartAction) {
            activeSnackbar.setAction(R.string.cart_view_action, v -> {
                if (!isFinishing() && !isDestroyed()) {
                    startActivity(new Intent(DetailProductActivity.this, CartActivity.class));
                }
            });
        }
        activeSnackbar.show();
    }

    // ---------------- MUAT DETAIL PRODUK ----------------

    private void loadProductDetail(int id) {
        if (layoutDetailError != null) {
            layoutDetailError.setVisibility(View.GONE);
        }
        if (progressDetail != null) {
            progressDetail.setVisibility(View.VISIBLE);
        }

        if (detailCall != null) {
            detailCall.cancel();
        }
        detailCall = apiService.getProductDetail(id);
        detailCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                if (progressDetail != null) {
                    progressDetail.setVisibility(View.GONE);
                }

                if (response.code() == 401) return;

                if (response.isSuccessful() && response.body() != null) {
                    try {
                        Map<String, Object> responseMap = ApiUtils.readJson(response.body());
                        if (BuildConfig.DEBUG) {
                            Log.d("DETAIL_API", "Detail produk dimuat untuk id=" + id);
                        }

                        if (responseMap != null && responseMap.get("data") instanceof Map) {
                            Map<String, Object> data = (Map<String, Object>) responseMap.get("data");

                            String category = ApiUtils.getString(data, "category", "Gadget");
                            String name = ApiUtils.getString(data, "name", "-");
                            productName = name;
                            String brand = ApiUtils.getString(data, "brand", "-");
                            String desc = ApiUtils.getString(data, "description", "-");
                            if (desc.trim().isEmpty()) desc = "-";
                            String imageUrl = ApiUtils.getString(data, "image_url", "");

                            long price = ApiUtils.getLong(data, "price");
                            int stock = ApiUtils.getInt(data, "stock");
                            int weightGram = ApiUtils.getInt(data, "weight_gram");
                            productStock = stock;
                            isProductLoaded = true;
                            updateAddToCartButtonUi();

                            tvCategory.setText(category.isEmpty() ? "Gadget" : category);
                            tvName.setText(name);
                            tvBrand.setText(brand);
                            tvDesc.setText(desc);

                            if (stock > 0) {
                                tvStock.setText("Stok Tersedia (" + stock + ")");
                                tvStock.setBackgroundResource(R.drawable.bg_badge_success);
                                tvStock.setTextColor(ContextCompat.getColor(DetailProductActivity.this, R.color.status_success_text));
                            } else {
                                tvStock.setText("Stok Habis");
                                tvStock.setBackgroundResource(R.drawable.bg_badge_error);
                                tvStock.setTextColor(ContextCompat.getColor(DetailProductActivity.this, R.color.status_error_text));
                            }

                            tvPrice.setText(ApiUtils.formatRupiah(price));

                            bindSpecifications(data.get("specifications"), weightGram);

                            if (!imageUrl.isEmpty() && !isFinishing() && !isDestroyed()) {
                                Glide.with(DetailProductActivity.this)
                                        .load(imageUrl)
                                        .placeholder(R.drawable.ic_image_placeholder)
                                        .error(R.drawable.ic_image_placeholder)
                                        .into(imgDetail);
                            }
                        } else {
                            showDetailError("Format data produk tidak dikenali.");
                        }
                    } catch (Exception e) {
                        if (BuildConfig.DEBUG) {
                            Log.e("DETAIL_API", "Gagal memuat detail: " + e.getMessage());
                        }
                        showDetailError("Terjadi kendala saat membaca detail produk.");
                    }
                } else {
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    String msg = ApiUtils.errorMessage(error, "Gagal memuat detail (HTTP " + response.code() + ")");
                    showDetailError(msg);
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                if (progressDetail != null) {
                    progressDetail.setVisibility(View.GONE);
                }
                showDetailError("Koneksi gagal, periksa jaringan Anda lalu coba lagi.");
            }
        });
    }

    private void showDetailError(String message) {
        if (tvDetailError != null) tvDetailError.setText(message);
        if (layoutDetailError != null) layoutDetailError.setVisibility(View.VISIBLE);
    }

    private void bindSpecifications(Object specsObj, int weightGram) {
        if (layoutSpecs != null) {
            layoutSpecs.removeAllViews();
        }
        if (layoutSpecs != null) {
            LayoutInflater inflater = LayoutInflater.from(this);
            int rowCount = 0;
            boolean hasWeightSpec = false;

            if (specsObj instanceof Map && !((Map<?, ?>) specsObj).isEmpty()) {
                Map<?, ?> specs = (Map<?, ?>) specsObj;
                for (Map.Entry<?, ?> entry : specs.entrySet()) {
                    if (entry.getKey() == null) continue;
                    String key = entry.getKey().toString().trim();
                    if (key.isEmpty()) continue;
                    if ("berat".equalsIgnoreCase(key)) {
                        hasWeightSpec = true;
                    }
                    Object valObj = entry.getValue();
                    String val = valObj != null && !valObj.toString().trim().isEmpty()
                            ? valObj.toString().trim()
                            : "-";

                    View row = inflater.inflate(R.layout.item_spec_row, layoutSpecs, false);
                    ImageView icon = row.findViewById(R.id.imgSpecIcon);
                    TextView tvKey = row.findViewById(R.id.tvSpecKey);
                    TextView tvVal = row.findViewById(R.id.tvSpecValue);

                    icon.setImageResource(resolveSpecIcon(key));
                    tvKey.setText(key);
                    tvVal.setText(val);
                    layoutSpecs.addView(row);
                    rowCount++;
                }
            }

            if (weightGram > 0 && !hasWeightSpec) {
                View row = inflater.inflate(R.layout.item_spec_row, layoutSpecs, false);
                ImageView icon = row.findViewById(R.id.imgSpecIcon);
                TextView tvKey = row.findViewById(R.id.tvSpecKey);
                TextView tvVal = row.findViewById(R.id.tvSpecValue);

                icon.setImageResource(R.drawable.ic_spec_info);
                tvKey.setText(R.string.product_weight_spec_label);
                tvVal.setText(OrderStatusHelper.formatWeight(weightGram));
                layoutSpecs.addView(row);
                rowCount++;
            }

            if (rowCount > 0) {
                layoutSpecs.setVisibility(View.VISIBLE);
                tvSpecs.setVisibility(View.GONE);
                return;
            }
        }
        if (layoutSpecs != null) layoutSpecs.setVisibility(View.GONE);
        tvSpecs.setText("-");
        tvSpecs.setVisibility(View.VISIBLE);
    }

    private int resolveSpecIcon(String key) {
        String k = key.toLowerCase(Locale.ROOT);
        if (k.contains("ram") || k.contains("cpu") || k.contains("chip") || k.contains("proc")) {
            return R.drawable.ic_spec_chip;
        }
        if (k.contains("stor") || k.contains("rom") || k.contains("mem") || k.contains("ssd") || k.contains("kapasitas")) {
            return R.drawable.ic_spec_storage;
        }
        if (k.contains("kam") || k.contains("cam")) {
            return R.drawable.ic_spec_camera;
        }
        if (k.contains("bat") || k.contains("daya") || k.contains("charg")) {
            return R.drawable.ic_spec_battery;
        }
        if (k.contains("layar") || k.contains("disp") || k.contains("screen")) {
            return R.drawable.ic_spec_display;
        }
        return R.drawable.ic_spec_info;
    }

    // ---------------- ULASAN PRODUK ----------------

    private void loadProductReviews() {
        if (productId <= 0 || sectionDetailReviews == null) return;
        hasLoadedReviewsOnce = true;

        if (dividerDetailReviews != null) dividerDetailReviews.setVisibility(View.VISIBLE);
        sectionDetailReviews.setVisibility(View.VISIBLE);
        if (progressDetailReviews != null) progressDetailReviews.setVisibility(View.VISIBLE);

        if (reviewsCall != null) {
            reviewsCall.cancel();
        }
        reviewsCall = apiService.getProductReviews(productId, 1, 3);
        reviewsCall.enqueue(new Callback<ResponseBody>() {
            @Override
            @SuppressWarnings("unchecked")
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                if (progressDetailReviews != null) progressDetailReviews.setVisibility(View.GONE);
                if (response.code() == 401) return;

                if (response.isSuccessful() && response.body() != null) {
                    try {
                        Map<String, Object> body = ApiUtils.readJson(response.body());
                        if (body != null) {
                            bindReviewSection(body);
                            hasReviewContent = true;
                            return;
                        }
                    } catch (Exception e) {
                        if (BuildConfig.DEBUG) {
                            Log.e("DETAIL_API", "Gagal parse ulasan produk: " + e.getMessage());
                        }
                    }
                }
                handleReviewsLoadFailure();
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                if (progressDetailReviews != null) progressDetailReviews.setVisibility(View.GONE);
                handleReviewsLoadFailure();
            }
        });
    }

    @SuppressWarnings("unchecked")
    private void bindReviewSection(@NonNull Map<String, Object> body) {
        if (dividerDetailReviews != null) dividerDetailReviews.setVisibility(View.VISIBLE);
        if (sectionDetailReviews != null) sectionDetailReviews.setVisibility(View.VISIBLE);

        Map<String, Object> summary = body.get("summary") instanceof Map
                ? (Map<String, Object>) body.get("summary")
                : null;

        int count = summary != null ? ApiUtils.getInt(summary, "count") : 0;
        double average = summary != null ? ApiUtils.getDouble(summary, "average", 0.0) : 0.0;
        boolean canReview = summary != null && Boolean.TRUE.equals(summary.get("can_review"));
        myReviewData = (summary != null && summary.get("my_review") instanceof Map)
                ? (Map<String, Object>) summary.get("my_review")
                : null;

        Locale localeID = Locale.forLanguageTag("id-ID");
        if (tvDetailRatingAvg != null) {
            tvDetailRatingAvg.setText(count > 0 && average > 0.0
                    ? String.format(localeID, "%.1f", average)
                    : "-");
        }
        if (tvDetailRatingCount != null) {
            tvDetailRatingCount.setText(count > 0
                    ? getString(R.string.review_count_label, count)
                    : getString(R.string.review_no_reviews_short));
        }

        // Bar distribusi bintang 5 ke 1
        if (layoutDetailRatingDistribution != null) {
            layoutDetailRatingDistribution.removeAllViews();
            Map<String, Object> dist = (summary != null && summary.get("distribution") instanceof Map)
                    ? (Map<String, Object>) summary.get("distribution")
                    : null;
            LayoutInflater inflater = LayoutInflater.from(this);
            for (int star = 5; star >= 1; star--) {
                View row = inflater.inflate(R.layout.item_rating_bar_row, layoutDetailRatingDistribution, false);
                TextView tvStar = row.findViewById(R.id.tvDistStarLabel);
                ProgressBar pbDist = row.findViewById(R.id.progressDistBar);
                TextView tvCount = row.findViewById(R.id.tvDistCount);

                int starCount = dist != null ? ApiUtils.getInt(dist, String.valueOf(star)) : 0;
                int pct = count > 0 ? Math.round((starCount * 100f) / count) : 0;

                tvStar.setText(String.valueOf(star));
                pbDist.setProgress(pct);
                tvCount.setText(String.valueOf(starCount));
                layoutDetailRatingDistribution.addView(row);
            }
        }

        // Tombol Tulis / Edit Ulasanmu atau keterangan pembeli
        if (myReviewData != null && ApiUtils.getInt(myReviewData, "id") > 0) {
            if (btnDetailWriteReview != null) {
                btnDetailWriteReview.setText(R.string.review_edit_mine_action);
                btnDetailWriteReview.setVisibility(View.VISIBLE);
            }
            if (tvDetailReviewPolicy != null) tvDetailReviewPolicy.setVisibility(View.GONE);
        } else if (canReview) {
            if (btnDetailWriteReview != null) {
                btnDetailWriteReview.setText(R.string.review_write_action);
                btnDetailWriteReview.setVisibility(View.VISIBLE);
            }
            if (tvDetailReviewPolicy != null) tvDetailReviewPolicy.setVisibility(View.GONE);
        } else {
            if (btnDetailWriteReview != null) btnDetailWriteReview.setVisibility(View.GONE);
            if (tvDetailReviewPolicy != null) tvDetailReviewPolicy.setVisibility(View.VISIBLE);
        }

        // 3 ulasan terbaru
        if (layoutDetailLatestReviews != null) {
            layoutDetailLatestReviews.removeAllViews();
            List<?> rawList = body.get("data") instanceof List ? (List<?>) body.get("data") : null;
            int rendered = 0;
            if (rawList != null) {
                LayoutInflater inflater = LayoutInflater.from(this);
                for (Object obj : rawList) {
                    if (rendered >= 3) break;
                    if (!(obj instanceof Map)) continue;
                    View itemView = inflater.inflate(R.layout.item_review, layoutDetailLatestReviews, false);
                    ReviewAdapter.ViewHolder holder = new ReviewAdapter.ViewHolder(itemView);
                    ReviewAdapter.bindReviewView(this, holder, (Map<String, Object>) obj, false, null);
                    layoutDetailLatestReviews.addView(itemView);
                    rendered++;
                }
            }
            if (tvDetailReviewsEmpty != null) {
                tvDetailReviewsEmpty.setVisibility(rendered == 0 ? View.VISIBLE : View.GONE);
            }
        }

        if (btnDetailSeeAllReviews != null) {
            btnDetailSeeAllReviews.setVisibility(count > 0 ? View.VISIBLE : View.GONE);
        }
    }

    /** Gagal memuat ulasan tidak boleh mengganggu tampilan detail produk. */
    private void handleReviewsLoadFailure() {
        if (!hasReviewContent) {
            if (dividerDetailReviews != null) dividerDetailReviews.setVisibility(View.GONE);
            if (sectionDetailReviews != null) sectionDetailReviews.setVisibility(View.GONE);
        }
        if (isProductLoaded) {
            showReviewsRetrySnackbar();
        }
    }

    private void showReviewsRetrySnackbar() {
        if (isFinishing() || isDestroyed()) return;
        View anchor = findViewById(android.R.id.content);
        if (anchor == null) return;
        if (activeSnackbar != null) {
            activeSnackbar.dismiss();
            activeSnackbar = null;
        }
        activeSnackbar = Snackbar.make(anchor, R.string.review_load_error, Snackbar.LENGTH_LONG)
                .setAction(R.string.action_retry, v -> loadProductReviews());
        if (layoutDetailBottomBar != null) {
            activeSnackbar.setAnchorView(layoutDetailBottomBar);
        }
        activeSnackbar.show();
    }

    private void openReviewForm() {
        Intent intent = new Intent(this, ReviewFormActivity.class);
        intent.putExtra(ReviewFormActivity.EXTRA_PRODUCT_ID, productId);
        intent.putExtra(ReviewFormActivity.EXTRA_PRODUCT_NAME, productName);
        if (myReviewData != null) {
            int existingId = ApiUtils.getInt(myReviewData, "id");
            if (existingId > 0) {
                intent.putExtra(ReviewFormActivity.EXTRA_REVIEW_ID, existingId);
                intent.putExtra(ReviewFormActivity.EXTRA_RATING, ApiUtils.getInt(myReviewData, "rating"));
                intent.putExtra(ReviewFormActivity.EXTRA_COMMENT, ApiUtils.getString(myReviewData, "comment", ""));
            }
        }
        reviewActivityLauncher.launch(intent);
    }

    private void openAllReviews() {
        Intent intent = new Intent(this, ProductReviewsActivity.class);
        intent.putExtra(ProductReviewsActivity.EXTRA_PRODUCT_ID, productId);
        intent.putExtra(ProductReviewsActivity.EXTRA_PRODUCT_NAME, productName);
        reviewActivityLauncher.launch(intent);
    }

    @Override
    protected void onDestroy() {
        if (detailCall != null) {
            detailCall.cancel();
            detailCall = null;
        }
        if (favoriteCheckCall != null) {
            favoriteCheckCall.cancel();
            favoriteCheckCall = null;
        }
        if (favoriteActionCall != null) {
            favoriteActionCall.cancel();
            favoriteActionCall = null;
        }
        if (cartActionCall != null) {
            cartActionCall.cancel();
            cartActionCall = null;
        }
        if (reviewsCall != null) {
            reviewsCall.cancel();
            reviewsCall = null;
        }
        if (activeSnackbar != null) {
            activeSnackbar.dismiss();
            activeSnackbar = null;
        }
        super.onDestroy();
    }
}
