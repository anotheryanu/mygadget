<?php
// api/orders/payment_sync.php - POST /api/orders/{id}/payment-sync (Endpoint No. 27)
// Mengecek status pembayaran secara aktif ke Midtrans Status API dan menyinkronkan ke DB lokal.

require_once __DIR__ . '/../../config/app.php';
require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';
require_once __DIR__ . '/../../config/orders.php';
require_once __DIR__ . '/../../config/midtrans_helper.php';

$payload = requireAuth();
$userId  = (int)$payload['sub'];

$orderId = (int)($_GET['id'] ?? 0);
if ($orderId <= 0) {
    sendError('ID pesanan tidak valid', ['id' => 'invalid'], 400);
}

try {
    $stmt = $conn->prepare(
        'SELECT id, status, total_price, midtrans_order_id
         FROM orders
         WHERE id = ? AND user_id = ?
         LIMIT 1'
    );
    $stmt->bind_param('ii', $orderId, $userId);
    $stmt->execute();
    $order = $stmt->get_result()->fetch_assoc();
    $stmt->close();
} catch (Throwable $e) {
    sendError('Gagal memuat data pesanan', ['db' => 'query_failed'], 500);
}

if (!$order) {
    sendError('Pesanan tidak ditemukan', ['id' => 'not_found'], 404);
}

if ($order['status'] !== 'menunggu_pembayaran') {
    sendError(
        'Pesanan tidak dapat disinkronkan pada status ' . $order['status'],
        ['status' => 'invalid_status'],
        409
    );
}

if (empty($order['midtrans_order_id'])) {
    sendError(
        'Belum ada transaksi Midtrans untuk pesanan ini',
        ['midtrans' => 'no_transaction'],
        409
    );
}

// Validasi config Midtrans (menjawab 503 bila belum dikonfigurasi) lalu sinkronkan di luar transaksi
midtrans_config();
$sync = midtrans_sync_order($conn, $order, false);

sendResponse(true, 'Status pembayaran berhasil disinkronkan', [
    'order_status'  => $sync['order_status'],
    'payment_state' => $sync['payment_state'],
], 200);
