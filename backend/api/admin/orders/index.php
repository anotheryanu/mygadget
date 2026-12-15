<?php
// api/admin/orders/index.php - GET /api/admin/orders (Endpoint No. 28, khusus admin)

require_once __DIR__ . '/../../../config/app.php';
require_once __DIR__ . '/../../../config/database.php';
require_once __DIR__ . '/../../../config/response.php';
require_once __DIR__ . '/../../../config/auth.php';
require_once __DIR__ . '/../../../config/orders.php';

$payload = requireAuth('admin');

$page   = max(1, (int)($_GET['page'] ?? 1));
$limit  = min(100, max(1, (int)($_GET['limit'] ?? 20)));
$offset = ($page - 1) * $limit;

$statusFilter = isset($_GET['status']) ? trim((string)$_GET['status']) : '';
if ($statusFilter !== '' && !in_array($statusFilter, MG_ORDER_STATUSES, true)) {
    sendError('Status pesanan tidak valid', ['status' => 'invalid'], 400);
}

try {
    // Hitung total semua pesanan (sesuai filter status bila ada)
    if ($statusFilter !== '') {
        $stmt = $conn->prepare('SELECT COUNT(*) AS total FROM orders WHERE status = ?');
        $stmt->bind_param('s', $statusFilter);
    } else {
        $stmt = $conn->prepare('SELECT COUNT(*) AS total FROM orders');
    }
    $stmt->execute();
    $total = (int)$stmt->get_result()->fetch_assoc()['total'];
    $stmt->close();

    // Ambil daftar pesanan terbaru di atas beserta info pelanggan (JOIN users)
    if ($statusFilter !== '') {
        $stmt = $conn->prepare(
            'SELECT o.id, o.order_code, o.user_id, u.name AS customer_name, u.email AS customer_email,
                    o.status, o.payment_method, o.paid_via, o.total_price,
                    o.shipping_cost, o.tracking_number,
                    o.recipient_name, o.recipient_phone, o.shipping_address,
                    o.paid_at, o.created_at
             FROM orders o
             INNER JOIN users u ON u.id = o.user_id
             WHERE o.status = ?
             ORDER BY o.created_at DESC, o.id DESC
             LIMIT ? OFFSET ?'
        );
        $stmt->bind_param('sii', $statusFilter, $limit, $offset);
    } else {
        $stmt = $conn->prepare(
            'SELECT o.id, o.order_code, o.user_id, u.name AS customer_name, u.email AS customer_email,
                    o.status, o.payment_method, o.paid_via, o.total_price,
                    o.shipping_cost, o.tracking_number,
                    o.recipient_name, o.recipient_phone, o.shipping_address,
                    o.paid_at, o.created_at
             FROM orders o
             INNER JOIN users u ON u.id = o.user_id
             ORDER BY o.created_at DESC, o.id DESC
             LIMIT ? OFFSET ?'
        );
        $stmt->bind_param('ii', $limit, $offset);
    }
    $stmt->execute();
    $result = $stmt->get_result();

    $orders   = [];
    $orderIds = [];
    while ($row = $result->fetch_assoc()) {
        $oid        = (int)$row['id'];
        $orderIds[] = $oid;
        $orders[]   = [
            'id'               => $oid,
            'order_code'       => $row['order_code'],
            'status'           => $row['status'],
            'shipping_cost'    => (int)$row['shipping_cost'],
            'tracking_number'  => $row['tracking_number'],
            'total_price'      => (int)$row['total_price'],
            'total_items'      => 0,
            'created_at'       => $row['created_at'],
            'paid_at'          => $row['paid_at'],
            'paid_via'         => $row['paid_via'],
            'user_id'          => (int)$row['user_id'],
            'customer_name'    => $row['customer_name'],
            'customer_email'   => $row['customer_email'],
            'recipient_name'   => $row['recipient_name'],
            'recipient_phone'  => $row['recipient_phone'],
            'shipping_address' => $row['shipping_address'],
            'payment_method'   => $row['payment_method'],
            'items'            => [],
        ];
    }
    $stmt->close();

    // Ambil semua item pesanan untuk halaman ini dalam satu query IN (...) agar tidak N+1
    if (!empty($orderIds)) {
        $placeholders = implode(',', array_fill(0, count($orderIds), '?'));
        $types        = str_repeat('i', count($orderIds));
        $stmt         = $conn->prepare(
            "SELECT id, order_id, product_id, product_name, unit_price, quantity, image_url
             FROM order_items
             WHERE order_id IN ($placeholders)
             ORDER BY order_id ASC, id ASC"
        );
        $stmt->bind_param($types, ...$orderIds);
        $stmt->execute();
        $itemRes = $stmt->get_result();

        $itemsByOrder = [];
        $qtyByOrder   = [];
        while ($it = $itemRes->fetch_assoc()) {
            $oid       = (int)$it['order_id'];
            $formatted = mg_format_order_item($it);
            $itemsByOrder[$oid][] = $formatted;
            $qtyByOrder[$oid]     = ($qtyByOrder[$oid] ?? 0) + $formatted['quantity'];
        }
        $stmt->close();

        foreach ($orders as &$ord) {
            $oid = $ord['id'];
            if (isset($itemsByOrder[$oid])) {
                $ord['items']       = $itemsByOrder[$oid];
                $ord['total_items'] = $qtyByOrder[$oid];
            }
        }
        unset($ord);
    }
} catch (Throwable $e) {
    sendError('Gagal mengambil daftar pesanan admin', ['db' => 'query_failed'], 500);
}

http_response_code(200);
header('Content-Type: application/json');
echo json_encode([
    'status'  => true,
    'message' => 'Daftar pesanan admin berhasil diambil',
    'data'    => $orders,
    'meta'    => [
        'page'        => $page,
        'limit'       => $limit,
        'total'       => $total,
        'total_pages' => (int)ceil($total / $limit),
    ],
], JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
exit;
