<?php
// api/orders/show.php - GET /api/orders/{id}

require_once __DIR__ . '/../../config/app.php';
require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';
require_once __DIR__ . '/../../config/orders.php';

$payload = requireAuth();
$userId  = (int)$payload['sub'];
$role    = $payload['role'] ?? 'user';

$orderId = (int)($_GET['id'] ?? 0);
if ($orderId <= 0) {
    sendError('ID pesanan tidak valid', ['id' => 'invalid'], 400);
}

try {
    $stmt = $conn->prepare('SELECT id, user_id FROM orders WHERE id = ? LIMIT 1');
    $stmt->bind_param('i', $orderId);
    $stmt->execute();
    $order = $stmt->get_result()->fetch_assoc();
    $stmt->close();

    if (!$order) {
        sendError('Pesanan tidak ditemukan', ['id' => 'not_found'], 404);
    }

    // Pemilik atau admin boleh melihat; user lain diperlakukan sebagai 404
    if ($role !== 'admin' && (int)$order['user_id'] !== $userId) {
        sendError('Pesanan tidak ditemukan', ['id' => 'not_found'], 404);
    }

    $detail = mg_fetch_order_detail($conn, $orderId);
} catch (Throwable $e) {
    sendError('Gagal mengambil detail pesanan', ['db' => 'query_failed'], 500);
}

sendResponse(true, 'Detail pesanan berhasil diambil', $detail, 200);
