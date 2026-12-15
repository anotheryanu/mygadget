<?php
// api/orders/store.php - POST /api/orders (checkout)

require_once __DIR__ . '/../../config/app.php';
require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';
require_once __DIR__ . '/../../config/orders.php';
require_once __DIR__ . '/../../config/shipping.php';
require_once __DIR__ . '/../../config/rajaongkir_helper.php';

$payload = requireAuth();
$userId  = (int)$payload['sub'];

$rawBody = file_get_contents('php://input');
$input   = json_decode($rawBody, true);
if (!is_array($input) || json_last_error() !== JSON_ERROR_NONE) {
    sendError('Body JSON tidak valid', ['body' => 'invalid_json'], 400);
}

$errors = [];

$recipientName = isset($input['recipient_name']) && is_string($input['recipient_name'])
    ? trim($input['recipient_name'])
    : '';
$nameLen = mb_strlen($recipientName, 'UTF-8');
if ($nameLen < 2 || $nameLen > 100) {
    $errors['recipient_name'] = 'Nama penerima wajib diisi (2-100 karakter)';
}

$recipientPhone = isset($input['recipient_phone']) && is_string($input['recipient_phone'])
    ? trim($input['recipient_phone'])
    : '';
$phoneLen = strlen($recipientPhone);
if ($phoneLen < 8 || $phoneLen > 20 || !preg_match('/^\+?[0-9]+$/', $recipientPhone)) {
    $errors['recipient_phone'] = 'Nomor telepon tidak valid (angka 8-20 karakter, boleh diawali +)';
}

$shippingAddress = isset($input['shipping_address']) && is_string($input['shipping_address'])
    ? trim($input['shipping_address'])
    : '';
$addrLen = mb_strlen($shippingAddress, 'UTF-8');
if ($addrLen < 10 || $addrLen > 500) {
    $errors['shipping_address'] = 'Alamat pengiriman wajib diisi (10-500 karakter)';
}

$paymentMethod = isset($input['payment_method']) && is_string($input['payment_method'])
    ? trim($input['payment_method'])
    : '';
if (!in_array($paymentMethod, MG_PAYMENT_METHODS, true)) {
    $errors['payment_method'] = 'Metode pembayaran tidak valid';
}

$courierCodeRaw = isset($input['courier_code']) && is_string($input['courier_code'])
    ? strtolower(trim($input['courier_code']))
    : '';

// destination_id (opsional, integer positif) & destination_label (opsional, informasi saja)
$destinationId = 0;
if (isset($input['destination_id']) && $input['destination_id'] !== '' && $input['destination_id'] !== null) {
    $rawDest = $input['destination_id'];
    if (is_int($rawDest)) {
        $destinationId = $rawDest;
    } elseif (is_string($rawDest) && preg_match('/^[0-9]+$/', trim($rawDest))) {
        $destinationId = (int)trim($rawDest);
    } else {
        $destinationId = -1; // menandai nilai tidak valid
    }
}
$destinationLabel = isset($input['destination_label']) && is_string($input['destination_label'])
    ? trim($input['destination_label'])
    : '';
if (mb_strlen($destinationLabel, 'UTF-8') > 255) {
    $destinationLabel = mb_substr($destinationLabel, 0, 255, 'UTF-8');
}

// Format RajaOngkir "<kurir>:<service>" bila courier_code mengandung titik dua.
$isRajaOngkirOption = (strpos($courierCodeRaw, ':') !== false);

$courier = null;
if ($courierCodeRaw === '') {
    $errors['courier_code'] = 'Kurir pengiriman wajib dipilih';
} elseif ($isRajaOngkirOption) {
    // Opsi RajaOngkir: wajib destination_id yang valid.
    if ($destinationId === -1) {
        $errors['destination_id'] = 'destination_id tidak valid';
    } elseif ($destinationId <= 0) {
        $errors['destination_id'] = 'destination_id wajib diisi untuk opsi RajaOngkir';
    }
} else {
    if ($destinationId === -1) {
        $errors['destination_id'] = 'destination_id tidak valid';
    }
    $courier = mg_find_active_courier($conn, $courierCodeRaw);
    if ($courier === null) {
        $errors['courier_code'] = 'Kurir pengiriman tidak valid atau tidak aktif';
    }
}

