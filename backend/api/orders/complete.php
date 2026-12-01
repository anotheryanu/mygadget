<?php
// api/orders/complete.php - POST /api/orders/{id}/complete (Endpoint No. 30, "Pesanan Diterima")

require_once __DIR__ . '/../../config/app.php';
require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';
require_once __DIR__ . '/../../config/orders.php';

$payload = requireAuth();
$userId  = (int)$payload['sub'];

$orderId = (int)($_GET['id'] ?? 0);
if ($orderId <= 0) {
    sendError('ID pesanan tidak valid', ['id' => 'invalid'], 400);
}

$inTransaction = false;

try {
    $conn->begin_transaction();
    $inTransaction = true;

    // Kunci baris pesanan agar tidak balapan dengan klik ganda atau admin menandai selesai bersamaan
    $stmt = $conn->prepare(
        'SELECT id, order_code, status
         FROM orders
         WHERE id = ? AND user_id = ?
         FOR UPDATE'
    );
    $stmt->bind_param('ii', $orderId, $userId);
    $stmt->execute();
    $order = $stmt->get_result()->fetch_assoc();
    $stmt->close();

    if (!$order) {
        $conn->rollback();
        $inTransaction = false;
        sendError('Pesanan tidak ditemukan', ['id' => 'not_found'], 404);
    }

    if ($order['status'] !== 'dikirim') {
        $conn->rollback();
        $inTransaction = false;
        sendError(
            'Pesanan hanya dapat ditandai diterima saat berstatus dikirim (status saat ini: ' . $order['status'] . ')',
            ['status' => 'invalid_transition'],
            409
        );
    }

    $stmt = $conn->prepare(
        "UPDATE orders
         SET status = 'selesai'
         WHERE id = ? AND user_id = ?"
    );
    $stmt->bind_param('ii', $orderId, $userId);
    $stmt->execute();
    $stmt->close();

    order_log_status($conn, $orderId, 'selesai', 'pelanggan');

    $conn->commit();
    $inTransaction = false;

    sendResponse(true, 'Pesanan selesai. Terima kasih!', [
        'id'         => (int)$order['id'],
        'order_code' => $order['order_code'],
        'status'     => 'selesai',
    ], 200);
} catch (Throwable $e) {
    if ($inTransaction) {
        try {
            $conn->rollback();
        } catch (Throwable $ignored) {
        }
    }
    sendError('Gagal menyelesaikan pesanan', ['db' => 'complete_failed'], 500);
}
