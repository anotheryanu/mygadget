<?php
// api/orders/index.php - GET /api/orders

require_once __DIR__ . '/../../config/app.php';
require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';
require_once __DIR__ . '/../../config/orders.php';

$payload = requireAuth();
$userId  = (int)$payload['sub'];

$page   = max(1, (int)($_GET['page'] ?? 1));
$limit  = min(100, max(1, (int)($_GET['limit'] ?? 20)));
$offset = ($page - 1) * $limit;

$statusFilter = isset($_GET['status']) ? trim((string)$_GET['status']) : '';
if ($statusFilter !== '' && !in_array($statusFilter, MG_ORDER_STATUSES, true)) {
    sendError('Status pesanan tidak valid', ['status' => 'invalid'], 400);
}

try {
    // Hitung total pesanan milik user
    if ($statusFilter !== '') {
        $stmt = $conn->prepare('SELECT COUNT(*) AS total FROM orders WHERE user_id = ? AND status = ?');
        $stmt->bind_param('is', $userId, $statusFilter);
    } else {
        $stmt = $conn->prepare('SELECT COUNT(*) AS total FROM orders WHERE user_id = ?');
        $stmt->bind_param('i', $userId);
    }
    $stmt->execute();
    $total = (int)$stmt->get_result()->fetch_assoc()['total'];
    $stmt->close();

    // Ambil daftar pesanan terbaru dulu
    if ($statusFilter !== '') {
        $stmt = $conn->prepare(
            'SELECT id, order_code, status, payment_method, paid_via, total_price,
                    shipping_cost, tracking_number, created_at
             FROM orders
             WHERE user_id = ? AND status = ?
             ORDER BY created_at DESC, id DESC
             LIMIT ? OFFSET ?'
        );
        $stmt->bind_param('isii', $userId, $statusFilter, $limit, $offset);
    } else {
        $stmt = $conn->prepare(
            'SELECT id, order_code, status, payment_method, paid_via, total_price,
                    shipping_cost, tracking_number, created_at
             FROM orders
             WHERE user_id = ?
             ORDER BY created_at DESC, id DESC
             LIMIT ? OFFSET ?'
        );
        $stmt->bind_param('iii', $userId, $limit, $offset);
    }
    $stmt->execute();
    $result = $stmt->get_result();

    $orders   = [];
    $orderIds = [];
    while ($row = $result->fetch_assoc()) {
        $oid        = (int)$row['id'];
        $orderIds[] = $oid;
        $orders[]   = [
            'id'              => $oid,
            'order_code'      => $row['order_code'],
            'status'          => $row['status'],
            'payment_method'  => $row['payment_method'],
            'paid_via'        => $row['paid_via'],
            'shipping_cost'   => (int)$row['shipping_cost'],
            'tracking_number' => $row['tracking_number'],
            'total_price'     => (int)$row['total_price'],
            'total_items'     => 0,
            'items_count'     => 0,
            'created_at'      => $row['created_at'],
            'preview'         => null,
        ];
    }
    $stmt->close();

    // Ambil ringkasan item & preview item pertama dalam satu query
    if (!empty($orderIds)) {
        $placeholders = implode(',', array_fill(0, count($orderIds), '?'));
        $types        = str_repeat('i', count($orderIds));
        $stmt         = $conn->prepare(
            "SELECT order_id, product_name, image_url, quantity
             FROM order_items
             WHERE order_id IN ($placeholders)
             ORDER BY order_id ASC, id ASC"
        );
        $stmt->bind_param($types, ...$orderIds);
        $stmt->execute();
        $itemResult = $stmt->get_result();

        $stats = [];
        while ($it = $itemResult->fetch_assoc()) {
            $oid = (int)$it['order_id'];
            if (!isset($stats[$oid])) {
                $stats[$oid] = [
                    'total_items' => 0,
                    'items_count' => 0,
                    'preview'     => [
                        'product_name' => $it['product_name'],
                        'image_url'    => mg_resolve_image_url($it['image_url'] ?? ''),
                    ],
                ];
            }
            $stats[$oid]['total_items'] += (int)$it['quantity'];
            $stats[$oid]['items_count'] += 1;
        }
        $stmt->close();

        foreach ($orders as &$ord) {
            $oid = $ord['id'];
            if (isset($stats[$oid])) {
                $ord['total_items'] = $stats[$oid]['total_items'];
                $ord['items_count'] = $stats[$oid]['items_count'];
                $ord['preview']     = $stats[$oid]['preview'];
            }
        }
        unset($ord);
    }
} catch (Throwable $e) {
    sendError('Gagal mengambil daftar pesanan', ['db' => 'query_failed'], 500);
}

http_response_code(200);
header('Content-Type: application/json');
echo json_encode([
    'status'  => true,
    'message' => 'Daftar pesanan berhasil diambil',
    'data'    => $orders,
    'meta'    => [
        'page'        => $page,
        'limit'       => $limit,
        'total'       => $total,
        'total_pages' => (int)ceil($total / $limit),
    ],
], JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
exit;
