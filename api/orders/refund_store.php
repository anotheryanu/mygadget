<?php
// api/orders/refund_store.php - POST /api/orders/{id}/refunds (Endpoint No. 38, khusus pemilik pesanan)

require_once __DIR__ . '/../../config/app.php';
require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';
require_once __DIR__ . '/../../config/refunds.php';

$payload = requireAuth();
$userId  = (int)$payload['sub'];

$orderId = (int)($_GET['id'] ?? 0);
if ($orderId <= 0) {
    sendError('ID pesanan tidak valid', ['id' => 'invalid'], 400);
}

$rawBody = file_get_contents('php://input');
$input   = json_decode($rawBody, true);
if (!is_array($input) || json_last_error() !== JSON_ERROR_NONE) {
    sendError('Body JSON tidak valid', ['body' => 'invalid_json'], 400);
}

$errors = [];

$reason = isset($input['reason']) && is_string($input['reason']) ? trim($input['reason']) : '';
if (!in_array($reason, MG_REFUND_REASONS, true)) {
    $errors['reason'] = 'Alasan refund tidak valid';
}

$description = isset($input['description']) && is_string($input['description']) ? trim($input['description']) : '';
$descLen     = function_exists('mb_strlen') ? mb_strlen($description, 'UTF-8') : strlen($description);
if ($descLen < 10 || $descLen > 500) {
    $errors['description'] = 'Deskripsi kendala wajib diisi (10-500 karakter)';
}

$rawEvidence = $input['evidence_url'] ?? null;
$evidenceUrl = mg_validate_refund_evidence($rawEvidence, $userId);
if ($evidenceUrl === false) {
    $errors['evidence_url'] = 'Foto bukti refund tidak valid atau belum diunggah';
}

$rawItems       = $input['items'] ?? null;
$requestedItems = [];
if (!is_array($rawItems) || empty($rawItems)) {
    $errors['items'] = 'Pilih minimal satu produk untuk diajukan refund';
} else {
    $seenItemIds = [];
    foreach ($rawItems as $idx => $entry) {
        if (!is_array($entry)) {
            $errors['items'] = 'Format item refund tidak valid';
            break;
        }
        $rawOid = $entry['order_item_id'] ?? null;
        $rawQty = $entry['quantity'] ?? null;

        $oidValid = is_int($rawOid) || (is_string($rawOid) && preg_match('/^[0-9]+$/', trim($rawOid)));
        $qtyValid = is_int($rawQty) || (is_string($rawQty) && preg_match('/^[0-9]+$/', trim($rawQty)));

        $oiId = $oidValid ? (int)$rawOid : 0;
        $qty  = $qtyValid ? (int)$rawQty : 0;

        if ($oiId <= 0) {
            $errors['items'] = 'order_item_id tidak valid';
            break;
        }
        if ($qty < 1) {
            $errors['items'] = 'Jumlah refund harus bilangan bulat minimal 1';
            break;
        }
        if (isset($seenItemIds[$oiId])) {
            $errors['items'] = 'Item pesanan tidak boleh duplikat dalam satu pengajuan refund';
            break;
        }
        $seenItemIds[$oiId]    = true;
        $requestedItems[$oiId] = $qty;
    }
}

if (!empty($errors)) {
    sendError('Validasi pengajuan refund gagal', $errors, 400);
}

$inTransaction = false;
$refundId      = 0;

