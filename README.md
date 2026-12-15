# MyGadget

**Your Gadget, Our Priority**

MyGadget adalah aplikasi e-commerce gadget berbasis Android Native (Java) dengan backend REST API menggunakan PHP Native dan database MariaDB/MySQL.

Repository ini menggunakan struktur monorepo yang menggabungkan aplikasi Android dan backend.

## Fitur

### Android
- Registrasi dan login menggunakan JWT.
- Katalog, pencarian, filter, dan detail produk.
- Favorit dan keranjang belanja.
- Checkout dan ongkos kirim.
- Pembayaran Midtrans Sandbox.
- Riwayat pesanan dan pelacakan status.
- Ulasan produk dan pengajuan refund.

### Backend
- REST API menggunakan PHP Native.
- Autentikasi JWT.
- Manajemen produk, pengguna, dan pesanan.
- Integrasi Midtrans Sandbox.
- Integrasi RajaOngkir.
- Pengelolaan ulasan dan refund.

## Struktur Repository

```text
MyGadget/
├── android/       # Aplikasi Android Native
├── backend/       # PHP REST API
├── .gitignore
└── README.md
```
## Teknologi

| Komponen | Teknologi |
|---|---|
| Android | Java, Android SDK |
| Networking | Retrofit, OkHttp |
| Backend | PHP Native |
| Database | MariaDB / MySQL |
| Web Server | Apache |
| Authentication | JWT |
| Payment | Midtrans Sandbox |
| Shipping | RajaOngkir |

## Instalasi

### Android
1. Buka Android Studio.
2. Pilih folder `android/`.
3. Tunggu Gradle Sync selesai.
4. Sesuaikan alamat API backend.
5. Jalankan aplikasi melalui emulator atau perangkat Android.

Panduan lengkap: [android/README.md](android/README.md).

### Backend
1. Tempatkan folder `backend/` pada webroot Apache.
2. Siapkan database MariaDB/MySQL.
3. Salin konfigurasi dari file template `.example.php`.
4. Isi konfigurasi database, JWT, Midtrans, dan RajaOngkir.
5. Jalankan migrasi SQL secara berurutan.
6. Siapkan folder `uploads/products/`.
7. Sesuaikan alamat API pada aplikasi Android.

Panduan lengkap: [backend/README.md](backend/README.md).

## Keamanan

- Jangan mengunggah kredensial database atau API key.
- Jangan mengunggah Android keystore.
- Gunakan kredensial Sandbox untuk pengujian pembayaran.
- File konfigurasi rahasia dan hasil upload tidak disertakan dalam repository.

## Informasi Proyek

Proyek akademik mata kuliah Pemrograman Mobile, Program Studi Sistem dan Teknologi Informasi, Fakultas Teknik dan Ilmu Komputer, Universitas Muhammadiyah Kotabumi, Tahun Akademik 2026.

