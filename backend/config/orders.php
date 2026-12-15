<?php
// config/orders.php - Helper bersama untuk endpoint pesanan

require_once __DIR__ . '/app.php';
require_once __DIR__ . '/refunds.php';

if (!defined('MG_ORDER_STATUSES')) {
    define('MG_ORDER_STATUSES', [
        'menunggu_pembayaran',
        'dibayar',
        'dikirim',
        'selesai',
        'dibatalkan',
    ]);
}

if (!defined('MG_PAYMENT_METHODS')) {
    define('MG_PAYMENT_METHODS', [
        'transfer_bank',
        'e_wallet',
        'cod',
    ]);
}

if (!function_exists('mg_generate_order_code')) {
    function mg_generate_order_code() {
        $chars  = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789';
        $maxIdx = strlen($chars) - 1;
        $suffix = '';
        for ($i = 0; $i < 6; $i++) {
            $suffix .= $chars[random_int(0, $maxIdx)];
        }
        return 'MG-' . date('Ymd') . '-' . $suffix;
    }
}

if (!function_exists('mg_format_order_item')) {
    function mg_format_order_item(array $row) {
        $unitPrice = (int)$row['unit_price'];
        $quantity  = (int)$row['quantity'];

        return [
            'id'           => (int)$row['id'],
            'product_id'   => $row['product_id'] !== null ? (int)$row['product_id'] : null,
            'product_name' => $row['product_name'],
            'unit_price'   => $unitPrice,
            'quantity'     => $quantity,
            'subtotal'     => $unitPrice * $quantity,
            'image_url'    => mg_resolve_image_url($row['image_url'] ?? ''),
        ];
    }
}

if (!function_exists('order_log_status')) {
    /**
     * Mencatat satu baris riwayat perubahan status pesanan di DALAM transaksi DB aktif.
     * Melempar exception jika insert gagal agar pemanggil dapat me-rollback seluruh transaksi.
     */
    function order_log_status(mysqli $conn, $orderId, $status, $actorRole, $note = null) {
        $allowedActors = ['pelanggan', 'admin', 'sistem'];
        if (!in_array($status, MG_ORDER_STATUSES, true)) {
            throw new InvalidArgumentException('Status riwayat tidak valid');
        }
        if (!in_array($actorRole, $allowedActors, true)) {
            throw new InvalidArgumentException('actor_role riwayat tidak valid');
        }

        $cleanNote = null;
        if ($note !== null) {
            $trimmed = trim((string)$note);
            if ($trimmed !== '') {
                $cleanNote = function_exists('mb_substr')
                    ? mb_substr($trimmed, 0, 100, 'UTF-8')
                    : substr($trimmed, 0, 100);
            }
        }

        $oid  = (int)$orderId;
        $stmt = $conn->prepare(
            'INSERT INTO order_status_history (order_id, status, actor_role, note)
             VALUES (?, ?, ?, ?)'
        );
        if (!$stmt) {
            throw new RuntimeException('Gagal menyiapkan query order_status_history');
        }
        $stmt->bind_param('isss', $oid, $status, $actorRole, $cleanNote);
        if (!$stmt->execute()) {
            $err = $stmt->error;
            $stmt->close();
            throw new RuntimeException('Gagal menyimpan order_status_history: ' . $err);
        }
        $stmt->close();
    }
}

