<?php
// api/products/upload.php - POST /api/uploads (admin)
//
// Menyimpan file gambar produk lalu mengembalikan URL publik yang dibangun
// dari APP_BASE_URL (config/app.php), bukan dari header Host request.
// Format respons tetap sama seperti sebelumnya:
//   201 {"status":true,"message":"Upload berhasil","data":{"image_url":"..."}}

require_once __DIR__ . '/../../config/app.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';

$payload = requireAuth('admin');

/**
 * Ubah nilai php.ini (mis. "2M", "512K") menjadi byte.
 * Dipakai untuk mendeteksi upload yang dibuang PHP karena melebihi post_max_size.
 */
function mg_ini_bytes($value) {
    $value = trim((string)$value);
    if ($value === '') return 0;
    $unit = strtolower(substr($value, -1));
    $number = (float)$value;
    switch ($unit) {
        case 'g': $number *= 1024 * 1024 * 1024; break;
        case 'm': $number *= 1024 * 1024; break;
        case 'k': $number *= 1024; break;
    }
    return (int)$number;
}

// PHP membuang seluruh body bila melebihi post_max_size, sehingga $_FILES kosong
// dan pesan default "wajib diunggah" jadi menyesatkan. Deteksi lebih dulu.
$contentLength = (int)($_SERVER['CONTENT_LENGTH'] ?? 0);
$postMaxBytes = mg_ini_bytes(ini_get('post_max_size'));
if (empty($_FILES) && $contentLength > 0 && $postMaxBytes > 0 && $contentLength > $postMaxBytes) {
    sendError(
        'Ukuran file melebihi batas server (post_max_size = ' . ini_get('post_max_size') . ')',
        ['image' => 'ini_size', 'limit' => ini_get('post_max_size')],
        413
    );
}

if (!isset($_FILES['image'])) {
    sendError('File image wajib diunggah', ['image' => 'required'], 400);
}

$file = $_FILES['image'];

// ---- 1. Terjemahkan kode error upload PHP menjadi pesan yang jelas ----
if ($file['error'] !== UPLOAD_ERR_OK) {
    switch ($file['error']) {
        case UPLOAD_ERR_INI_SIZE:
            sendError(
                'Ukuran file melebihi batas server (' . ini_get('upload_max_filesize') . ')',
                ['image' => 'ini_size'],
                413
            );
            break;
        case UPLOAD_ERR_FORM_SIZE:
            sendError(
                'Ukuran file melebihi batas form yang diizinkan',
                ['image' => 'form_size'],
                413
            );
            break;
        case UPLOAD_ERR_PARTIAL:
            sendError(
                'Upload terputus di tengah jalan, silakan coba lagi',
                ['image' => 'partial'],
                400
            );
            break;
        case UPLOAD_ERR_NO_FILE:
            sendError('Tidak ada file yang dikirim', ['image' => 'no_file'], 400);
            break;
        case UPLOAD_ERR_NO_TMP_DIR:
        case UPLOAD_ERR_CANT_WRITE:
        case UPLOAD_ERR_EXTENSION:
            sendError(
                'Server gagal menyimpan file sementara, hubungi administrator',
                ['image' => 'server_error'],
                500
            );
            break;
        default:
            sendError('Gagal mengunggah file', ['image' => 'upload_error'], 400);
    }
}

// ---- 2. File kosong ----
if (!is_uploaded_file($file['tmp_name']) || (int)$file['size'] <= 0) {
    sendError('File gambar kosong atau tidak valid', ['image' => 'empty'], 400);
}

// ---- 3. Batas ukuran aplikasi (dipertahankan 2 MB) ----
if ($file['size'] > 2 * 1024 * 1024) {
    sendError('Ukuran file maksimal 2 MB', ['image' => 'too_large'], 413);
}

// ---- 4. Validasi MIME dari isi file (bukan dari nama/ekstensi) ----
$allowed = ['image/jpeg' => 'jpg', 'image/png' => 'png', 'image/webp' => 'webp'];
$finfo = finfo_open(FILEINFO_MIME_TYPE);
$mime = $finfo ? finfo_file($finfo, $file['tmp_name']) : false;
if ($finfo) {
    finfo_close($finfo);
}

if ($mime === false || !isset($allowed[$mime])) {
    sendError(
        'Tipe file harus JPG, PNG, atau WebP',
        ['image' => 'invalid_type', 'detected' => $mime ?: 'unknown'],
        400
    );
}

// Pastikan benar-benar gambar yang bisa dibaca (bukan file rusak).
$info = @getimagesize($file['tmp_name']);
if ($info === false) {
    sendError('File gambar rusak atau tidak dapat dibaca', ['image' => 'invalid_image'], 400);
}

// ---- 5. Simpan file ----
$ext = $allowed[$mime];
$filename = time() . '-' . bin2hex(random_bytes(6)) . '.' . $ext;
$uploadDir = APP_UPLOAD_DIR;

if (!is_dir($uploadDir) && !mkdir($uploadDir, 0775, true) && !is_dir($uploadDir)) {
    sendError('Folder upload tidak tersedia', ['image' => 'save_failed'], 500);
}

$destination = $uploadDir . '/' . $filename;

if (!move_uploaded_file($file['tmp_name'], $destination)) {
    sendError('Gagal menyimpan file gambar', ['image' => 'save_failed'], 500);
}

@chmod($destination, 0644);

// ---- 6. URL publik dari konfigurasi (via helper terpusat), bukan HTTP_HOST ----
$relativePath = ltrim(APP_UPLOAD_URL_PATH, '/') . '/' . $filename;
$imageUrl = mg_resolve_image_url($relativePath);

sendResponse(true, 'Upload berhasil', [
    'image_url' => $imageUrl,
    'mime_type' => $mime,
    'size'      => (int)$file['size'],
    'width'     => (int)$info[0],
    'height'    => (int)$info[1],
], 201);
