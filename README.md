# MyGadget REST API (Arsip Kode Backend)

Arsip kode sumber PHP Native (`mysqli`) REST API untuk aplikasi Android **MyGadget** (43 endpoint, tanpa kredensial database, tanpa JWT secret, tanpa Server Key Midtrans, dan tanpa file gambar hasil unggahan).

---

## 1. Persiapan Instalasi

1. Salin seluruh isi folder ini ke webroot Apache (misalnya `/var/www/html/mygadget-api/`).
2. Pastikan modul Apache `mod_rewrite`, `AllowOverride All`, serta ekstensi PHP `mysqli` dan `curl` aktif.
3. Buat file konfigurasi dari template placeholder (lalu isi sesuai lingkungan server Anda):
   ```bash
   cp config/database.example.php config/database.php
   cp config/jwt.example.php config/jwt.php
   cp config/midtrans.example.php config/midtrans.php
   cp config/rajaongkir.example.php config/rajaongkir.php
   ```
   - `config/database.php`: isi host, nama database, username, dan password MariaDB/MySQL.
   - `config/jwt.php`: isi `JWT_SECRET` dengan string acak minimal 32 karakter.
   - `config/midtrans.php`: isi `server_key` Sandbox Midtrans (berawalan `SB-Mid-server-`); jangan pernah dimasukkan ke Git.
   - `config/rajaongkir.php`: isi `api_key` Shipping Cost RajaOngkir (Komerce), set `enabled => true`, dan `origin_destination_id` (cari dengan `tools/rajaongkir_find_id.sh`); jangan pernah dimasukkan ke Git. Bila file ini tidak ada / `enabled` false, server otomatis memakai tarif simulasi.
   - `config/app.php`: sesuaikan `APP_BASE_URL` atau set environment variable `MYGADGET_BASE_URL` (dipakai untuk membentuk URL absolut dari path relatif `uploads/products/...`).
4. Jalankan migrasi SQL di folder `migrations/` secara berurutan dari `001` sampai `008` (`001_skema_dasar.sql` untuk tabel dasar `users`, `products`, `favorites`, lalu `002_keranjang_checkout_up.sql`, `003_midtrans.sql`, `004_status_history_up.sql`, `005_reviews_up.sql`, `006_ongkir_resi_up.sql`, `007_refund_up.sql`, `008_rajaongkir_up.sql`).
   Jalankan `001` lebih dulu karena `favorites` memiliki foreign key ke `users` dan `products`; migrasi `002`–`008` bergantung pada tabel dasar tersebut. Urutan tabel dan foreign key sudah disusun agar aman dijalankan berurutan.
5. Buat folder `uploads/products/` (tidak ikut dalam arsip), ubah kepemilikannya ke `www-data`, dan pasang `.htaccess` dari template dokumentasi:
   ```bash
   sudo mkdir -p /var/www/html/mygadget-api/uploads/products
   sudo chown -R www-data:www-data /var/www/html/mygadget-api/uploads
   sudo chmod -R 775 /var/www/html/mygadget-api/uploads
   sudo cp docs/uploads.htaccess.example /var/www/html/mygadget-api/uploads/.htaccess
   sudo chown root:www-data /var/www/html/mygadget-api/uploads/.htaccess
   sudo chmod 644 /var/www/html/mygadget-api/uploads/.htaccess
   ```

---

## 2. Struktur Folder

