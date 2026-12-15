<?php
// api/orders/midtrans.php - POST /api/orders/{id}/midtrans (Endpoint No. 26)
// Membuat atau mengambil ulang Snap token & redirect_url Midtrans (Sandbox) untuk pesanan.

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

$inTransaction = false;

try {
    $conn->begin_transaction();
    $inTransaction = true;

    // Kunci baris pesanan agar klik ganda tidak membuat dua transaksi Midtrans sekaligus
    $stmt = $conn->prepare(
        'SELECT id, order_code, status, total_price, shipping_cost, recipient_name, recipient_phone,
                midtrans_order_id, midtrans_redirect_url, midtrans_created_at,
                TIMESTAMPDIFF(SECOND, midtrans_created_at, NOW()) AS midtrans_age_seconds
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

    // Validasi konfigurasi Midtrans sebelum memanggil layanan eksternal
    $cfg = midtrans_load_config();
    if ($cfg === null) {
        $conn->rollback();
        $inTransaction = false;
        sendError(
            'Pembayaran Midtrans belum dikonfigurasi di server',
            ['midtrans' => 'not_configured'],
            503
        );
    }

    $existingMidtransId = trim((string)($order['midtrans_order_id'] ?? ''));
    $existingRedirect   = trim((string)($order['midtrans_redirect_url'] ?? ''));
    $ageSeconds         = $order['midtrans_age_seconds'] !== null
        ? (int)$order['midtrans_age_seconds']
        : 999999;

    // Jika sudah ada transaksi Midtrans sebelumnya, cek statusnya ke Status API
    if ($existingMidtransId !== '') {
        $statusUrl  = $cfg['api_url'] . '/v2/' . rawurlencode($existingMidtransId) . '/status';
        $statusResp = midtrans_request('GET', $statusUrl, null, false, $cfg);

        if (!$statusResp['ok']) {
            $conn->rollback();
            $inTransaction = false;
            sendError('Layanan pembayaran tidak dapat dihubungi', ['midtrans' => 'gateway_error'], 502);
        }

        if (midtrans_is_not_found_response($statusResp)) {
            $paymentState = 'pending';
        } elseif ((int)$statusResp['http_code'] === 401 || (int)$statusResp['http_code'] === 403) {
            error_log("MyGadget Midtrans auth rejected on token check: order_id={$orderId} http=" . (int)$statusResp['http_code']);
            $conn->rollback();
            $inTransaction = false;
            sendError('Layanan pembayaran tidak dapat dihubungi', ['midtrans' => 'auth_error'], 502);
        } else {
            $respData     = is_array($statusResp['data']) ? $statusResp['data'] : [];
            $paymentState = midtrans_map_status(
                $respData['transaction_status'] ?? '',
                $respData['fraud_status'] ?? null
            );
        }

        if ($paymentState === 'paid') {
            $respData = is_array($statusResp['data']) ? $statusResp['data'] : [];
            midtrans_apply_paid_on_locked_order($conn, $order, $respData);
            $conn->commit();
            $inTransaction = false;
            sendError('Pembayaran sudah diterima', ['status' => 'already_paid'], 409);
        }

        // Masih pending (atau 404 belum pilih metode bayar) & umur < 23 jam -> pakai ulang URL lama
        if ($paymentState === 'pending' && $ageSeconds >= 0 && $ageSeconds < (23 * 3600) && $existingRedirect !== '') {
            $conn->commit();
            $inTransaction = false;
            sendResponse(true, 'Token pembayaran Midtrans berhasil diambil', [
                'order_id'          => (int)$order['id'],
                'midtrans_order_id' => $existingMidtransId,
                'redirect_url'      => $existingRedirect,
                'token'             => midtrans_extract_token_from_url($existingRedirect),
            ], 200);
        }
        // Jika failed / kedaluwarsa / > 23 jam -> lanjut buat transaksi Snap baru di bawah
    }

    // Ambil rincian item pesanan untuk dikirim ke Midtrans Snap
    $stmt = $conn->prepare(
        'SELECT id, product_id, product_name, unit_price, quantity
         FROM order_items
         WHERE order_id = ?
         ORDER BY id ASC'
    );
    $stmt->bind_param('i', $orderId);
    $stmt->execute();
    $itemRes = $stmt->get_result();

    $itemDetails = [];
    $itemsTotal  = 0;
    while ($row = $itemRes->fetch_assoc()) {
        $price = (int)$row['unit_price'];
        $qty   = (int)$row['quantity'];
        $itemsTotal += ($price * $qty);

        $itemDetails[] = [
            'id'       => 'ITEM-' . (int)$row['id'],
            'price'    => $price,
            'quantity' => $qty,
            'name'     => midtrans_truncate_name($row['product_name'], 50),
        ];
    }
    $stmt->close();

    // Tambahkan satu baris "Ongkos Kirim" bila ongkir > 0 agar jumlah item_details == gross_amount
    $shippingCost = (int)($order['shipping_cost'] ?? 0);
    if ($shippingCost > 0) {
        $itemsTotal += $shippingCost;
        $itemDetails[] = [
            'id'       => 'SHIPPING',
            'price'    => $shippingCost,
            'quantity' => 1,
            'name'     => 'Ongkos Kirim',
        ];
    }

    $grossAmount = (int)$order['total_price'];
    if (empty($itemDetails) || $itemsTotal !== $grossAmount) {
        error_log("MyGadget Midtrans item total mismatch: order_id={$orderId} gross={$grossAmount} items_total={$itemsTotal}");
        $conn->rollback();
        $inTransaction = false;
        sendError('Total pesanan tidak cocok dengan rincian item', ['order' => 'amount_mismatch'], 500);
    }

    $newMidtransOrderId = midtrans_generate_order_id($order['order_code']);
    $snapBody = [
        'transaction_details' => [
            'order_id'     => $newMidtransOrderId,
            'gross_amount' => $grossAmount,
        ],
        'item_details'     => $itemDetails,
        'customer_details' => [
            'first_name' => trim((string)$order['recipient_name']),
            'phone'      => trim((string)$order['recipient_phone']),
        ],
    ];

    $snapResp = midtrans_request('POST', $cfg['snap_url'], $snapBody, false, $cfg);
    $snapHttp = (int)($snapResp['http_code'] ?? 0);
    if (!$snapResp['ok'] || $snapHttp < 200 || $snapHttp >= 300) {
        error_log("MyGadget Midtrans Snap create failed: order_id={$orderId} http={$snapHttp}");
        $conn->rollback();
        $inTransaction = false;
        sendError('Layanan pembayaran tidak dapat dihubungi', ['midtrans' => 'snap_failed'], 502);
    }

    $snapToken   = trim((string)($snapResp['data']['token'] ?? ''));
    $redirectUrl = trim((string)($snapResp['data']['redirect_url'] ?? ''));

    if ($snapToken === '' || $redirectUrl === '') {
        error_log("MyGadget Midtrans Snap missing token/redirect_url: order_id={$orderId}");
        $conn->rollback();
        $inTransaction = false;
        sendError('Layanan pembayaran tidak dapat dihubungi', ['midtrans' => 'invalid_snap_response'], 502);
    }

    $stmt = $conn->prepare(
        'UPDATE orders
         SET midtrans_order_id = ?, midtrans_redirect_url = ?, midtrans_created_at = NOW()
         WHERE id = ? AND user_id = ?'
    );
    $stmt->bind_param('ssii', $newMidtransOrderId, $redirectUrl, $orderId, $userId);
    $stmt->execute();
    $stmt->close();

    $conn->commit();
    $inTransaction = false;

    sendResponse(true, 'Token pembayaran Midtrans berhasil dibuat', [
        'order_id'          => (int)$order['id'],
        'midtrans_order_id' => $newMidtransOrderId,
        'redirect_url'      => $redirectUrl,
        'token'             => $snapToken,
    ], 200);
} catch (Throwable $e) {
    if ($inTransaction) {
        try {
            $conn->rollback();
        } catch (Throwable $ignored) {
        }
    }
    error_log("MyGadget Midtrans endpoint error: order_id={$orderId}");
    sendError('Gagal membuat transaksi pembayaran Midtrans', ['db' => 'midtrans_failed'], 500);
}
