<?php
// api/refunds/evidence.php - POST /api/refunds/evidence (Endpoint No. 37, user atau admin)
// Mengunggah satu foto bukti refund (JPG/PNG/WebP, maks 2 MB) ke uploads/refunds/.

require_once __DIR__ . '/../../config/app.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';
require_once __DIR__ . '/../../config/refunds.php';

$payload = requireAuth();
$userId  = (int)$payload['sub'];

function mg_refund_ini_bytes($value) {
    $value = trim((string)$value);
    if ($value === '') return 0;
    $unit   = strtolower(substr($value, -1));
    $number = (float)$value;
    switch ($unit) {
        case 'g': $number *= 1024 * 1024 * 1024; break;
        case 'm': $number *= 1024 * 1024; break;
        case 'k': $number *= 1024; break;
    }
    return (int)$number;
}

// Deteksi upload yang dibuang PHP karena melebihi post_max_size -> 400
$contentLength = (int)($_SERVER['CONTENT_LENGTH'] ?? 0);
$postMaxBytes  = mg_refund_ini_bytes(ini_get('post_max_size'));
if (empty($_FILES) && $contentLength > 0 && $postMaxBytes > 0 && $contentLength > $postMaxBytes) {
    sendError('Ukuran file bukti maksimal 2 MB', ['image' => 'too_large'], 400);
}

$file = null;
if (isset($_FILES['image'])) {
    $file = $_FILES['image'];
} elseif (isset($_FILES['evidence'])) {
    $file = $_FILES['evidence'];
}

if ($file === null) {
    sendError('File foto bukti wajib diunggah', ['image' => 'required'], 400);
}

if ($file['error'] !== UPLOAD_ERR_OK) {
    switch ($file['error']) {
        case UPLOAD_ERR_INI_SIZE:
        case UPLOAD_ERR_FORM_SIZE:
            sendError('Ukuran file bukti maksimal 2 MB', ['image' => 'too_large'], 400);
            break;
        case UPLOAD_ERR_NO_FILE:
            sendError('Tidak ada file yang dikirim', ['image' => 'no_file'], 400);
            break;
        case UPLOAD_ERR_PARTIAL:
            sendError('Upload terputus, silakan coba lagi', ['image' => 'partial'], 400);
            break;
        default:
            sendError('Gagal mengunggah file bukti', ['image' => 'upload_error'], 500);
    }
}

if (!is_uploaded_file($file['tmp_name']) || (int)$file['size'] <= 0) {
    sendError('File gambar kosong atau tidak valid', ['image' => 'empty'], 400);
}

if ((int)$file['size'] > 2 * 1024 * 1024) {
    sendError('Ukuran file bukti maksimal 2 MB', ['image' => 'too_large'], 400);
}

// Validasi MIME asli dari isi file (bukan dari nama/ekstensi klien)
$allowed = [
    'image/jpeg' => 'jpg',
    'image/png'  => 'png',
    'image/webp' => 'webp',
];
$finfo = finfo_open(FILEINFO_MIME_TYPE);
$mime  = $finfo ? finfo_file($finfo, $file['tmp_name']) : false;
if ($finfo) {
    finfo_close($finfo);
}

if ($mime === false || !isset($allowed[$mime])) {
    sendError(
        'Tipe file bukti harus JPG, PNG, atau WebP',
        ['image' => 'invalid_type', 'detected' => $mime ?: 'unknown'],
        400
    );
}

$info = @getimagesize($file['tmp_name']);
if ($info === false) {
    sendError('File gambar rusak atau tidak dapat dibaca', ['image' => 'invalid_image'], 400);
}

$ext       = $allowed[$mime];
$filename  = 'u' . $userId . '-' . bin2hex(random_bytes(10)) . '.' . $ext;
$uploadDir = MG_REFUND_UPLOAD_DIR;

if (!is_dir($uploadDir) && !@mkdir($uploadDir, 0775, true) && !is_dir($uploadDir)) {
    sendError('Folder penyimpanan bukti refund tidak tersedia', ['image' => 'save_failed'], 500);
}

$destination = $uploadDir . '/' . $filename;
if (!move_uploaded_file($file['tmp_name'], $destination)) {
    sendError('Gagal menyimpan foto bukti refund', ['image' => 'save_failed'], 500);
}

@chmod($destination, 0644);

$relativePath = MG_REFUND_UPLOAD_REL_DIR . '/' . $filename;
$publicUrl    = mg_resolve_image_url($relativePath);

sendResponse(true, 'Foto bukti refund berhasil diunggah', [
    'evidence_url' => $relativePath,
    'url'          => $publicUrl,
], 200);
