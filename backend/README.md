# MyGadget REST API (Arsip Kode Backend)

Arsip kode sumber PHP Native REST API untuk aplikasi Android **MyGadget** (tanpa kredensial database, tanpa JWT secret, dan tanpa file gambar hasil unggahan).

---

## 1. Persiapan Instalasi

1. Salin seluruh isi folder ini ke webroot Apache (misalnya `/var/www/html/mygadget-api/`).
2. Pastikan modul Apache `mod_rewrite` dan `AllowOverride All` aktif pada direktori tersebut.
3. Buat file konfigurasi dari template placeholder (lalu isi sesuai lingkungan server Anda):
   ```bash
   cp config/database.example.php config/database.php
   cp config/jwt.example.php config/jwt.php
   ```
   - `config/database.php`: isi host, nama database, username, dan password MySQL.
   - `config/jwt.php`: isi `JWT_SECRET` dengan string acak minimal 32 karakter.
   - `config/app.php`: sesuaikan `APP_BASE_URL` atau set environment variable `MYGADGET_BASE_URL` (dipakai untuk membentuk URL absolut dari path relatif `uploads/products/...`).
4. Buat folder `uploads/products/` (tidak ikut dalam arsip), ubah kepemilikannya ke `www-data`, dan pasang `.htaccess` dari template dokumentasi:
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
├── index.php                     # Router utama 16 endpoint REST API
├── README.md                     # Panduan persiapan & daftar endpoint
├── api/
│   ├── auth/                     # login.php, register.php
│   ├── favorites/                # index.php, store.php, delete.php
│   ├── products/                 # index.php, show.php, store.php, update.php, delete.php, upload.php
│   ├── profile/                  # show.php, update.php
│   └── users/                    # index.php, update_role.php, delete.php
├── config/
│   ├── .htaccess                 # Require all denied
│   ├── app.php                   # APP_BASE_URL + helper path relatif image_url
│   ├── auth.php                  # Middleware verifikasi JWT + revalidasi role dari DB
│   ├── database.example.php      # Template koneksi MySQL (tanpa kredensial)
│   ├── jwt.example.php           # Template helper JWT HS256 (tanpa secret)
│   └── response.php              # Helper format respons JSON standar
└── docs/
    └── uploads.htaccess.example  # Dokumentasi proteksi direktori uploads/
```

---

## 3. Daftar 16 Endpoint REST API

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
