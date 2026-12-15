# MyGadget — REST API, Pengujian & Dokumentasi

**Your Gadget, Our Priority** — arsip backend dan dokumentasi proyek **MyGadget**, aplikasi
katalog dan belanja gadget berbasis Android. Repository ini memuat REST API PHP Native
(`mysqli`) + JWT, migrasi database MariaDB/MySQL, skrip pengujian, PRD, diagram, desain UI,
laporan, dan bahan presentasi. Kode aplikasi Android ada di repository terpisah:
[anotheryanu/mygadget-android](https://github.com/anotheryanu/mygadget-android).

> Proyek akademik mata kuliah **Pemrograman Mobile**, Program Studi Sistem dan Teknologi
> Informasi, Fakultas Teknik dan Ilmu Komputer, Universitas Muhammadiyah Kotabumi (T.A. 2026).

---

## 1. Gambaran Sistem

Aplikasi dibangun dengan **arsitektur tiga lapis**: klien Android berkomunikasi ke REST API
PHP, lalu API membaca/menulis ke database MariaDB/MySQL. Autentikasi memakai **JWT (HS256)**,
sedangkan pembayaran dan ongkos kirim memakai layanan pihak ketiga dalam mode uji.

```text
┌────────────────────┐   HTTP/JSON + JWT   ┌─────────────────────┐   mysqli   ┌──────────────┐
│  Aplikasi Android  │ ──────────────────► │  REST API PHP Native │ ─────────► │ MariaDB/MySQL│
│  (Java, Retrofit)  │ ◄────────────────── │  (index.php router)  │ ◄───────── │  `mygadget`  │
└────────────────────┘                     └──────────┬──────────┘            └──────────────┘
                                                     │ cURL
                                     ┌───────────────┴────────────────┐
                                     ▼                                ▼
                          Midtrans Snap (Sandbox)          RajaOngkir / tarif cadangan
```

| Komponen | Keterangan |
| :--- | :--- |
| Klien Android | Java, Retrofit + Gson, sesi token terenkripsi (`EncryptedSharedPreferences`); **26 layar** (22 Activity mandiri + 4 Fragment tab). |
| REST API | PHP Native tanpa framework, `mysqli`, router tunggal `backend/index.php` (**43 endpoint**). |
| Keamanan | JWT HS256 + revalidasi peran dari database; kata sandi disimpan sebagai hash. |
| Database | MariaDB/MySQL, **12 tabel** (3 tabel dasar dari migrasi `001` + 9 tabel dari migrasi `002`–`008`). |
| Pembayaran | Midtrans Snap **Sandbox** lewat WebView; status dicocokkan manual via `payment-sync` (tanpa webhook). |
| Ongkos kirim | **Mode hibrida**: tarif asli RajaOngkir bila aktif, jika tidak memakai tarif simulasi. |

> Angka layar dihitung dari manifest Android yang berisi **23 Activity**. `MainActivity` hanya
> menjadi wadah tab sehingga tidak dihitung sebagai layar; jadi **22 Activity mandiri + 4
> Fragment tab = 26 layar**.

Dokumentasi teknis backend yang lebih rinci ada di [`backend/README.md`](backend/README.md).

---

## 2. Isi Repository

| Folder | Isi |
| :--- | :--- |
| `backend/` | Kode REST API PHP (`index.php`, `api/`, `config/`, `docs/`, `migrations/`) + panduan teknis `README.md`. |
| `backend/migrations/` | Migrasi SQL `001`–`008` (naik/turun): skema dasar, keranjang, checkout, Midtrans, riwayat status, ulasan, ongkir/resi, refund, dan cache RajaOngkir. |
| `tests/` | 11 skrip uji terpadu + `run_all.sh`, ditambah pemeriksa dokumentasi dan uji live RajaOngkir. |
| `tools/` | Utilitas operasional: `backup.sh` dan `rajaongkir_find_id.sh`. |
| `documentation/` | Diagram Mermaid (`.mmd`): ERD, class diagram, use case, activity, dan sequence. |
| `prd/` | `PRD-MyGadget.md` (kebutuhan produk, daftar endpoint, riwayat revisi) dan arsip versi lama. |
| `design/` | Desain UI: `export/` berisi 22 gambar PNG + file `.fig`/`.pdf`, serta berkas proyek desain. |
| `diagram/` | Ekspor gambar diagram (ERD, class diagram, use case) dalam PNG. |
| `laporan/` | Dokumen laporan perancangan sistem (`.docx`) beserta diagram tambahan. |
| `presentation/` | Bahan presentasi (`.pptx`) dan naskah presentasi (`.md`). |
| `prompts/` | Catatan prompt/revisi internal selama pengembangan. |

---

## 3. Ringkasan API

Total **43 endpoint** (dihitung dari `backend/index.php`), dikelompokkan per modul berikut.
Daftar lengkap beserta parameter dan contoh respons ada di
[`prd/PRD-MyGadget.md`](prd/PRD-MyGadget.md) dan [`backend/README.md`](backend/README.md).

| Modul | Jumlah | Tingkat akses |
| :--- | :---: | :--- |
| Autentikasi (registrasi, login) | 2 | Publik |
| Katalog produk (daftar, detail) | 2 | Publik |
| Kelola produk (CRUD + unggah foto) | 4 | Admin |
| Favorit (wishlist) | 3 | Pengguna |
| Profil | 2 | Pengguna |
| Kelola pengguna (peran, hapus) | 3 | Admin |
| Keranjang | 4 | Pengguna |
| Pesanan & pembayaran (termasuk Midtrans) | 8 | Pengguna (pemilik) |
| Ulasan produk | 4 | Publik (baca) / Pengguna (tulis) |
| Kelola pesanan (admin, status, resi) | 2 | Admin |
| Statistik penjualan | 1 | Admin |
| Ongkos kirim (opsi & cari tujuan) | 2 | Pengguna |
| Refund (ajukan, lihat, proses admin) | 6 | Pengguna / Admin |
| **Total** | **43** | |

---

## 4. Basis Data (12 Tabel)

Skema aktual terdiri atas **12 tabel**. Tiga tabel dasar (`users`, `products`, `favorites`)
dibuat oleh migrasi `001_skema_dasar.sql`, sedangkan sembilan tabel lain dibuat oleh migrasi
`002`–`008`.

| Tabel | Fungsi |
| :--- | :--- |
| `users` | Akun pengguna: email unik, kata sandi ter-hash, peran `user`/`admin`. |
| `products` | Katalog produk: harga, stok, kategori, merek, spesifikasi JSON, berat (gram), gambar. |
| `favorites` | Relasi pengguna–produk favorit (wishlist). |
| `cart_items` | Item keranjang per pengguna (unik per produk, jumlah minimal 1). |
| `orders` | Pesanan: kode, total, metode bayar, status, data penerima, ongkir, resi, kolom Midtrans. |
| `order_items` | Rincian produk per pesanan (snapshot harga & jumlah). |
| `order_status_history` | Riwayat/timeline perubahan status pesanan. |
| `reviews` | Ulasan & rating terverifikasi (satu ulasan per produk per pembeli). |
| `couriers` | Daftar kurir aktif beserta tarif dasar untuk perhitungan ongkir. |
| `refunds` | Pengajuan pengembalian dana per pesanan beserta status dan catatan admin. |
| `refund_items` | Rincian produk yang diajukan refund beserta jumlah dan nominalnya. |
| `rajaongkir_cache` | Cache hasil pencarian tujuan RajaOngkir (berlaku 24 jam). |

Diagram relasi: [`documentation/erd.mmd`](documentation/erd.mmd) (Mermaid) dan
[`diagram/erd.png`](diagram/erd.png) (gambar).

---

## 5. Cara Memasang (Ubuntu, Apache, PHP, MariaDB)

1. **Prasyarat**: Apache dengan `mod_rewrite` + `AllowOverride All`, PHP dengan ekstensi
   `mysqli` dan `curl`, serta MariaDB/MySQL.
2. **Salin backend ke webroot**:
   ```bash
   cp -r backend /var/www/html/mygadget-api
   ```
3. **Buat database** `mygadget` (lewat `mysql`/phpMyAdmin) dengan pengguna database
   khusus; jangan memakai akun `root` untuk aplikasi.
4. **Jalankan migrasi berurutan** `001` sampai `008` (migrasi `001` membuat tabel dasar
   `users`, `products`, `favorites`; tabel `favorites` butuh tabel `users` dan `products`
   sehingga urutannya wajib dijaga):
   ```bash
   for f in 001_skema_dasar 002_keranjang_checkout_up 003_midtrans 004_status_history_up \
            005_reviews_up 006_ongkir_resi_up 007_refund_up 008_rajaongkir_up; do
     mysql -u <user-db> -p mygadget < backend/migrations/$f.sql
   done
   ```
5. **Buat file konfigurasi** dari template placeholder, lalu isi sesuai lingkungan server
   (jangan menaruh nilai asli di Git):
   ```bash
   cd /var/www/html/mygadget-api
   cp config/database.example.php  config/database.php
   cp config/jwt.example.php       config/jwt.php
   cp config/midtrans.example.php  config/midtrans.php
   cp config/rajaongkir.example.php config/rajaongkir.php
   ```
   Isi kredensial database, `JWT_SECRET`, Server Key Midtrans Sandbox, dan kunci API
   RajaOngkir pada file masing-masing. Bila `rajaongkir.php` kosong atau dinonaktifkan,
   server otomatis memakai **tarif simulasi**. Sesuaikan juga `APP_BASE_URL` (atau variabel
   lingkungan `MYGADGET_BASE_URL`) dengan alamat publik, mis. `http://IP-LAPTOP/mygadget-api`.
6. **Siapkan folder unggahan** (jalankan dengan hak administrator, mis. `sudo`):
   ```bash
   mkdir -p /var/www/html/mygadget-api/uploads/products /var/www/html/mygadget-api/uploads/refunds
   chown -R www-data:www-data /var/www/html/mygadget-api/uploads
   chmod -R 775 /var/www/html/mygadget-api/uploads
   cp /var/www/html/mygadget-api/docs/uploads.htaccess.example /var/www/html/mygadget-api/uploads/.htaccess
   ```
7. **Uji dari browser**: buka `http://IP-LAPTOP/mygadget-api/api/products` — bila JSON
   katalog muncul, API sudah berjalan.

---

## 6. Pengujian

Seluruh uji terpadu dijalankan dengan satu perintah (butuh backend aktif dan akun uji
sementara yang dibuat lalu dihapus otomatis):

```bash
./tests/run_all.sh
# opsional dengan alamat lain:
./tests/run_all.sh http://IP-LAPTOP/mygadget-api
```

| No | Skrip | Fokus |
| :-: | :--- | :--- |
| 1 | `verify_docs.py` | Konsistensi dokumen (angka endpoint/tabel/layar). |
| 2 | `security_check.sh` | Autentikasi, otorisasi peran, dan validasi input. |
| 3 | `cart_orders_check.sh` | Keranjang dan alur pembuatan pesanan. |
| 4 | `midtrans_check.sh` | Pembuatan Snap dan sinkronisasi pembayaran. |
| 5 | `admin_orders_check.sh` | Pengelolaan pesanan oleh admin. |
| 6 | `status_history_check.sh` | Timeline riwayat status pesanan. |
| 7 | `reviews_check.sh` | Ulasan terverifikasi pembelian. |
| 8 | `admin_stats_check.sh` | Statistik penjualan. |
| 9 | `shipping_check.sh` | Ongkir, kurir, dan nomor resi. |
| 10 | `refund_check.sh` | Pengajuan dan pemrosesan refund. |
| 11 | `rajaongkir_check.sh` | Perilaku tarif cadangan (simulasi, tanpa kuota). |

**Hasil terakhir:** **348 LULUS / 0 gagal / 0 lewati** dari **11 skrip**. Pengujian bersifat
*self-cleaning*: data sementara yang dibuat akan dihapus lagi di akhir, sehingga data demo
tidak terganggu.

> `tests/rajaongkir_live_check.sh` (5 kasus) memanggil RajaOngkir **asli** sehingga memakai
> kuota API. Skrip ini **tidak** termasuk `run_all.sh` dan dijalankan manual hanya bila perlu.

---

## 7. Tampilan Antarmuka (Desain)

Gambar di bawah adalah **desain UI (mockup)**, bukan tangkapan layar aplikasi yang berjalan.
Berkas lengkap ada di `design/export/` (22 gambar PNG, plus `MyGadget-Desain-UI.fig` dan
`MyGadget-Desain-UI.pdf`).

| Home | Katalog | Checkout |
| :---: | :---: | :---: |
| ![Desain Home](design/export/04-home.png) | ![Desain Katalog](design/export/05-katalog.png) | ![Desain Checkout](design/export/14-checkout.png) |

| Detail Pesanan | Kelola Produk (Admin) | Statistik (Admin) |
| :---: | :---: | :---: |
| ![Desain Detail Pesanan](design/export/16-detail-pesanan.png) | ![Desain Kelola Produk](design/export/10-kelola-produk.png) | ![Desain Statistik](design/export/22-admin-statistik.png) |

---

## 8. Batasan dan Rencana Pengembangan

**Batasan saat ini**
- Midtrans hanya **Sandbox** dan **tanpa webhook**; status pembayaran disinkronkan manual.
- Ongkir memakai **tarif cadangan (simulasi)** bila RajaOngkir tidak aktif; nilainya perkiraan.
- **Refund disimulasikan** — persetujuan admin tidak mengubah stok maupun status pesanan.
- **Nomor resi diisi manual** oleh admin dan belum terhubung ke API ekspedisi.

**Rencana pengembangan**
- Menambahkan webhook Midtrans agar status pembayaran otomatis.
- Integrasi API ekspedisi untuk nomor resi dan pelacakan otomatis.
- Refund yang benar-benar mengubah stok/status pesanan.
- Notifikasi push untuk perubahan status pesanan dan refund.

---

## 9. Penulis

- **Yanuar Putra Setiawan**
- Program Studi Sistem dan Teknologi Informasi
- Fakultas Teknik dan Ilmu Komputer, Universitas Muhammadiyah Kotabumi
- Mata Kuliah: Pemrograman Mobile (T.A. 2026)
