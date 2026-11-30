<?php
// config/orders.php - Helper bersama untuk endpoint pesanan

require_once __DIR__ . '/app.php';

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

if (!function_exists('mg_fetch_order_detail')) {
    function mg_fetch_order_detail(mysqli $conn, $orderId) {
        $stmt = $conn->prepare(
            'SELECT id, order_code, status, payment_method, paid_via, midtrans_order_id, total_price,
                    recipient_name, recipient_phone, shipping_address, paid_at, created_at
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

        $items      = [];
        $totalItems = 0;
        while ($row = $result->fetch_assoc()) {
            $formatted   = mg_format_order_item($row);
            $items[]     = $formatted;
            $totalItems += $formatted['quantity'];
        }
        $stmt->close();

        return [
            'id'               => (int)$order['id'],
            'order_code'       => $order['order_code'],
            'status'           => $order['status'],
            'payment_method'   => $order['payment_method'],
            'paid_via'         => $order['paid_via'],
            'midtrans_pending' => (!empty($order['midtrans_order_id']) && $order['status'] === 'menunggu_pembayaran'),
            'total_price'      => (int)$order['total_price'],
            'total_items'      => $totalItems,
            'recipient_name'   => $order['recipient_name'],
            'recipient_phone'  => $order['recipient_phone'],
            'shipping_address' => $order['shipping_address'],
            'paid_at'          => $order['paid_at'],
            'created_at'       => $order['created_at'],
            'items'            => $items,
        ];
    }
}
