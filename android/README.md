# MyGadget (Android)

**Your Gadget, Our Priority** — aplikasi katalog dan belanja gadget berbasis Android
Native (Java) yang terhubung ke REST API PHP Native + MariaDB. Aplikasi ini memungkinkan
pelanggan menjelajahi katalog gadget, menyimpan favorit, berbelanja, memilih kurir dan
tujuan pengiriman, membayar via Midtrans Sandbox, memantau timeline pesanan dan nomor
resi, memberi ulasan produk, serta mengajukan pengembalian dana (refund); administrator
mengelola produk, pengguna, pesanan, refund, dan melihat statistik penjualan.

> Proyek akademik mata kuliah **Pemrograman Mobile**, Program Studi Sistem dan Teknologi
> Informasi, Fakultas Teknik dan Ilmu Komputer, Universitas Muhammadiyah Kotabumi (T.A. 2026).
> Repository ini berisi **kode aplikasi Android**; backend ada di
> [anotheryanu/mygadget-backend](https://github.com/anotheryanu/mygadget-backend).

---

## 1. Fitur

### Pelanggan
- **Autentikasi** — registrasi & login berbasis JWT (token disimpan terenkripsi di
  `EncryptedSharedPreferences`), auto-logout saat token kedaluwarsa (HTTP 401).
- **Katalog** — pencarian kata kunci, filter 7 kategori, filter merek, dan pengurutan
  (terbaru/termurah/termahal); halaman detail dengan spesifikasi JSON.
- **Favorit** — tambah/hapus produk favorit (wishlist) yang tersimpan di server.
- **Keranjang & Checkout** — atur jumlah (dibatasi stok), pilih **tujuan dan kurir**
  (ongkir RajaOngkir, dengan **cadangan tarif simulasi** bila API tidak aktif), pilih
  metode bayar, lalu buat pesanan secara transaksional.
- **Pembayaran** — Midtrans Snap **Sandbox** melalui WebView internal, atau simulasi bayar.
- **Pesanan** — riwayat & detail pesanan, timeline status, **nomor resi** (dapat disalin),
  tombol **"Pesanan Diterima"**, serta pembatalan pesanan yang belum dibayar.
- **Ulasan** — tulis/edit/hapus ulasan bintang (1–5) khusus pembeli yang pesanannya selesai.
- **Refund** — ajukan refund **per produk** pada pesanan selesai (≤ 7 hari) dengan foto
  bukti; lihat status dan catatan admin pada daftar/detail refund.

### Admin
- **Kelola produk** — CRUD katalog, unggah foto terkompresi (maks. 2 MB), serta **berat
  produk (gram)** untuk perhitungan ongkir.
- **Kelola pengguna** — ubah peran `user`/`admin` dan hapus akun (dengan proteksi akun sendiri).
- **Kelola pesanan** — filter/cari pesanan, ubah status sesuai transisi valid, **isi nomor resi**.
- **Kelola refund** — tinjau pengajuan, **setujui/tolak** beserta catatan admin.
- **Statistik penjualan** — 4 kartu KPI, grafik omzet harian 7/30 hari (Canvas kustom),
  dan 5 produk terlaris.

---

## 2. Teknologi

| Kebutuhan | Teknologi / Versi (dari `app/build.gradle.kts`) |
| :--- | :--- |
| Bahasa | Java (source/target **Java 11**) |
| SDK | compileSdk **37**, targetSdk **37**, minSdk **24** (Android 7.0) |
| UI | Material Components 1.12.0, ConstraintLayout 2.1.4, RecyclerView 1.3.2, SwipeRefreshLayout 1.1.0, AppCompat 1.6.1 |
| Jaringan | Retrofit **2.11.0** + Gson converter, OkHttp logging-interceptor **4.12.0** |
| Muat gambar | Glide **4.16.0** |
| Sesi terenkripsi | androidx.security:security-crypto **1.1.0-alpha06** (EncryptedSharedPreferences) |
| Arsitektur pendukung | Lifecycle ViewModel & LiveData **2.8.7**, Activity KTX, AppCompat |
| Build | Gradle **9.6.0**, Android Gradle Plugin **9.5.1** (version catalog `libs.versions.toml`) |
| Lainnya | ExifInterface 1.3.6 (orientasi foto sebelum kompresi) |

---

## 3. Struktur Proyek

```text
app/src/main/java/com/mygadget/app/
├── *.java            # 23 Activity + 4 Fragment + MyGadgetApp (Application)
│   ├── SplashActivity, LoginActivity, RegisterActivity, MainActivity
│   ├── HomeFragment, ProductFragment, FavoriteFragment, ProfileFragment
│   ├── DetailProductActivity, ProductReviewsActivity, ReviewFormActivity
│   ├── CartActivity, CheckoutActivity, PaymentWebViewActivity
│   ├── OrderHistoryActivity, OrderDetailActivity
│   ├── RefundFormActivity, RefundListActivity, RefundDetailActivity
│   ├── AdminDashboardActivity, AdminProductActivity, ProductFormActivity
│   ├── AdminUserActivity, AdminOrdersActivity, AdminOrderDetailActivity
│   └── AdminRefundsActivity, AdminStatsActivity
├── adapters/         # 9 RecyclerView Adapter (produk, keranjang, pesanan, ulasan, refund, admin)
├── api/              # ApiClient (Retrofit+OkHttp, auto-401) & ApiService (43 endpoint)
├── models/           # Model data (Product, User, ShippingOption, ShippingDestination, dll.)
├── utils/            # TokenManager, ApiUtils, ImageCompressor, OrderStatusHelper,
│                     # InsetsHelper, CartBadgeHelper, Constants
└── views/            # SimpleBarChartView (grafik omzet Canvas tanpa pustaka pihak ketiga)
```

Konfigurasi alamat API dibaca dari `local.properties` melalui `BuildConfig.API_BASE_URL`
(lihat bagian *Cara Menjalankan*).

---

## 4. Layar (26 Layar)

Angka diambil dari `AndroidManifest.xml` (**23 Activity**, termasuk `MainActivity`) ditambah
**4 Fragment** tab di `MainActivity`. Karena `MainActivity` hanya menjadi **wadah tab** (tanpa
konten sendiri), layar yang dihitung adalah **22 Activity mandiri + 4 Fragment = 26 layar**.
Pengelompokannya sebagai berikut.

| Kelompok | Layar |
| :--- | :--- |
| Autentikasi | `SplashActivity`, `LoginActivity`, `RegisterActivity` |
| Utama (tab) | `HomeFragment`, `ProductFragment`, `FavoriteFragment`, `ProfileFragment` (di dalam `MainActivity`) |
| Katalog | `DetailProductActivity`, `ProductReviewsActivity`, `ReviewFormActivity` |
| Belanja | `CartActivity`, `CheckoutActivity`, `PaymentWebViewActivity` |
| Pesanan | `OrderHistoryActivity`, `OrderDetailActivity` |
| Refund | `RefundFormActivity`, `RefundListActivity`, `RefundDetailActivity` |
| Admin | `AdminDashboardActivity`, `AdminProductActivity`, `ProductFormActivity`, `AdminUserActivity`, `AdminOrdersActivity`, `AdminOrderDetailActivity`, `AdminRefundsActivity`, `AdminStatsActivity` |

---

## 5. Cara Menjalankan

**Prasyarat**
- Android Studio (dengan JDK 11/17) dan Android SDK.
- Backend MyGadget aktif dan dapat diakses dari ponsel/emulator
  (lihat [repo backend](https://github.com/anotheryanu/mygadget-backend)).
- Ponsel fisik dan laptop **harus berada pada jaringan Wi-Fi yang sama**.

**Langkah**
1. Clone repository ini, lalu buka di Android Studio.
2. Buat file `local.properties` di akar proyek (file ini tidak di-commit ke Git), lalu isi:
   ```properties
   # Alamat API untuk build debug (tanda "/" di akhir ditambahkan otomatis)
   MYGADGET_API_BASE_URL_DEBUG=http://IP-LAPTOP/mygadget-api/
   ```
   - Ganti `IP-LAPTOP` dengan alamat IP laptop di jaringan lokal, misalnya
     `http://IP-LAPTOP/mygadget-api/`.
   - Untuk **emulator**, gunakan alamat loopback emulator `http://10.0.2.2/mygadget-api/`
     (sudah menjadi alamat default bila `local.properties` belum diisi).
3. Build/run:
   ```bash
   ./gradlew assembleDebug      # menghasilkan APK debug
   # atau jalankan langsung dari Android Studio (Run ▶)
   ```
4. Pastikan firewall laptop mengizinkan akses HTTP (port 80) ke backend.

---

## 6. Akun Uji

Tidak ada akun bawaan yang di-hardcode. Cara masuk:

1. **Daftar** akun baru lewat layar `RegisterActivity` (akun otomatis berperan `user`).
2. Login dengan email dan sandi yang baru didaftarkan.
3. Untuk menjadikan akun sebagai **admin**, jalankan SQL berikut di database `mygadget`
   (ganti `email@contoh.com` dengan email akun Anda):
   ```sql
   UPDATE users SET role = 'admin' WHERE email = 'email@contoh.com';
   ```
4. Login ulang di aplikasi agar peran admin aktif (menu **Panel Admin** muncul di Profil).

---

## 7. Dokumentasi & Batasan

- **PRD & dokumentasi lengkap** (endpoint, ERD, diagram) ada di
  [repo backend](https://github.com/anotheryanu/mygadget-backend) (folder `prd/` dan
  `documentation/`).
- **Batasan jujur:**
  - Midtrans hanya mode **Sandbox** dan **tanpa webhook** — status pembayaran disinkronkan
    aktif lewat endpoint `payment-sync`.
  - Tarif ongkir **cadangan (simulasi)** bersifat perkiraan; tarif asli bergantung pada
    RajaOngkir bila dikonfigurasi di server.
  - **Refund disimulasikan** — persetujuan admin tidak mengubah stok maupun status pesanan.
  - **Nomor resi diisi manual oleh admin** dan tidak terhubung ke API ekspedisi.

---

## 8. Penulis

- **Yanuar Putra Setiawan**
- Program Studi Sistem dan Teknologi Informasi
- Fakultas Teknik dan Ilmu Komputer, Universitas Muhammadiyah Kotabumi
- Mata Kuliah: Pemrograman Mobile (T.A. 2026)
