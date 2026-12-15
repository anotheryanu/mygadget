<?php
// api/reviews/delete.php - DELETE /api/reviews/{id} (Endpoint No. 34)

require_once __DIR__ . '/../../config/app.php';
require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';

$payload = requireAuth();
$userId  = (int)$payload['sub'];
$role    = $payload['role'] ?? 'user';

$reviewId = (int)($_GET['id'] ?? 0);
if ($reviewId <= 0) {
    sendError('ID ulasan tidak valid', ['id' => 'invalid'], 400);
}

try {
    $stmt = $conn->prepare('SELECT id, user_id FROM reviews WHERE id = ? LIMIT 1');
    $stmt->bind_param('i', $reviewId);
    $stmt->execute();
    $review = $stmt->get_result()->fetch_assoc();
    $stmt->close();

    // Pemilik ATAU admin boleh menghapus; selain itu diperlakukan sebagai 404
    if (!$review || ($role !== 'admin' && (int)$review['user_id'] !== $userId)) {
        sendError('Ulasan tidak ditemukan', ['id' => 'not_found'], 404);
    }

    $stmt = $conn->prepare('DELETE FROM reviews WHERE id = ?');
    $stmt->bind_param('i', $reviewId);
    $stmt->execute();
    $stmt->close();
} catch (Throwable $e) {
    sendError('Gagal menghapus ulasan', ['db' => 'delete_failed'], 500);
}

sendResponse(true, 'Ulasan berhasil dihapus', ['id' => $reviewId], 200);
