<?php
// config/app.php - Konfigurasi alamat publik aplikasi
//
// APP_BASE_URL dipakai untuk membentuk URL absolut (mis. image_url hasil upload)
// sehingga URL TIDAK bergantung pada header Host request. Dengan begitu gambar
// tetap bisa dibuka dari HP maupun emulator, siapa pun yang mengunggah.
//
// Nilai default = alamat LAN server yang dipakai aplikasi Android
// (lihat MYGADGET_API_BASE_URL di gradle.properties).
// Bisa dioverride tanpa mengubah kode, mis.:
//   SetEnv MYGADGET_BASE_URL http://192.168.1.10/mygadget-api   (Apache vhost)
//   atau export MYGADGET_BASE_URL=... pada PHP-FPM.
//
// JANGAN memakai localhost / 10.0.2.2 di sini: alamat itu hanya valid di
// dalam komputer server atau di emulator, tidak dari perangkat lain.

if (!defined('APP_BASE_URL')) {
    $envBase = getenv('MYGADGET_BASE_URL');
    $base = ($envBase !== false && trim($envBase) !== '')
        ? trim($envBase)
        : 'http://192.168.100.29/mygadget-api';

    define('APP_BASE_URL', rtrim($base, '/'));
}

// Path fisik folder upload gambar produk (di luar konfigurasi lain).
if (!defined('APP_UPLOAD_DIR')) {
    define('APP_UPLOAD_DIR', __DIR__ . '/../uploads/products');
}

// Path URL relatif folder upload (dipakai untuk menyusun URL publik).
if (!defined('APP_UPLOAD_URL_PATH')) {
    define('APP_UPLOAD_URL_PATH', '/uploads/products');
}

/**
 * Validasi dan normalisasi image_url sebelum disimpan ke database.
 * - String kosong ("") -> valid, disimpan sebagai "".
 * - Path relatif -> hanya pola ketat uploads/products/<namafile.(jpg|jpeg|png|webp)> tanpa "..".
 * - URL absolut -> wajib http/https valid tanpa path traversal ("..").
 *   Diubah ke path relatif HANYA jika diawali tepat APP_BASE_URL . '/uploads/products/'.
 *   Semua URL absolut lain (termasuk host lain dengan path /uploads/products/) dianggap eksternal dan disimpan utuh.
 *
 * @return string|false Nilai siap simpan ke DB, atau false jika tidak valid.
 */
if (!function_exists('mg_normalize_image_for_storage')) {
    function mg_normalize_image_for_storage($raw) {
        $value = trim((string)$raw);
        if ($value === '') {
            return '';
        }

        // Tolak karakter kontrol, whitespace internal, backslash, atau null byte
        if (preg_match('/[\x00-\x1F\x7F\\\\\s]/', $value)) {
            return false;
        }

        $uploadSubPath = ltrim(APP_UPLOAD_URL_PATH, '/'); // "uploads/products"
        $filenameRegex = '/^[A-Za-z0-9][A-Za-z0-9._-]*\.(jpg|jpeg|png|webp)$/i';

        // 1. Nilai yang memiliki skema (http:, https:, javascript:, data:, file:, dll.)
        if (preg_match('/^[a-zA-Z][a-zA-Z0-9+.-]*:/', $value)) {
            if (!filter_var($value, FILTER_VALIDATE_URL)) {
                return false;
            }
            $parts = parse_url($value);
            $scheme = strtolower($parts['scheme'] ?? '');
            if (!in_array($scheme, ['http', 'https'], true) || empty($parts['host'])) {
                return false;
            }
            $urlPath = $parts['path'] ?? '';
            if (strpos($urlPath, '..') !== false) {
                return false;
            }

            // Ubah menjadi relatif HANYA bila diawali tepat APP_BASE_URL . '/uploads/products/'
            $localPrefix = APP_BASE_URL . '/' . $uploadSubPath . '/';
            if (strpos($value, $localPrefix) === 0) {
                $filename = substr($value, strlen($localPrefix));
                if (strpos($filename, '/') !== false || strpos($filename, '..') !== false) {
                    return false;
                }
                if (!preg_match($filenameRegex, $filename)) {
                    return false;
                }
                return $uploadSubPath . '/' . $filename;
            }

            // Semua URL absolut http/https lain dianggap eksternal dan disimpan utuh
            return $value;
        }

        // 2. Path relatif (tolak path traversal)
        if (strpos($value, '..') !== false) {
            return false;
        }
        $trimmed = ltrim($value, '/');
        $relativePrefix = $uploadSubPath . '/';
        if (strpos($trimmed, $relativePrefix) !== 0) {
            return false;
        }
        $filename = substr($trimmed, strlen($relativePrefix));
        if (strpos($filename, '/') !== false || !preg_match($filenameRegex, $filename)) {
            return false;
        }
        return $relativePrefix . $filename;
    }
}

/**
 * Ubah image_url dari database menjadi URL absolut untuk respons JSON ke klien.
 * - Kosong -> ""
 * - URL absolut http:// atau https:// -> dikembalikan utuh
 * - Path relatif (mis. uploads/products/xxx.jpg) -> digabung dengan APP_BASE_URL
 */
if (!function_exists('mg_resolve_image_url')) {
    function mg_resolve_image_url($stored) {
        $value = trim((string)$stored);
        if ($value === '') {
            return '';
        }
        if (preg_match('/^https?:\/\//i', $value)) {
            return $value;
        }
        return APP_BASE_URL . '/' . ltrim($value, '/');
    }
}
