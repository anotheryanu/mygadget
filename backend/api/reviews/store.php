<?php
// api/reviews/store.php - POST /api/products/{id}/reviews (Endpoint No. 32)

require_once __DIR__ . '/../../config/app.php';
require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';
require_once __DIR__ . '/../../config/reviews.php';

$payload = requireAuth();
$userId  = (int)$payload['sub'];

$productId = (int)($_GET['id'] ?? 0);
if ($productId <= 0) {
    sendError('ID produk tidak valid', ['id' => 'invalid'], 400);
}

$rawBody = file_get_contents('php://input');
$input   = json_decode($rawBody, true);
if (!is_array($input) || json_last_error() !== JSON_ERROR_NONE) {
    sendError('Body JSON tidak valid', ['body' => 'invalid_json'], 400);
}

$val = mg_validate_review_input($input);
if (!$val['ok']) {
    sendError('Validasi ulasan gagal', $val['errors'], 400);
}

$rating  = $val['rating'];
$comment = $val['comment'];

try {
    // Pastikan produk ada
    $stmt = $conn->prepare('SELECT id FROM products WHERE id = ? LIMIT 1');
    $stmt->bind_param('i', $productId);
    $stmt->execute();
    $exists = $stmt->get_result()->num_rows > 0;
    $stmt->close();

    if (!$exists) {
        sendError('Produk tidak ditemukan', ['id' => 'not_found'], 404);
    }

    // Syarat ulasan terverifikasi pembelian: harus punya pesanan berstatus selesai berisi produk ini
    if (!mg_user_can_review_product($conn, $userId, $productId)) {
        sendError(
            'Hanya pembeli produk ini dengan pesanan selesai yang dapat memberi ulasan',
            ['review' => 'not_verified_buyer'],
            403
        );
    }

    // Andalkan UNIQUE(product_id, user_id) untuk mencegah duplikat termasuk saat dua POST bersamaan
    $stmt = $conn->prepare(
        'INSERT INTO reviews (product_id, user_id, rating, comment)
         VALUES (?, ?, ?, ?)'
    );
    $stmt->bind_param('iiis', $productId, $userId, $rating, $comment);
    try {
        $stmt->execute();
    } catch (mysqli_sql_exception $ex) {
        $stmt->close();
        if ((int)$ex->getCode() === 1062) {
            sendError('Anda sudah memberikan ulasan untuk produk ini', ['review' => 'already_exists'], 409);
        }
        throw $ex;
    }
    $reviewId = (int)$stmt->insert_id;
    $stmt->close();

    $stmt = $conn->prepare(
        'SELECT r.id, r.user_id, u.name AS user_name, r.rating, r.comment, r.created_at, r.updated_at
         FROM reviews r
         INNER JOIN users u ON u.id = r.user_id
         WHERE r.id = ?
         LIMIT 1'
    );
    $stmt->bind_param('i', $reviewId);
    $stmt->execute();
    $row = $stmt->get_result()->fetch_assoc();
    $stmt->close();

    $formatted = mg_format_review_row($row, $userId);
} catch (Throwable $e) {
    sendError('Gagal menyimpan ulasan', ['db' => 'insert_failed'], 500);
}

sendResponse(true, 'Ulasan berhasil ditambahkan', $formatted, 201);
