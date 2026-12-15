package com.mygadget.app.api;

import com.mygadget.app.models.LoginRequest;
import java.util.Map; // <-- Ini import yang tadi hilang
import okhttp3.MultipartBody;
import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.DELETE;
import retrofit2.http.GET;
import retrofit2.http.Headers;
import retrofit2.http.Multipart;
import retrofit2.http.POST;
import retrofit2.http.PUT;
import retrofit2.http.Part;
import retrofit2.http.Path;
import retrofit2.http.Query;

public interface ApiService {

    @Headers({
            "Content-Type: application/json",
            "Accept: application/json"
    })
    @POST("api/login")
    Call<ResponseBody> login(@Body LoginRequest request);

    /** Registrasi akun baru. Body: name, email, password, password_confirmation. */
    @Headers({
            "Content-Type: application/json",
            "Accept: application/json"
    })
    @POST("api/register")
    Call<ResponseBody> register(@Body Map<String, Object> body);

    @GET("api/products")
    Call<ResponseBody> getProducts();

    /** Daftar produk berhalaman untuk Home (page mulai dari 1, limit maks. 100). */
    @GET("api/products")
    Call<ResponseBody> getProducts(@Query("page") int page,
                                   @Query("limit") int limit);

    /**
     * Katalog: pencarian + filter kategori.
     * Parameter yang bernilai null otomatis dihilangkan oleh Retrofit,
     * jadi backend menerima query string bersih (mis. hanya ?category=Laptop).
     */
    @GET("api/products")
    Call<ResponseBody> getProducts(@Query("search") String search,
                                   @Query("category") String category,
                                   @Query("limit") int limit);

    @GET("api/products/{id}")
    Call<ResponseBody> getProductDetail(@Path("id") int id);

    @GET("api/favorites")
    Call<ResponseBody> getFavorites();

    /** Daftar favorit berhalaman (page mulai dari 1, limit maks. 100). */
    @GET("api/favorites")
    Call<ResponseBody> getFavorites(@Query("page") int page,
                                    @Query("limit") int limit);

    @Headers({"Content-Type: application/json"})
    @POST("api/favorites")
    Call<ResponseBody> addFavorite(@Body Map<String, Object> body);

    @DELETE("api/favorites/{id}")
    Call<ResponseBody> removeFavorite(@Path("id") int favoriteId);

    @GET("api/profile")
    Call<ResponseBody> getProfile();

    /** Perbarui profil pengguna (name, email). */
    @Headers({"Content-Type: application/json", "Accept: application/json"})
    @PUT("api/profile")
    Call<ResponseBody> updateProfile(@Body Map<String, Object> body);

    // ================= ADMIN: CRUD PRODUK =================

    /** Tambah produk baru (admin). Body: name, category, brand, price, stock, weight_gram, image_url, description, specifications. */
    @Headers({"Content-Type: application/json", "Accept: application/json"})
    @POST("api/products")
    Call<ResponseBody> createProduct(@Body Map<String, Object> body);

    /** Edit produk (admin). Body mendukung weight_gram. Endpoint membaca id dari path. */
    @Headers({"Content-Type: application/json", "Accept: application/json"})
    @PUT("api/products/{id}")
    Call<ResponseBody> updateProduct(@Path("id") int id, @Body Map<String, Object> body);

    /** Hapus produk (admin). */
    @DELETE("api/products/{id}")
    Call<ResponseBody> deleteProduct(@Path("id") int id);

    /** Upload gambar produk (admin, multipart field "image"). */
    @Multipart
    @POST("api/uploads")
    Call<ResponseBody> uploadProductImage(@Part MultipartBody.Part image);

    // ================= ADMIN: KELOLA USER =================

    /** Daftar user berhalaman + pencarian & filter role (admin). */
    @GET("api/users")
    Call<ResponseBody> getUsers(@Query("page") int page,
                                @Query("limit") int limit,
                                @Query("search") String search,
                                @Query("role") String role);

    /** Ubah role user (admin). Body: {"role": "admin" | "user"}. */
    @Headers({"Content-Type: application/json", "Accept: application/json"})
    @PUT("api/users/{id}/role")
    Call<ResponseBody> updateUserRole(@Path("id") int userId, @Body Map<String, Object> body);

