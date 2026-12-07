<?php
// api/shipping/options.php - GET /api/shipping/options (Endpoint No. 36)
// Menghitung opsi kurir & ongkos kirim simulasi dari isi keranjang user saat ini.

require_once __DIR__ . '/../../config/app.php';
require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';
require_once __DIR__ . '/../../config/shipping.php';

$payload = requireAuth();
$userId  = (int)$payload['sub'];

try {
    $stmt = $conn->prepare(
        'SELECT c.quantity, p.price, p.weight_gram
         FROM cart_items c
         JOIN products p ON p.id = c.product_id
         WHERE c.user_id = ?
         ORDER BY c.id ASC'
    );
    $stmt->bind_param('i', $userId);
    $stmt->execute();
    $res = $stmt->get_result();

    $itemCount       = 0;
    $subtotal        = 0;
    $totalWeightGram = 0;
    while ($row = $res->fetch_assoc()) {
        $qty              = (int)$row['quantity'];
        $price            = (int)$row['price'];
        $weight           = (int)$row['weight_gram'];
        $itemCount       += 1;
        $subtotal        += $price * $qty;
        $totalWeightGram += $weight * $qty;
    }
    $stmt->close();

    if ($itemCount === 0) {
        sendError('Keranjang kosong', ['cart' => 'empty'], 409);
    }

    $couriers = mg_get_active_couriers($conn);
    $options  = [];
    foreach ($couriers as $courier) {
        $options[] = mg_format_shipping_option($courier, $totalWeightGram);
    }
} catch (Throwable $e) {
    sendError('Gagal menghitung opsi pengiriman', ['db' => 'query_failed'], 500);
}

sendResponse(true, 'Opsi pengiriman berhasil diambil', [
    'subtotal'          => $subtotal,
    'total_weight_gram' => $totalWeightGram,
    'options'           => $options,
], 200);