if (!function_exists('mg_fetch_order_detail')) {
    function mg_fetch_order_detail(mysqli $conn, $orderId) {
        $stmt = $conn->prepare(
            'SELECT id, order_code, status, payment_method, paid_via, midtrans_order_id,
                    total_price, subtotal, shipping_cost, shipping_courier_code,
                    shipping_courier_name, shipping_service, shipping_etd, shipping_source,
                    shipping_destination_id, shipping_destination_label,
                    total_weight_gram, tracking_number, shipped_at,
                    recipient_name, recipient_phone, shipping_address, paid_at, created_at, updated_at
             FROM orders
             WHERE id = ?
             LIMIT 1'
        );
        $stmt->bind_param('i', $orderId);
        $stmt->execute();
        $order = $stmt->get_result()->fetch_assoc();
        $stmt->close();

        if (!$order) {
            return null;
        }

        $stmt = $conn->prepare(
            'SELECT id, product_id, product_name, unit_price, quantity, image_url
             FROM order_items
             WHERE order_id = ?
             ORDER BY id ASC'
        );
        $stmt->bind_param('i', $orderId);
        $stmt->execute();
        $result = $stmt->get_result();

        $refundSummary = mg_get_order_refund_summary($conn, $orderId);
        $refundByItem  = $refundSummary['by_item'];
        $refundWindow  = mg_get_order_refund_window($conn, $order);

        $items              = [];
        $totalItems         = 0;
        $totalRefundableQty = 0;
        while ($row = $result->fetch_assoc()) {
            $formatted     = mg_format_order_item($row);
            $oiId          = $formatted['id'];
            $refundedQty   = (int)($refundByItem[$oiId]['refunded_qty'] ?? 0);
            $pendingQty    = (int)($refundByItem[$oiId]['pending_qty'] ?? 0);
            $refundableQty = max(0, $formatted['quantity'] - $refundedQty - $pendingQty);

            $formatted['refunded_qty']   = $refundedQty;
            $formatted['pending_qty']    = $pendingQty;
            $formatted['refundable_qty'] = $refundableQty;

            $items[]             = $formatted;
            $totalItems         += $formatted['quantity'];
            $totalRefundableQty += $refundableQty;
        }
        $stmt->close();

        // Ambil riwayat perubahan status (timeline), urut waktu naik lalu id naik
        $stmt = $conn->prepare(
            'SELECT status, actor_role, note, created_at
             FROM order_status_history
             WHERE order_id = ?
             ORDER BY created_at ASC, id ASC'
        );
        $stmt->bind_param('i', $orderId);
        $stmt->execute();
        $histRes = $stmt->get_result();

        $statusHistory = [];
        while ($h = $histRes->fetch_assoc()) {
            $statusHistory[] = [
                'status'     => $h['status'],
                'actor_role' => $h['actor_role'],
                'note'       => $h['note'],
                'created_at' => $h['created_at'],
            ];
        }
        $stmt->close();

        return [
            'id'                    => (int)$order['id'],
            'order_code'            => $order['order_code'],
            'status'                => $order['status'],
            'payment_method'        => $order['payment_method'],
            'paid_via'              => $order['paid_via'],
            'midtrans_pending'      => (!empty($order['midtrans_order_id']) && $order['status'] === 'menunggu_pembayaran'),
            'subtotal'              => (int)$order['subtotal'],
            'shipping_cost'         => (int)$order['shipping_cost'],
            'shipping_courier_code' => $order['shipping_courier_code'],
            'shipping_courier_name' => $order['shipping_courier_name'],
            'shipping_service'      => $order['shipping_service'],
            'shipping_etd'          => $order['shipping_etd'],
            'shipping_source'       => $order['shipping_source'],
            'shipping_destination_id'    => $order['shipping_destination_id'] !== null ? (int)$order['shipping_destination_id'] : null,
            'shipping_destination_label' => $order['shipping_destination_label'],
            'total_weight_gram'     => (int)$order['total_weight_gram'],
            'total_price'           => (int)$order['total_price'],
            'total_items'           => $totalItems,
            'tracking_number'       => $order['tracking_number'],
            'shipped_at'            => $order['shipped_at'],
            'recipient_name'        => $order['recipient_name'],
            'recipient_phone'       => $order['recipient_phone'],
            'shipping_address'      => $order['shipping_address'],
            'paid_at'               => $order['paid_at'],
            'created_at'            => $order['created_at'],
            'items'                 => $items,
            'status_history'        => $statusHistory,
            'refund_info'           => [
                'refundable'     => ($order['status'] === 'selesai'
                                     && $refundWindow['within_window']
                                     && !$refundSummary['has_pending']
                                     && $totalRefundableQty > 0),
                'deadline'       => $refundWindow['deadline'],
                'has_pending'    => $refundSummary['has_pending'],
                'total_refunded' => $refundSummary['total_refunded'],
            ],
        ];
    }
}