```text
backend/
├── .htaccess                     # Front-controller rewrite & proteksi config/api/uploads
├── index.php                     # Router utama 43 endpoint REST API
├── README.md                     # Panduan persiapan & daftar endpoint
├── api/
│   ├── admin/orders/             # index.php, update_status.php
│   ├── admin/refunds/            # index.php, update.php (daftar & proses refund admin)
│   ├── admin/stats/              # index.php (hanya baca, statistik penjualan)
│   ├── auth/                     # login.php, register.php
│   ├── cart/                     # index.php, store.php, update.php, delete.php
│   ├── favorites/                # index.php, store.php, delete.php
│   ├── orders/                   # index.php, store.php, show.php, pay.php, cancel.php, midtrans.php, payment_sync.php, complete.php, refund_store.php
│   ├── products/                 # index.php, show.php, store.php, update.php, delete.php, upload.php
│   ├── profile/                  # show.php, update.php
│   ├── refunds/                  # evidence.php, index.php, show.php
│   ├── reviews/                  # index.php, store.php, update.php, delete.php
│   ├── shipping/                 # options.php (ongkir simulasi/RajaOngkir), destinations.php (cari ID tujuan)
│   └── users/                    # index.php, update_role.php, delete.php
├── config/
│   ├── .htaccess                 # Require all denied
│   ├── app.php                   # APP_BASE_URL + helper path relatif image_url
│   ├── auth.php                  # Middleware verifikasi JWT + revalidasi role dari DB
│   ├── database.example.php      # Template koneksi mysqli (tanpa kredensial)
│   ├── jwt.example.php           # Template helper JWT HS256 (tanpa secret)
│   ├── midtrans.example.php      # Template konfigurasi Midtrans Sandbox (tanpa Server Key)
│   ├── midtrans_helper.php       # Helper cURL Midtrans Snap & Status API
│   ├── rajaongkir.example.php    # Template konfigurasi RajaOngkir (tanpa API key)
│   ├── rajaongkir_helper.php     # Helper cURL RajaOngkir, parser murni & cache tujuan 24 jam
│   ├── orders.php                # Helper bersama format & detail pesanan (+ refund_info)
│   ├── refunds.php               # Helper refund per produk, validasi bukti & batas 7 hari
│   ├── response.php              # Helper format respons JSON standar
│   ├── reviews.php               # Helper ulasan, validasi rating, & agregasi statistik
│   └── shipping.php              # Helper kurir aktif, rumus ongkir, validasi berat & resi
├── docs/
│   └── uploads.htaccess.example  # Dokumentasi proteksi direktori uploads/
└── migrations/
    ├── 001_skema_dasar.sql
    ├── 002_keranjang_checkout_up.sql
    ├── 002_keranjang_checkout_down.sql
    ├── 003_midtrans.sql
    ├── 004_status_history_up.sql
    ├── 004_status_history_down.sql
    ├── 005_reviews_up.sql
    ├── 005_reviews_down.sql
    ├── 006_ongkir_resi_up.sql
    ├── 006_ongkir_resi_down.sql
    ├── 007_refund_up.sql
    ├── 007_refund_down.sql
    ├── 008_rajaongkir_up.sql
    └── 008_rajaongkir_down.sql
```

---

## 3. Daftar 43 Endpoint REST API

