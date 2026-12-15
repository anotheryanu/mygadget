package com.mygadget.app;

import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import com.bumptech.glide.Glide;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputEditText;
import com.mygadget.app.api.ApiClient;
import com.mygadget.app.api.ApiService;
import com.mygadget.app.utils.ApiUtils;
import com.mygadget.app.utils.ImageCompressor;
import com.mygadget.app.utils.InsetsHelper;
import com.mygadget.app.utils.TokenManager;

import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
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
 * Form tambah/edit produk untuk admin (termasuk input spesifikasi key-value).
 * Gambar diunggah lewat multipart ke POST /api/uploads, lalu URL hasilnya
 * dikirim bersama data produk ke POST /api/products atau PUT /api/products/{id}.
 */
public class ProductFormActivity extends AppCompatActivity {

    public static final String EXTRA_PRODUCT_ID = "product_id";

    private static final String[] CATEGORIES = {
            "Smartphone", "Laptop", "Tablet", "Smartwatch", "Headphone", "Earbuds", "Aksesoris"
    };

    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();

    private TextInputEditText etName, etBrand, etPrice, etStock, etWeight, etDescription, etSpecifications;
    private MaterialAutoCompleteTextView actCategory;
    private ImageView imgPreview;
    private MaterialButton btnSave, btnPickImage;
    private ProgressBar progressBar;
    private MaterialToolbar toolbar;

    private ApiService apiService;
    private Call<ResponseBody> loadCall;
    private Call<ResponseBody> uploadCall;
    private Call<ResponseBody> submitCall;
    private int productId;
    private Uri selectedImageUri;
    private String currentImageUrl = "";