if (!empty($errors)) {
    sendError('Validasi checkout gagal', $errors, 400);
}

$inTransaction = false;
$orderId       = null;

try {
    $conn->begin_transaction();
    $inTransaction = true;

    // 1. Ambil seluruh isi keranjang + kunci baris produk urut p.id ASC (mencegah deadlock)
    $stmt = $conn->prepare(
        'SELECT c.id AS cart_id, c.product_id, c.quantity,
                p.name AS product_name, p.price AS unit_price, p.stock, p.weight_gram, p.image_url
         FROM cart_items c
         JOIN products p ON p.id = c.product_id
         WHERE c.user_id = ?
         ORDER BY p.id ASC
         FOR UPDATE'
    );
    $stmt->bind_param('i', $userId);
    $stmt->execute();
    $result    = $stmt->get_result();
    $cartItems = [];
    while ($row = $result->fetch_assoc()) {
        $cartItems[] = $row;
    }
    $stmt->close();

    if (empty($cartItems)) {
        $conn->rollback();
        $inTransaction = false;
        sendError('Keranjang kosong', ['cart' => 'empty'], 409);
    }

    // 2. Cek stok setiap item & hitung subtotal, berat total, ongkir, dan total_price di server
    // (abaikan seluruh nilai harga/ongkir/total dari klien)
    $subtotal        = 0;
    $totalWeightGram = 0;
    foreach ($cartItems as $ci) {
        $stock = (int)$ci['stock'];
        $qty   = (int)$ci['quantity'];
        if ($stock <= 0 || $qty > $stock) {
            $conn->rollback();
            $inTransaction = false;
            $msg = $stock <= 0
                ? 'Stok produk "' . $ci['product_name'] . '" sedang habis'
                : 'Stok produk "' . $ci['product_name'] . '" tidak mencukupi (tersedia: ' . $stock . ', diminta: ' . $qty . ')';
            sendError($msg, [
                'stock'           => 'insufficient_stock',
                'product_id'      => (int)$ci['product_id'],
                'product_name'    => $ci['product_name'],
                'available_stock' => $stock,
            ], 409);
        }
        $subtotal        += ((int)$ci['unit_price']) * $qty;
        $totalWeightGram += ((int)$ci['weight_gram']) * $qty;
    }

    // 3. Hitung ongkir di server (abaikan ongkir/total dari klien).
    //    - Opsi RajaOngkir ("kurir:service"): panggil ulang API, cari layanan yang cocok.
    //      Gagal / tidak ditemukan -> 409 (minta pelanggan memilih ulang), jangan diam-diam
    //      beralih ke tarif simulasi dengan harga berbeda.
    //    - Opsi simulasi (kode kurir biasa): pakai tabel couriers seperti Revisi 1.
    $shippingService          = null;
    $shippingEtd              = null;
    $shippingSource           = 'simulasi';
    $shippingDestinationId    = $destinationId > 0 ? $destinationId : null;
    $shippingDestinationLabel = $destinationLabel !== '' ? $destinationLabel : null;

    if ($isRajaOngkirOption) {
        $calc = mg_ro_calculate_cost($destinationId, max(1, $totalWeightGram));
        if (!$calc['ok'] || empty($calc['data'])) {
            $conn->rollback();
            $inTransaction = false;
            sendError(
                'Ongkir RajaOngkir tidak dapat dihitung ulang. Silakan pilih ulang kurir pengiriman.',
                ['shipping' => 'recalculate_failed', 'reason' => $calc['error']],
                409
            );
        }
        $matched = mg_ro_find_option($calc['data'], $courierCodeRaw);
        if ($matched === null) {
            $conn->rollback();
            $inTransaction = false;
            sendError(
                'Layanan kurir yang dipilih tidak lagi tersedia. Silakan pilih ulang kurir pengiriman.',
                ['shipping' => 'service_not_found'],
                409
            );
        }
        $shippingCost        = (int)$matched['cost'];
        $shippingCourierCode = $matched['code'];
        $shippingCourierName = $matched['name'];
        $shippingService     = $matched['service'];
        $shippingEtd         = $matched['etd'] !== '' ? $matched['etd'] : null;
        $shippingSource      = 'rajaongkir';
    } else {
        $shippingCost        = mg_calculate_shipping_cost($courier, $totalWeightGram);
        $shippingCourierCode = $courier['code'];
        $shippingCourierName = $courier['name'];
    }

    $totalPrice = $subtotal + $shippingCost;

    // 4 & 5. Buat order_code unik (maks 5 percobaan) dan INSERT orders
    $status      = 'menunggu_pembayaran';
    $maxAttempts = 5;
    for ($attempt = 1; $attempt <= $maxAttempts; $attempt++) {
        $orderCode = mg_generate_order_code();
        try {
            $stmt = $conn->prepare(
                'INSERT INTO orders
                 (order_code, user_id, total_price, subtotal, shipping_cost,
                  shipping_courier_code, shipping_courier_name, shipping_service, shipping_etd,
                  shipping_source, shipping_destination_id, shipping_destination_label,
                  total_weight_gram, payment_method, status, recipient_name, recipient_phone, shipping_address)
                 VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)'
            );
            $stmt->bind_param(
                'siiiisssssisssssss',
                $orderCode,
                $userId,
                $totalPrice,
                $subtotal,
                $shippingCost,
                $shippingCourierCode,
                $shippingCourierName,
                $shippingService,
                $shippingEtd,
                $shippingSource,
                $shippingDestinationId,
                $shippingDestinationLabel,
                $totalWeightGram,
                $paymentMethod,
                $status,
                $recipientName,
                $recipientPhone,
                $shippingAddress
            );
            $stmt->execute();
            $orderId = (int)$stmt->insert_id;
            $stmt->close();
            break;
        } catch (mysqli_sql_exception $ex) {
            if ((int)$ex->getCode() === 1062 && $attempt < $maxAttempts) {
                continue;
            }
            throw $ex;
        }
    }

    if (!$orderId) {
        throw new RuntimeException('Gagal membuat kode pesanan unik');
    }

    // 5b. INSERT order_items (salin image_url apa adanya dari DB, bukan versi absolut)
    $stmtItem = $conn->prepare(
        'INSERT INTO order_items (order_id, product_id, product_name, unit_price, quantity, image_url)
         VALUES (?, ?, ?, ?, ?, ?)'
    );
    // 6. Kurangi stok produk
    $stmtStock = $conn->prepare(
        'UPDATE products SET stock = stock - ? WHERE id = ? AND stock >= ?'
    );

    foreach ($cartItems as $ci) {
        $pid       = (int)$ci['product_id'];
        $pname     = $ci['product_name'];
        $unitPrice = (int)$ci['unit_price'];
        $qty       = (int)$ci['quantity'];
        $rawImg    = $ci['image_url'];

        $stmtItem->bind_param('iisiis', $orderId, $pid, $pname, $unitPrice, $qty, $rawImg);
        $stmtItem->execute();

        $stmtStock->bind_param('iii', $qty, $pid, $qty);
        $stmtStock->execute();
        if ($stmtStock->affected_rows !== 1) {
            throw new RuntimeException('Gagal memperbarui stok produk');
        }
    }
    $stmtItem->close();
    $stmtStock->close();

    // 7. Kosongkan keranjang milik user
    $stmt = $conn->prepare('DELETE FROM cart_items WHERE user_id = ?');
    $stmt->bind_param('i', $userId);
    $stmt->execute();
    $stmt->close();

    // 8. Catat riwayat status awal secara atomik di dalam transaksi yang sama
    order_log_status($conn, $orderId, 'menunggu_pembayaran', 'pelanggan');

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
    sendError('Gagal membuat pesanan', ['db' => 'checkout_failed'], 500);
}

sendResponse(true, 'Pesanan berhasil dibuat', $detail, 201);