try {
    $conn->begin_transaction();
    $inTransaction = true;

    // 1. Kunci baris pesanan (hanya pemilik; pesanan user lain -> 404)
    $stmt = $conn->prepare(
        'SELECT id, order_code, user_id, status, shipping_cost, updated_at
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

    // 2. Cek status selesai dan batas 7 hari
    if ($order['status'] !== 'selesai') {
        $conn->rollback();
        $inTransaction = false;
        sendError(
            'Refund hanya dapat diajukan untuk pesanan berstatus selesai (status saat ini: ' . $order['status'] . ')',
            ['status' => 'not_completed'],
            409
        );
    }

    $window = mg_get_order_refund_window($conn, $order);
    if (!$window['within_window']) {
        $conn->rollback();
        $inTransaction = false;
        sendError(
            'Batas waktu pengajuan refund (7 hari sejak pesanan selesai) telah berakhir',
            ['deadline' => 'expired'],
            409
        );
    }

    // 3. Pastikan tidak ada refund berstatus 'diajukan' pada pesanan ini
    $stmt = $conn->prepare(
        "SELECT id FROM refunds WHERE order_id = ? AND status = 'diajukan' LIMIT 1 FOR UPDATE"
    );
    $stmt->bind_param('i', $orderId);
    $stmt->execute();
    $hasPending = ($stmt->get_result()->num_rows > 0);
    $stmt->close();

    if ($hasPending) {
        $conn->rollback();
        $inTransaction = false;
        sendError(
            'Masih ada pengajuan refund yang sedang diproses untuk pesanan ini',
            ['refund' => 'pending_exists'],
            409
        );
    }

    // 4. Kunci seluruh baris order_items pesanan ini
    $stmt = $conn->prepare(
        'SELECT id, product_name, unit_price, quantity
         FROM order_items
         WHERE order_id = ?
         ORDER BY id ASC
         FOR UPDATE'
    );
    $stmt->bind_param('i', $orderId);
    $stmt->execute();
    $oiRes      = $stmt->get_result();
    $orderItems = [];
    while ($row = $oiRes->fetch_assoc()) {
        $orderItems[(int)$row['id']] = $row;
    }
    $stmt->close();

    // Pastikan setiap order_item_id yang diminta milik pesanan ini
    foreach ($requestedItems as $reqItemId => $reqQty) {
        if (!isset($orderItems[$reqItemId])) {
            $conn->rollback();
            $inTransaction = false;
            sendError(
                'Item pesanan bukan bagian dari pesanan ini',
                ['items' => 'invalid_order_item', 'order_item_id' => $reqItemId],
                400
            );
        }
    }

    // 5. Hitung jumlah yang sudah pernah diajukan/disetujui per item & status ongkir
    $summary   = mg_get_order_refund_summary($conn, $orderId);
    $byItem    = $summary['by_item'];
    $itemRows  = [];
    $itemsAmt  = 0;

    foreach ($requestedItems as $reqItemId => $reqQty) {
        $oi          = $orderItems[$reqItemId];
        $orderedQty  = (int)$oi['quantity'];
        $usedQty     = (int)(($byItem[$reqItemId]['refunded_qty'] ?? 0) + ($byItem[$reqItemId]['pending_qty'] ?? 0));
        $remaining   = $orderedQty - $usedQty;
        $productName = (string)$oi['product_name'];

        if ($reqQty > $remaining) {
            $conn->rollback();
            $inTransaction = false;
            sendError(
                'Jumlah refund untuk produk "' . $productName . '" melebihi sisa yang dapat direfund (tersisa: ' . max(0, $remaining) . ', diminta: ' . $reqQty . ')',
                ['quantity' => 'exceeds_remaining', 'order_item_id' => $reqItemId, 'remaining' => max(0, $remaining)],
                409
            );
        }

        $unitPrice = (int)$oi['unit_price'];
        $amount    = $unitPrice * $reqQty;
        $itemsAmt += $amount;

        $itemRows[] = [
            'order_item_id' => $reqItemId,
            'quantity'      => $reqQty,
            'unit_price'    => $unitPrice,
            'amount'        => $amount,
        ];
    }

    // 6. Ongkir ikut dikembalikan HANYA jika kumulatif semua item pesanan ini penuh direfund & ongkir belum pernah direfund
    $allItemsFullyRefunded = !empty($orderItems);
    foreach ($orderItems as $oiId => $oi) {
        $orderedQty = (int)$oi['quantity'];
        $usedQty    = (int)(($byItem[$oiId]['refunded_qty'] ?? 0) + ($byItem[$oiId]['pending_qty'] ?? 0));
        $addQty     = (int)($requestedItems[$oiId] ?? 0);
        if (($usedQty + $addQty) < $orderedQty) {
            $allItemsFullyRefunded = false;
            break;
        }
    }

    $orderShippingCost = (int)($order['shipping_cost'] ?? 0);
    $shippingRefund    = ($allItemsFullyRefunded && !$summary['shipping_already_refunded'] && $orderShippingCost > 0)
        ? $orderShippingCost
        : 0;
    $totalRefund       = $itemsAmt + $shippingRefund;

    // 7. Insert refunds dengan kode unik RF-YYYYMMDD-XXXXXX (maks 5 percobaan)
    $status      = 'diajukan';
    $maxAttempts = 5;
    for ($attempt = 1; $attempt <= $maxAttempts; $attempt++) {
        $refundCode = mg_generate_refund_code();
        try {
            $stmt = $conn->prepare(
                'INSERT INTO refunds
                 (refund_code, order_id, user_id, status, reason, description, evidence_url,
                  items_amount, shipping_refund, total_refund)
                 VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)'
            );
            $stmt->bind_param(
                'siissssiii',
                $refundCode,
                $orderId,
                $userId,
                $status,
                $reason,
                $description,
                $evidenceUrl,
                $itemsAmt,
                $shippingRefund,
                $totalRefund
            );
            $stmt->execute();
            $refundId = (int)$stmt->insert_id;
            $stmt->close();
            break;
        } catch (mysqli_sql_exception $ex) {
            if ((int)$ex->getCode() === 1062 && $attempt < $maxAttempts) {
                continue;
            }
            throw $ex;
        }
    }

    if ($refundId <= 0) {
        throw new RuntimeException('Gagal membuat kode refund unik');
    }

    // 8. Insert refund_items
    $stmtItem = $conn->prepare(
        'INSERT INTO refund_items (refund_id, order_item_id, quantity, unit_price, amount)
         VALUES (?, ?, ?, ?, ?)'
    );
    foreach ($itemRows as $ir) {
        $stmtItem->bind_param(
            'iiiii',
            $refundId,
            $ir['order_item_id'],
            $ir['quantity'],
            $ir['unit_price'],
            $ir['amount']
        );
        $stmtItem->execute();
    }
    $stmtItem->close();

    $conn->commit();
    $inTransaction = false;

    $detail = mg_fetch_refund_detail($conn, $refundId);
} catch (Throwable $e) {
    if ($inTransaction) {
        try {
            $conn->rollback();
        } catch (Throwable $ignored) {
        }
    }
    sendError('Gagal mengajukan refund', ['db' => 'refund_create_failed'], 500);
}

sendResponse(true, 'Pengajuan refund berhasil dikirim', $detail, 201);
