<?php
// api/shipping/options.php - GET /api/shipping/options (Endpoint No. 36)
// Menghitung opsi kurir & ongkos kirim dari isi keranjang user saat ini.
// Mode hibrida (Revisi 5): bila RajaOngkir aktif & destination_id valid, pakai ongkir asli;
// bila tidak / gagal, kembali ke tarif simulasi tabel couriers (checkout tidak boleh macet).

require_once __DIR__ . '/../../config/app.php';
require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';
require_once __DIR__ . '/../../config/shipping.php';
require_once __DIR__ . '/../../config/rajaongkir_helper.php';

$payload = requireAuth();
$userId  = (int)$payload['sub'];

// destination_id opsional (integer positif). Nilai tidak valid diabaikan -> mode simulasi.
$destinationId = 0;
if (isset($_GET['destination_id']) && $_GET['destination_id'] !== '') {
    $rawDest = $_GET['destination_id'];
    if (is_string($rawDest) && preg_match('/^[0-9]+$/', trim($rawDest))) {
        $destinationId = (int)trim($rawDest);
    }
}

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
} catch (Throwable $e) {
    sendError('Gagal menghitung opsi pengiriman', ['db' => 'query_failed'], 500);
}

$source        = 'simulasi';
$fallbackReason = null;
$options       = [];

// 1) Coba ongkir asli RajaOngkir bila aktif & tujuan valid.
if ($destinationId > 0 && mg_ro_is_active()) {
    $calc = mg_ro_calculate_cost($destinationId, max(1, $totalWeightGram));
    if ($calc['ok'] && !empty($calc['data'])) {
        $source = 'rajaongkir';
        foreach ($calc['data'] as $opt) {
            $options[] = [
                'code'          => $opt['code'],
                'name'          => $opt['name'],
                'estimate_days' => $opt['etd'],
                'cost'          => (int)$opt['cost'],
                'service'       => $opt['service'],
                'description'   => $opt['description'],
                'source'        => 'rajaongkir',
            ];
        }
    } else {
        $fallbackReason = 'api_tidak_tersedia';
    }
} elseif ($destinationId > 0) {
    // Tujuan diberikan tetapi RajaOngkir tidak aktif.
    $fallbackReason = 'api_tidak_tersedia';
}

// 2) Cadangan: tarif simulasi dari tabel couriers.
if ($source !== 'rajaongkir') {
    $couriers = mg_get_active_couriers($conn);
    foreach ($couriers as $courier) {
        $sim = mg_format_shipping_option($courier, $totalWeightGram);
        $options[] = [
            'code'          => $sim['code'],
            'name'          => $sim['name'],
            'estimate_days' => $sim['estimate_days'],
            'cost'          => (int)$sim['cost'],
            'service'       => null,
            'description'   => null,
            'source'        => 'simulasi',
        ];
    }
    // Urutkan dari termurah (stabil berdasarkan kode bila harga sama).
    usort($options, function ($a, $b) {
        return $a['cost'] === $b['cost'] ? strcmp($a['code'], $b['code']) : $a['cost'] <=> $b['cost'];
    });
}

$data = [
    'subtotal'          => $subtotal,
    'total_weight_gram' => $totalWeightGram,
    'source'            => $source,
    'options'           => $options,
];
if ($fallbackReason !== null) {
    $data['fallback_reason'] = $fallbackReason;
}

sendResponse(true, 'Opsi pengiriman berhasil diambil', $data, 200);
