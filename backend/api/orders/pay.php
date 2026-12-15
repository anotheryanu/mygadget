<?php
// api/orders/pay.php - POST /api/orders/{id}/pay (pembayaran simulasi)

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

    // Hanya pemilik pesanan yang boleh membayar (admin bukan pemilik tetap 404)
    $stmt = $conn->prepare(
        'SELECT id, status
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

    if ($order['status'] !== 'menunggu_pembayaran') {
        $conn->rollback();
        $inTransaction = false;
        sendError(
            'Pesanan tidak dapat dibayar pada status ' . $order['status'],
            ['status' => 'invalid_transition'],
            409
        );
    }

    $stmt = $conn->prepare(
        "UPDATE orders
         SET status = 'dibayar', paid_at = NOW(), paid_via = 'simulasi'
         WHERE id = ? AND user_id = ?"
    );
    $stmt->bind_param('ii', $orderId, $userId);
    $stmt->execute();
    $stmt->close();

    order_log_status($conn, $orderId, 'dibayar', 'pelanggan', 'Simulasi');

    $conn->commit();
    $inTransaction = false;

    $detail = mg_fetch_order_detail($conn, $orderId);
} catch (Throwable $e) {
    if ($inTransaction) {
        try {
            $conn->rollback();
        } catch (Throwable $ignored) {
        }
    }
    sendError('Gagal memproses pembayaran simulasi', ['db' => 'pay_failed'], 500);
}

sendResponse(true, 'Pembayaran simulasi berhasil', $detail, 200);
