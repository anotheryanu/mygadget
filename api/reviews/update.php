<?php
// api/reviews/update.php - PUT /api/reviews/{id} (Endpoint No. 33)

require_once __DIR__ . '/../../config/app.php';
require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';
require_once __DIR__ . '/../../config/reviews.php';

$payload = requireAuth();
$userId  = (int)$payload['sub'];

$reviewId = (int)($_GET['id'] ?? 0);
if ($reviewId <= 0) {
    sendError('ID ulasan tidak valid', ['id' => 'invalid'], 400);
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
    // Hanya pemilik ulasan yang boleh mengubah (bukan miliknya atau tidak ada -> 404)
    $stmt = $conn->prepare('SELECT id FROM reviews WHERE id = ? AND user_id = ? LIMIT 1');
    $stmt->bind_param('ii', $reviewId, $userId);
    $stmt->execute();
    $owned = $stmt->get_result()->num_rows > 0;
    $stmt->close();

    if (!$owned) {
        sendError('Ulasan tidak ditemukan', ['id' => 'not_found'], 404);
    }

    $stmt = $conn->prepare(
        'UPDATE reviews
         SET rating = ?, comment = ?, updated_at = NOW()
         WHERE id = ? AND user_id = ?'
    );
    $stmt->bind_param('isii', $rating, $comment, $reviewId, $userId);
    $stmt->execute();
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
    sendError('Gagal memperbarui ulasan', ['db' => 'update_failed'], 500);
}

sendResponse(true, 'Ulasan berhasil diperbarui', $formatted, 200);