    private final ActivityResultLauncher<String> imagePicker =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri != null && !isFinishing() && !isDestroyed()) {
                    selectedImageUri = uri;
                    Glide.with(this).load(uri).into(imgPreview);
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_product_form);

        toolbar = findViewById(R.id.toolbarForm);
        toolbar.setNavigationOnClickListener(v -> finish());
        InsetsHelper.setDarkStatusBarIcons(this, true);
        InsetsHelper.applyToolbarStatusBarInset(toolbar);
        InsetsHelper.applyBottomNavAndImeInset(findViewById(R.id.scrollProductForm));

        etName = findViewById(R.id.etFormName);
        etBrand = findViewById(R.id.etFormBrand);
        etPrice = findViewById(R.id.etFormPrice);
        etStock = findViewById(R.id.etFormStock);
        etWeight = findViewById(R.id.etFormWeight);
        etDescription = findViewById(R.id.etFormDescription);
        etSpecifications = findViewById(R.id.etFormSpecifications);
        actCategory = findViewById(R.id.actFormCategory);
        imgPreview = findViewById(R.id.imgFormPreview);
        btnSave = findViewById(R.id.btnSaveProduct);
        btnPickImage = findViewById(R.id.btnPickImage);
        progressBar = findViewById(R.id.progressForm);

        ArrayAdapter<String> categoryAdapter = new ArrayAdapter<>(
                this, android.R.layout.simple_list_item_1, CATEGORIES);
        actCategory.setAdapter(categoryAdapter);

        TokenManager tokenManager = new TokenManager(this);
        apiService = ApiClient.getClient(tokenManager).create(ApiService.class);

        productId = getIntent().getIntExtra(EXTRA_PRODUCT_ID, 0);

        if (productId > 0) {
            toolbar.setTitle("Edit Produk");
            btnSave.setText("Update Produk");
            loadProduct(productId);
        } else {
            toolbar.setTitle("Tambah Produk");
            btnSave.setText("Simpan Produk");
            actCategory.setText(CATEGORIES[0], false);
            etWeight.setText("500");
        }

        btnPickImage.setOnClickListener(v -> imagePicker.launch("image/*"));
        View cardPreview = findViewById(R.id.cardFormPreview);
        if (cardPreview != null) {
            cardPreview.setOnClickListener(v -> imagePicker.launch("image/*"));
        }
        btnSave.setOnClickListener(v -> save());
    }

    // ---------------- LOAD DATA (mode edit) ----------------

    private void loadProduct(int id) {
        setLoading(true);

        if (loadCall != null) {
            loadCall.cancel();
        }
        loadCall = apiService.getProductDetail(id);
        loadCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                setLoading(false);

                if (response.isSuccessful() && response.body() != null) {
                    try {
                        Map<String, Object> result = ApiUtils.readJson(response.body());
                        if (result != null && result.get("data") instanceof Map) {
                            Map<String, Object> data = (Map<String, Object>) result.get("data");

                            etName.setText(ApiUtils.getString(data, "name", ""));
                            etBrand.setText(ApiUtils.getString(data, "brand", ""));
                            etPrice.setText(String.valueOf(ApiUtils.getLong(data, "price")));
                            etStock.setText(String.valueOf(ApiUtils.getInt(data, "stock")));
                            int weightGram = ApiUtils.getInt(data, "weight_gram");
                            etWeight.setText(String.valueOf(weightGram > 0 ? weightGram : 500));
                            etDescription.setText(ApiUtils.getString(data, "description", ""));

                            String category = ApiUtils.getString(data, "category", "");
                            if (!category.isEmpty()) {
                                actCategory.setText(category, false);
                            }

                            // Muat spesifikasi JSON lama ke format "Kunci: Nilai" per baris
                            Object specsObj = data.get("specifications");
                            if (specsObj instanceof Map && !((Map<?, ?>) specsObj).isEmpty()) {
                                StringBuilder sb = new StringBuilder();
                                for (Map.Entry<?, ?> entry : ((Map<?, ?>) specsObj).entrySet()) {
                                    if (entry.getKey() == null) continue;
                                    if (sb.length() > 0) sb.append("\n");
                                    sb.append(entry.getKey().toString().trim())
                                            .append(": ")
                                            .append(entry.getValue() != null ? entry.getValue().toString().trim() : "");
                                }
                                etSpecifications.setText(sb.toString());
                            } else {
                                etSpecifications.setText("");
                            }

                            currentImageUrl = ApiUtils.getString(data, "image_url", "");
                            if (!currentImageUrl.isEmpty() && !isFinishing() && !isDestroyed()) {
                                Glide.with(ProductFormActivity.this)
                                        .load(currentImageUrl)
                                        .placeholder(R.drawable.ic_image_placeholder)
                                        .error(R.drawable.ic_image_placeholder)
                                        .into(imgPreview);
                            }
                        } else {
                            Toast.makeText(ProductFormActivity.this, "Detail produk tidak ditemukan", Toast.LENGTH_SHORT).show();
                            finish();
                        }
                    } catch (Exception e) {
                        e.printStackTrace();
                        Toast.makeText(ProductFormActivity.this, "Gagal membaca detail produk", Toast.LENGTH_SHORT).show();
                        finish();
                    }
                } else if (response.code() != 401) {
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    Toast.makeText(ProductFormActivity.this,
                            ApiUtils.errorMessage(error, "Gagal memuat produk (HTTP " + response.code() + ")"),
                            Toast.LENGTH_LONG).show();
                    finish();
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                setLoading(false);
                Toast.makeText(ProductFormActivity.this, "Koneksi gagal: " + t.getMessage(), Toast.LENGTH_LONG).show();
                finish();
            }
        });
    }

    // ---------------- SIMPAN ----------------

    private void save() {
        Map<String, String> parsedSpecs = validateAndParseSpecifications();
        if (parsedSpecs == null) return; // error spesifikasi sudah ditampilkan pada field
        if (!validateForm()) return;

        setLoading(true);

        if (selectedImageUri != null) {
            uploadImageThenSave(parsedSpecs);
        } else {
            submitProduct(currentImageUrl, parsedSpecs);
        }
    }

    private void uploadImageThenSave(final Map<String, String> specsMap) {
        final Uri source = selectedImageUri;
        if (source == null) {
            submitProduct(currentImageUrl, specsMap);
            return;
        }

        ioExecutor.execute(() -> {
            final ImageCompressor.Result compressed;
            try {
                compressed = ImageCompressor.compress(ProductFormActivity.this, source);
            } catch (IOException e) {
                Log.e("PRODUCT_FORM", "Kompresi gambar gagal: " + e.getMessage(), e);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    setLoading(false);
                    Toast.makeText(ProductFormActivity.this,
                            "Gambar gagal dibaca/dikompres: " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
                return;
            } catch (OutOfMemoryError e) {
                Log.e("PRODUCT_FORM", "Kompresi gambar kehabisan memori", e);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    setLoading(false);
                    Toast.makeText(ProductFormActivity.this,
                            "Gambar terlalu besar untuk diproses. Pilih gambar lain.", Toast.LENGTH_LONG).show();
                });
                return;
            }

            runOnUiThread(() -> uploadCompressedImage(compressed, specsMap));
        });
    }

    private void uploadCompressedImage(ImageCompressor.Result compressed, final Map<String, String> specsMap) {
        if (isFinishing() || isDestroyed()) return;

        MediaType mediaType = MediaType.parse(compressed.mimeType);
        RequestBody fileBody = RequestBody.create(mediaType, compressed.bytes);
        MultipartBody.Part part = MultipartBody.Part.createFormData(
                "image",
                "product_" + System.currentTimeMillis() + "." + compressed.extension,
                fileBody);

        if (uploadCall != null) {
            uploadCall.cancel();
        }
        uploadCall = apiService.uploadProductImage(part);
        uploadCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                if (response.isSuccessful() && response.body() != null) {
                    try {
                        Map<String, Object> result = ApiUtils.readJson(response.body());
                        if (result != null && result.get("data") instanceof Map) {
                            Map<String, Object> data = (Map<String, Object>) result.get("data");
                            String uploadedUrl = ApiUtils.getString(data, "image_url", "");
                            if (!uploadedUrl.isEmpty()) {
                                currentImageUrl = uploadedUrl;
                                selectedImageUri = null;
                                submitProduct(currentImageUrl, specsMap);
                                return;
                            }
                        }
                        setLoading(false);
                        Toast.makeText(ProductFormActivity.this, "URL gambar tidak diterima dari server", Toast.LENGTH_LONG).show();
                    } catch (Exception e) {
                        Log.e("PRODUCT_FORM", "Gagal membaca hasil upload", e);
                        setLoading(false);
                        Toast.makeText(ProductFormActivity.this, "Gagal membaca hasil upload", Toast.LENGTH_SHORT).show();
                    }
                } else {
                    setLoading(false);
                    if (response.code() == 401) return;
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    Toast.makeText(ProductFormActivity.this,
                            ApiUtils.errorMessage(error, "Upload gambar gagal (HTTP " + response.code() + ")"),
                            Toast.LENGTH_LONG).show();
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                setLoading(false);
                Toast.makeText(ProductFormActivity.this, "Upload gagal: " + t.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    private void submitProduct(String imageUrl, Map<String, String> specsMap) {
        Map<String, Object> body = new HashMap<>();
        body.put("name", textOf(etName).trim());
        body.put("category", actCategory.getText().toString().trim());
        body.put("brand", textOf(etBrand).trim());
        body.put("price", Long.parseLong(textOf(etPrice).trim()));
        body.put("stock", Integer.parseInt(textOf(etStock).trim()));
        body.put("weight_gram", Integer.parseInt(textOf(etWeight).trim()));
        body.put("image_url", imageUrl != null ? imageUrl : "");
        body.put("description", textOf(etDescription).trim());
        // Kirim LinkedHashMap non-null (kosong -> {}) agar Gson selalu menyertakan key "specifications"
        body.put("specifications", specsMap != null ? specsMap : new LinkedHashMap<>());

        if (submitCall != null) {
            submitCall.cancel();
        }
        submitCall = productId > 0
                ? apiService.updateProduct(productId, body)
                : apiService.createProduct(body);

        submitCall.enqueue(new Callback<ResponseBody>() {
            @Override
            public void onResponse(@NonNull Call<ResponseBody> call, @NonNull Response<ResponseBody> response) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                setLoading(false);

                if (response.isSuccessful()) {
                    Toast.makeText(ProductFormActivity.this,
                            productId > 0 ? "Produk berhasil diperbarui" : "Produk berhasil ditambahkan",
                            Toast.LENGTH_SHORT).show();
                    setResult(RESULT_OK);
                    finish();
                } else if (response.code() != 401) {
                    Map<String, Object> error = ApiUtils.readError(response.errorBody());
                    Toast.makeText(ProductFormActivity.this,
                            ApiUtils.errorMessage(error, "Gagal menyimpan produk (HTTP " + response.code() + ")"),
                            Toast.LENGTH_LONG).show();
                }
            }

            @Override
            public void onFailure(@NonNull Call<ResponseBody> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || call.isCanceled()) return;
                setLoading(false);
                Toast.makeText(ProductFormActivity.this, "Koneksi gagal: " + t.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    // ---------------- VALIDASI & HELPER ----------------

    /**
     * Parse input spesifikasi format "Kunci: Nilai" per baris menjadi LinkedHashMap.
     * @return Map (bisa kosong jika field kosong), atau null bila ada baris yang formatnya tidak valid.
     */
    private Map<String, String> validateAndParseSpecifications() {
        etSpecifications.setError(null);
        String raw = textOf(etSpecifications).trim();
        Map<String, String> map = new LinkedHashMap<>();
        if (raw.isEmpty()) {
            return map;
        }

        String[] lines = raw.split("\\r?\\n");
        Set<String> seenKeysLower = new HashSet<>();
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) continue;

            int colonIndex = line.indexOf(':');
            if (colonIndex <= 0 || colonIndex == line.length() - 1) {
                etSpecifications.setError("Baris " + (i + 1) + " harus berformat \"Kunci: Nilai\"");
                etSpecifications.requestFocus();
                return null;
            }
            String key = line.substring(0, colonIndex).trim();
            String value = line.substring(colonIndex + 1).trim();
            if (key.isEmpty() || value.isEmpty()) {
                etSpecifications.setError("Kunci dan nilai pada baris " + (i + 1) + " tidak boleh kosong");
                etSpecifications.requestFocus();
                return null;
            }
            String normalizedKey = key.toLowerCase(Locale.ROOT);
            if (!seenKeysLower.add(normalizedKey)) {
                etSpecifications.setError("Kunci spesifikasi \"" + key + "\" duplikat pada baris " + (i + 1));
                etSpecifications.requestFocus();
                return null;
            }
            map.put(key, value);
        }
        return map;
    }

    private boolean validateForm() {
        etName.setError(null);
        etBrand.setError(null);
        etPrice.setError(null);
        etStock.setError(null);
        etWeight.setError(null);

        String name = textOf(etName).trim();
        String brand = textOf(etBrand).trim();
        String category = actCategory.getText().toString().trim();
        String priceText = textOf(etPrice).trim();
        String stockText = textOf(etStock).trim();
        String weightText = textOf(etWeight).trim();

        if (name.length() < 2 || name.length() > 150) {
            etName.setError("Nama produk 2–150 karakter");
            etName.requestFocus();
            return false;
        }

        if (brand.isEmpty() || brand.length() > 100) {
            etBrand.setError("Merek wajib diisi (maks. 100 karakter)");
            etBrand.requestFocus();
            return false;
        }

        if (category.isEmpty()) {
            Toast.makeText(this, "Pilih kategori produk", Toast.LENGTH_SHORT).show();
            actCategory.requestFocus();
            return false;
        }

        long price;
        try {
            price = Long.parseLong(priceText);
        } catch (NumberFormatException e) {
            etPrice.setError("Harga harus berupa angka");
            etPrice.requestFocus();
            return false;
        }
        if (price < 0) {
            etPrice.setError("Harga tidak boleh negatif");
            etPrice.requestFocus();
            return false;
        }

        int stock;
        try {
            stock = Integer.parseInt(stockText);
        } catch (NumberFormatException e) {
            etStock.setError("Stok harus berupa angka");
            etStock.requestFocus();
            return false;
        }
        if (stock < 0) {
            etStock.setError("Stok tidak boleh negatif");
            etStock.requestFocus();
            return false;
        }

        int weight;
        try {
            weight = Integer.parseInt(weightText);
        } catch (NumberFormatException e) {
            etWeight.setError("Berat harus berupa angka (gram)");
            etWeight.requestFocus();
            return false;
        }
        if (weight < 1 || weight > 100000) {
            etWeight.setError("Berat harus antara 1 sampai 100.000 gram");
            etWeight.requestFocus();
            return false;
        }

        return true;
    }

    private static String textOf(TextInputEditText field) {
        return field.getText() != null ? field.getText().toString() : "";
    }

    private void setLoading(boolean loading) {
        progressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
        btnSave.setEnabled(!loading);
        btnPickImage.setEnabled(!loading);
    }

    @Override
    protected void onDestroy() {
        if (loadCall != null) {
            loadCall.cancel();
            loadCall = null;
        }
        if (uploadCall != null) {
            uploadCall.cancel();
            uploadCall = null;
        }
        if (submitCall != null) {
            submitCall.cancel();
            submitCall = null;
        }
        ioExecutor.shutdownNow();
        super.onDestroy();
    }
}