| No | Method | Endpoint | Handler | Akses |
| :-: | :--- | :--- | :--- | :--- |
| 1 | `POST` | `/api/register` | `api/auth/register.php` | Publik |
| 2 | `POST` | `/api/login` | `api/auth/login.php` | Publik |
| 3 | `GET` | `/api/products` | `api/products/index.php` | Publik (pagination, `search`, `category`, `brand`, `in_stock`, `sort`) |
| 4 | `GET` | `/api/products/{id}` | `api/products/show.php` | Publik |
| 5 | `POST` | `/api/products` | `api/products/store.php` | Admin (JWT) |
| 6 | `PUT` | `/api/products/{id}` | `api/products/update.php` | Admin (JWT) |
| 7 | `DELETE` | `/api/products/{id}` | `api/products/delete.php` | Admin (JWT) |
| 8 | `POST` | `/api/uploads` | `api/products/upload.php` | Admin (JWT, multipart field `image`, maks. 2 MB) |
| 9 | `GET` | `/api/favorites` | `api/favorites/index.php` | User/Admin (JWT) |
| 10 | `POST` | `/api/favorites` | `api/favorites/store.php` | User/Admin (JWT) |
| 11 | `DELETE` | `/api/favorites/{id}` | `api/favorites/delete.php` | User/Admin (JWT) |
| 12 | `GET` | `/api/profile` | `api/profile/show.php` | User/Admin (JWT) |
| 13 | `PUT` | `/api/profile` | `api/profile/update.php` | User/Admin (JWT) |
| 14 | `GET` | `/api/users` | `api/users/index.php` | Admin (JWT, pagination, `search`, `role`) |
| 15 | `PUT` | `/api/users/{id}/role` | `api/users/update_role.php` | Admin (JWT, proteksi self-edit 403) |
| 16 | `DELETE` | `/api/users/{id}` | `api/users/delete.php` | Admin (JWT, proteksi self-delete 403) |
| 17 | `GET` | `/api/cart` | `api/cart/index.php` | User/Admin (JWT) |
| 18 | `POST` | `/api/cart` | `api/cart/store.php` | User/Admin (JWT) |
| 19 | `PUT` | `/api/cart/{id}` | `api/cart/update.php` | User/Admin (JWT) |
| 20 | `DELETE` | `/api/cart/{id}` | `api/cart/delete.php` | User/Admin (JWT) |
| 21 | `POST` | `/api/orders` | `api/orders/store.php` | User/Admin (JWT, checkout transaksional, wajib `courier_code`, hitung ongkir di server) |
| 22 | `GET` | `/api/orders` | `api/orders/index.php` | User/Admin (JWT, daftar pesanan sendiri + `shipping_cost`, `tracking_number`) |
| 23 | `GET` | `/api/orders/{id}` | `api/orders/show.php` | Pemilik / Admin (JWT, detail + snapshot ongkir, resi, `shipped_at`, timeline) |
| 24 | `POST` | `/api/orders/{id}/pay` | `api/orders/pay.php` | Pemilik (JWT, bayar simulasi) |
| 25 | `POST` | `/api/orders/{id}/cancel` | `api/orders/cancel.php` | Pemilik (JWT, batal + restock + best-effort Midtrans cancel) |
| 26 | `POST` | `/api/orders/{id}/midtrans` | `api/orders/midtrans.php` | Pemilik (JWT, buat/reuse Snap `redirect_url` Sandbox + item `Ongkos Kirim`) |
| 27 | `POST` | `/api/orders/{id}/payment-sync` | `api/orders/payment_sync.php` | Pemilik (JWT, cek Midtrans Status API & cocokkan nominal `total_price`) |
| 28 | `GET` | `/api/admin/orders` | `api/admin/orders/index.php` | Admin (JWT, semua pesanan + `items[]`, `shipping_cost`, `tracking_number`, info pelanggan) |
| 29 | `PUT` | `/api/admin/orders/{id}/status` | `api/admin/orders/update_status.php` | Admin (JWT, maju 1 langkah: `dibayar→dikirim→selesai`; wajib `tracking_number` saat `dikirim`) |
| 30 | `POST` | `/api/orders/{id}/complete` | `api/orders/complete.php` | Pemilik (JWT, konfirmasi "Pesanan Diterima": `dikirim→selesai`) |
| 31 | `GET` | `/api/products/{id}/reviews` | `api/reviews/index.php` | Publik (JWT opsional untuk `is_mine`, `can_review`, `my_review`) |
| 32 | `POST` | `/api/products/{id}/reviews` | `api/reviews/store.php` | Pembeli terverifikasi (`orders.status = selesai`, JWT) |
| 33 | `PUT` | `/api/reviews/{id}` | `api/reviews/update.php` | Pemilik ulasan (JWT) |
| 34 | `DELETE` | `/api/reviews/{id}` | `api/reviews/delete.php` | Pemilik ulasan atau Admin (JWT) |
| 35 | `GET` | `/api/admin/stats` | `api/admin/stats/index.php` | Admin (JWT, hanya baca; query `days=7\|30`) |
| 36 | `GET` | `/api/shipping/options` | `api/shipping/options.php` | User/Admin (JWT, hitung ongkir dari isi keranjang; query opsional `destination_id` untuk ongkir asli RajaOngkir, cadangan simulasi) |
| 37 | `POST` | `/api/refunds/evidence` | `api/refunds/evidence.php` | User/Admin (JWT, unggah foto bukti JPG/PNG/WebP maks. 2 MB ke `uploads/refunds/`) |
| 38 | `POST` | `/api/orders/{id}/refunds` | `api/orders/refund_store.php` | Pemilik (JWT, ajukan refund per produk pada pesanan `selesai` ≤ 7 hari) |
| 39 | `GET` | `/api/refunds` | `api/refunds/index.php` | User/Admin (JWT, daftar refund milik sendiri + pagination & filter `status`) |
| 40 | `GET` | `/api/refunds/{id}` | `api/refunds/show.php` | Pemilik / Admin (JWT, detail refund + `items[]` + `evidence_url` absolut) |
| 41 | `GET` | `/api/admin/refunds` | `api/admin/refunds/index.php` | Admin (JWT, semua refund + filter `status`, `search`, pagination) |
| 42 | `PUT` | `/api/admin/refunds/{id}` | `api/admin/refunds/update.php` | Admin (JWT, `action: setuju\|tolak`, wajib `admin_note` ≥ 5 karakter saat `tolak`) |
| 43 | `GET` | `/api/shipping/destinations` | `api/shipping/destinations.php` | User/Admin (JWT, cari ID tujuan RajaOngkir; query `search` min. 3 karakter, maks. 10 hasil, cache 24 jam; 503 bila API tidak aktif) |