    /** Hapus user (admin). */
    @DELETE("api/users/{id}")
    Call<ResponseBody> deleteUser(@Path("id") int userId);

    // ================= KERANJANG BELANJA =================

    /** Ambil daftar keranjang beserta summary (total_items, total_price). */
    @GET("api/cart")
    Call<ResponseBody> getCart();

    /** Tambah produk ke keranjang. Body: product_id, quantity. */
    @Headers({"Content-Type: application/json", "Accept: application/json"})
    @POST("api/cart")
    Call<ResponseBody> addToCart(@Body Map<String, Object> body);

    /** Perbarui jumlah item keranjang. Body: quantity. */
    @Headers({"Content-Type: application/json", "Accept: application/json"})
    @PUT("api/cart/{id}")
    Call<ResponseBody> updateCartItem(@Path("id") int cartItemId, @Body Map<String, Object> body);

    /** Hapus satu baris item dari keranjang berdasarkan ID baris cart_items. */
    @DELETE("api/cart/{id}")
    Call<ResponseBody> deleteCartItem(@Path("id") int cartItemId);

    // ================= PENGIRIMAN & CHECKOUT & PESANAN =================

    /** Ambil daftar kurir & ongkos kirim simulasi berdasarkan isi keranjang user saat ini. */
    @GET("api/shipping/options")
    Call<ResponseBody> getShippingOptions();

    /**
     * Opsi pengiriman dengan tujuan opsional (Revisi 5/6).
     * Bila destinationId null, parameter destination_id TIDAK dikirim (Retrofit menghilangkan query null),
     * sehingga backend memakai tarif perkiraan/simulasi.
     */
    @GET("api/shipping/options")
    Call<ResponseBody> getShippingOptions(@Query("destination_id") Integer destinationId);

    /** Cari ID tujuan RajaOngkir (min. 3 karakter; maks. 10 hasil). 503 bila layanan tidak aktif. */
    @GET("api/shipping/destinations")
    Call<ResponseBody> searchDestinations(@Query("search") String search);

    /** Checkout keranjang menjadi pesanan baru. Body: recipient_name, recipient_phone, shipping_address, payment_method, courier_code (+ destination_id, destination_label). */
    @Headers({"Content-Type: application/json", "Accept: application/json"})
    @POST("api/orders")
    Call<ResponseBody> createOrder(@Body Map<String, Object> body);

    /** Daftar riwayat pesanan milik user login (berhalaman, filter status opsional). */
    @GET("api/orders")
    Call<ResponseBody> getOrders(@Query("page") int page,
                                 @Query("limit") int limit,
                                 @Query("status") String status);

    /** Detail satu pesanan beserta daftar items[]. */
    @GET("api/orders/{id}")
    Call<ResponseBody> getOrderDetail(@Path("id") int orderId);

    /** Pembayaran simulasi pesanan (khusus pemilik, status menunggu_pembayaran -> dibayar). */
    @POST("api/orders/{id}/pay")
    Call<ResponseBody> payOrder(@Path("id") int orderId);

    /** Batalkan pesanan (khusus pemilik, status menunggu_pembayaran -> dibatalkan, stok kembali). */
    @POST("api/orders/{id}/cancel")
    Call<ResponseBody> cancelOrder(@Path("id") int orderId);

    /** Buat atau ambil ulang Snap token & redirect_url Midtrans (Sandbox) untuk pesanan. */
    @Headers({"Accept: application/json"})
    @POST("api/orders/{id}/midtrans")
    Call<ResponseBody> createMidtransPayment(@Path("id") int orderId);

    /** Sinkronkan status pembayaran pesanan dari Midtrans Status API ke server lokal. */
    @Headers({"Accept: application/json"})
    @POST("api/orders/{id}/payment-sync")
    Call<ResponseBody> syncPayment(@Path("id") int orderId);

