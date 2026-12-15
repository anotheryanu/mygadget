<?php
// api/orders/cancel.php - POST /api/orders/{id}/cancel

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

// Pra-cek: jika pesanan punya transaksi Midtrans, sinkronkan dulu di luar transaksi DB
// agar pesanan yang sudah terlanjur dibayar di Midtrans tidak dibatalkan secara keliru.
$midtransOrderIdToCancel = '';
try {
    $stmt = $conn->prepare(
        'SELECT id, status, total_price, midtrans_order_id
         FROM orders
         WHERE id = ? AND user_id = ?
         LIMIT 1'
    );
    $stmt->bind_param('ii', $orderId, $userId);
    $stmt->execute();
    $preOrder = $stmt->get_result()->fetch_assoc();
    $stmt->close();

    if (!$preOrder) {
        sendError('Pesanan tidak ditemukan', ['id' => 'not_found'], 404);
    }

    if ($preOrder['status'] !== 'menunggu_pembayaran') {
        sendError(
            'Pesanan tidak dapat dibatalkan pada status ' . $preOrder['status'],
            ['status' => 'invalid_transition'],
            409
        );
    }

    $midtransOrderIdToCancel = trim((string)($preOrder['midtrans_order_id'] ?? ''));
    if ($midtransOrderIdToCancel !== '') {
        // Best-effort: jika Midtrans tak dapat dihubungi, tetap lanjut membatalkan
        $sync = midtrans_sync_order($conn, $preOrder, true);
        if (($sync['payment_state'] ?? '') === 'paid') {
            sendError(
                'Pembayaran sudah diterima, pesanan tidak dapat dibatalkan',
                ['status' => 'already_paid'],
                409
            );
        }
    }
} catch (Throwable $e) {
    sendError('Gagal memeriksa status pesanan', ['db' => 'check_failed'], 500);
}

$inTransaction = false;

try {
    $conn->begin_transaction();
    $inTransaction = true;

    // Kunci baris pesanan terlebih dahulu agar pembatalan ganda tidak mengembalikan stok dua kali
    $stmt = $conn->prepare(
        'SELECT id, status, midtrans_order_id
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
            'Pesanan tidak dapat dibatalkan pada status ' . $order['status'],
            ['status' => 'invalid_transition'],
            409
        );
    }

    $midtransOrderIdToCancel = trim((string)($order['midtrans_order_id'] ?? ''));

    // Ambil item pesanan yang produknya masih ada, urut product_id ASC (mencegah deadlock)
    $stmt = $conn->prepare(
        'SELECT product_id, quantity
         FROM order_items
         WHERE order_id = ? AND product_id IS NOT NULL
         ORDER BY product_id ASC'
    );
    $stmt->bind_param('i', $orderId);
    $stmt->execute();
    $result = $stmt->get_result();
    $items  = [];
    while ($row = $result->fetch_assoc()) {
        $items[] = $row;
    }
    $stmt->close();

    // Kembalikan stok produk
    if (!empty($items)) {
        $stmtRestock = $conn->prepare('UPDATE products SET stock = stock + ? WHERE id = ?');
        foreach ($items as $it) {
            $qty = (int)$it['quantity'];
            $pid = (int)$it['product_id'];
            $stmtRestock->bind_param('ii', $qty, $pid);
            $stmtRestock->execute();
        }
        $stmtRestock->close();
    }

    // Ubah status pesanan menjadi dibatalkan
    $stmt = $conn->prepare(
        "UPDATE orders
         SET status = 'dibatalkan'
         WHERE id = ? AND user_id = ?"
    );
    $stmt->bind_param('ii', $orderId, $userId);
    $stmt->execute();
    $stmt->close();

    order_log_status($conn, $orderId, 'dibatalkan', 'pelanggan');

    $conn->commit();
    $inTransaction = false;

    // Setelah pembatalan lokal sukses, batalkan juga di Midtrans secara best-effort
    if ($midtransOrderIdToCancel !== '') {
        $mtCfg = midtrans_load_config();
        if ($mtCfg !== null) {
            $cancelUrl  = $mtCfg['api_url'] . '/v2/' . rawurlencode($midtransOrderIdToCancel) . '/cancel';
            $cancelResp = midtrans_request('POST', $cancelUrl, null, false, $mtCfg);
            if (!$cancelResp['ok'] || ((int)$cancelResp['http_code'] >= 400 && !midtrans_is_not_found_response($cancelResp))) {
                error_log(
                    "MyGadget Midtrans best-effort cancel notice: order_id={$orderId} http=" .
                    (int)($cancelResp['http_code'] ?? 0)
                );
            }
        }
    }

    $detail = mg_fetch_order_detail($conn, $orderId);
} catch (Throwable $e) {
    if ($inTransaction) {
        try {
            $conn->rollback();
        } catch (Throwable $ignored) {
        }
    }
    sendError('Gagal membatalkan pesanan', ['db' => 'cancel_failed'], 500);
}

sendResponse(true, 'Pesanan berhasil dibatalkan', $detail, 200);
