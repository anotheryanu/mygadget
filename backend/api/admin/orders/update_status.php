<?php
// api/admin/orders/update_status.php - PUT /api/admin/orders/{id}/status (Endpoint No. 29, khusus admin)

require_once __DIR__ . '/../../../config/app.php';
require_once __DIR__ . '/../../../config/database.php';
require_once __DIR__ . '/../../../config/response.php';
require_once __DIR__ . '/../../../config/auth.php';
require_once __DIR__ . '/../../../config/orders.php';
require_once __DIR__ . '/../../../config/shipping.php';

$payload = requireAuth('admin');

$orderId = (int)($_GET['id'] ?? 0);
if ($orderId <= 0) {
    sendError('ID pesanan tidak valid', ['id' => 'invalid'], 400);
}

$input     = json_decode(file_get_contents('php://input'), true);
$newStatus = (is_array($input) && isset($input['status'])) ? trim((string)$input['status']) : '';

if ($newStatus === '' || !in_array($newStatus, MG_ORDER_STATUSES, true)) {
    sendError('Status pesanan tidak valid', ['status' => 'invalid'], 400);
}

// Aturan transisi admin: hanya memajukan satu langkah (dibayar -> dikirim -> selesai)
$allowedNext = [
    'dibayar' => 'dikirim',
    'dikirim' => 'selesai',
];

$inTransaction = false;

try {
    $conn->begin_transaction();
    $inTransaction = true;

    // Kunci baris pesanan agar tidak balapan dengan pembayaran atau pembatalan oleh pelanggan
    $stmt = $conn->prepare(
        'SELECT id, order_code, status
         FROM orders
         WHERE id = ?
         FOR UPDATE'
    );
    $stmt->bind_param('i', $orderId);
    $stmt->execute();
    $order = $stmt->get_result()->fetch_assoc();
    $stmt->close();

    if (!$order) {
        $conn->rollback();
        $inTransaction = false;
        sendError('Pesanan tidak ditemukan', ['id' => 'not_found'], 404);
    }

    $currentStatus = (string)$order['status'];

    if ($currentStatus === 'menunggu_pembayaran') {
        $conn->rollback();
        $inTransaction = false;
        sendError(
            'Pesanan masih menunggu pembayaran dari pelanggan dan belum dapat diubah oleh admin',
            ['status' => 'awaiting_payment'],
            409
        );
    }

    if ($currentStatus === 'selesai' || $currentStatus === 'dibatalkan') {
        $conn->rollback();
        $inTransaction = false;
        sendError(
            'Pesanan berstatus ' . $currentStatus . ' sudah final dan tidak dapat diubah lagi',
            ['status' => 'final_status'],
            409
        );
    }

    if ($newStatus === $currentStatus) {
        $conn->rollback();
        $inTransaction = false;
        sendError(
            'Pesanan sudah berstatus ' . $currentStatus,
            ['status' => 'same_status'],
            409
        );
    }

    if (!isset($allowedNext[$currentStatus]) || $allowedNext[$currentStatus] !== $newStatus) {
        $conn->rollback();
        $inTransaction = false;
        sendError(
            'Transisi status dari ' . $currentStatus . ' ke ' . $newStatus . ' tidak diperbolehkan',
            ['status' => 'invalid_transition'],
            409
        );
    }

    $trackingNumber = null;
    if ($newStatus === 'dikirim') {
        $rawTracking    = (is_array($input) && array_key_exists('tracking_number', $input)) ? $input['tracking_number'] : null;
        $trackingNumber = mg_validate_tracking_number($rawTracking);
        if ($trackingNumber === false) {
            $conn->rollback();
            $inTransaction = false;
            sendError(
                'Nomor resi wajib diisi saat mengirim pesanan (8-30 karakter, hanya huruf, angka, dan tanda minus)',
                ['tracking_number' => 'invalid'],
                400
            );
        }

        $stmt = $conn->prepare(
            'UPDATE orders
             SET status = ?, tracking_number = ?, shipped_at = NOW()
             WHERE id = ?'
        );
        $stmt->bind_param('ssi', $newStatus, $trackingNumber, $orderId);
        $stmt->execute();
        $stmt->close();

        order_log_status($conn, $orderId, $newStatus, 'admin', 'Resi: ' . $trackingNumber);
    } else {
        $stmt = $conn->prepare('UPDATE orders SET status = ? WHERE id = ?');
        $stmt->bind_param('si', $newStatus, $orderId);
        $stmt->execute();
        $stmt->close();

        order_log_status($conn, $orderId, $newStatus, 'admin');
    }

    $shippedAt = null;
    if ($newStatus === 'dikirim') {
        $stmt = $conn->prepare('SELECT shipped_at FROM orders WHERE id = ? LIMIT 1');
        $stmt->bind_param('i', $orderId);
        $stmt->execute();
        $shipRow   = $stmt->get_result()->fetch_assoc();
        $shippedAt = $shipRow['shipped_at'] ?? null;
        $stmt->close();
    }

    $conn->commit();
    $inTransaction = false;

    $respData = [
        'id'         => (int)$order['id'],
        'order_code' => $order['order_code'],
        'status'     => $newStatus,
    ];
    if ($newStatus === 'dikirim') {
        $respData['tracking_number'] = $trackingNumber;
        $respData['shipped_at']      = $shippedAt;
    }

    sendResponse(true, 'Status pesanan berhasil diperbarui', $respData, 200);
} catch (Throwable $e) {
    if ($inTransaction) {
        try {
            $conn->rollback();
        } catch (Throwable $ignored) {
        }
    }
    sendError('Gagal memperbarui status pesanan', ['db' => 'update_failed'], 500);
}
