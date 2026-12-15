<?php
// api/refunds/show.php - GET /api/refunds/{id} (Endpoint No. 40, pemilik atau admin)

require_once __DIR__ . '/../../config/app.php';
require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';
require_once __DIR__ . '/../../config/refunds.php';

$payload = requireAuth();
$userId  = (int)$payload['sub'];
$role    = $payload['role'] ?? 'user';

$refundId = (int)($_GET['id'] ?? 0);
if ($refundId <= 0) {
    sendError('ID refund tidak valid', ['id' => 'invalid'], 400);
}

try {
    $stmt = $conn->prepare('SELECT id, user_id FROM refunds WHERE id = ? LIMIT 1');
    $stmt->bind_param('i', $refundId);
    $stmt->execute();
    $refund = $stmt->get_result()->fetch_assoc();
    $stmt->close();

    if (!$refund) {
        sendError('Pengajuan refund tidak ditemukan', ['id' => 'not_found'], 404);
    }

    if ($role !== 'admin' && (int)$refund['user_id'] !== $userId) {
        sendError('Pengajuan refund tidak ditemukan', ['id' => 'not_found'], 404);
    }

    $detail = mg_fetch_refund_detail($conn, $refundId);
} catch (Throwable $e) {
    sendError('Gagal mengambil detail refund', ['db' => 'query_failed'], 500);
}

sendResponse(true, 'Detail refund berhasil diambil', $detail, 200);