    /** Tandai pesanan diterima oleh pelanggan (khusus pemilik, status dikirim -> selesai). */
    @Headers({"Accept: application/json"})
    @POST("api/orders/{id}/complete")
    Call<ResponseBody> completeOrder(@Path("id") int orderId);

    // ================= ADMIN: KELOLA PESANAN =================

    /** Daftar semua pesanan dari seluruh pengguna (admin, berhalaman, filter status opsional). */
    @GET("api/admin/orders")
    Call<ResponseBody> getAdminOrders(@Query("page") int page,
                                      @Query("limit") int limit,
                                      @Query("status") String status);

    /** Majukan status pesanan satu langkah (admin: dibayar -> dikirim -> selesai). Body: {"status": "...", "tracking_number": "..." (wajib saat dikirim)}. */
    @Headers({"Content-Type: application/json", "Accept: application/json"})
    @PUT("api/admin/orders/{id}/status")
    Call<ResponseBody> updateAdminOrderStatus(@Path("id") int orderId, @Body Map<String, Object> body);

    // ================= ULASAN PRODUK =================

    /** Daftar ulasan produk berhalaman beserta ringkasan rating & distribusi. */
    @GET("api/products/{id}/reviews")
    Call<ResponseBody> getProductReviews(@Path("id") int productId,
                                         @Query("page") int page,
                                         @Query("limit") int limit);

    /** Kirim ulasan baru untuk produk (pembeli pesanan selesai). Body: rating (1..5), comment. */
    @Headers({"Content-Type: application/json", "Accept: application/json"})
    @POST("api/products/{id}/reviews")
    Call<ResponseBody> createReview(@Path("id") int productId, @Body Map<String, Object> body);

    /** Edit ulasan milik sendiri. Body: rating (1..5), comment. */
    @Headers({"Content-Type: application/json", "Accept: application/json"})
    @PUT("api/reviews/{id}")
    Call<ResponseBody> updateReview(@Path("id") int reviewId, @Body Map<String, Object> body);

    /** Hapus ulasan (pemilik atau admin). */
    @DELETE("api/reviews/{id}")
    Call<ResponseBody> deleteReview(@Path("id") int reviewId);

    // ================= ADMIN: STATISTIK PENJUALAN =================

    /** Ringkasan statistik penjualan & stok menipis (admin, hanya baca). Query days: 7 atau 30. */
    @GET("api/admin/stats")
    Call<ResponseBody> getAdminStats(@Query("days") int days);

    // ================= REFUND PER PRODUK =================

    /** Upload foto bukti refund (multipart field "image", maks. 2 MB). */
    @Multipart
    @POST("api/refunds/evidence")
    Call<ResponseBody> uploadRefundEvidence(@Part MultipartBody.Part image);

    /** Ajukan refund per produk untuk pesanan selesai. Body: reason, description, evidence_url, items[]. */
    @Headers({"Content-Type: application/json", "Accept: application/json"})
    @POST("api/orders/{id}/refunds")
    Call<ResponseBody> createRefund(@Path("id") int orderId, @Body Map<String, Object> body);

    /** Daftar pengajuan refund milik user login (berhalaman, filter status opsional). */
    @GET("api/refunds")
    Call<ResponseBody> getRefunds(@Query("page") int page,
                                  @Query("limit") int limit,
                                  @Query("status") String status);

    /** Detail satu pengajuan refund beserta daftar item (pemilik atau admin). */
    @GET("api/refunds/{id}")
    Call<ResponseBody> getRefundDetail(@Path("id") int refundId);

    /** Daftar semua pengajuan refund dari seluruh pengguna (admin, berhalaman, filter status & cari opsional). */
    @GET("api/admin/refunds")
    Call<ResponseBody> getAdminRefunds(@Query("page") int page,
                                       @Query("limit") int limit,
                                       @Query("status") String status,
                                       @Query("search") String search);

    /** Proses keputusan refund oleh admin. Body: {"action": "setuju"|"tolak", "admin_note": "..."}. */
    @Headers({"Content-Type: application/json", "Accept: application/json"})
    @PUT("api/admin/refunds/{id}")
    Call<ResponseBody> processAdminRefund(@Path("id") int refundId, @Body Map<String, Object> body);
}