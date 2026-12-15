<?php
// api/admin/refunds/index.php - GET /api/admin/refunds (Endpoint No. 41, khusus admin)

require_once __DIR__ . '/../../../config/app.php';
require_once __DIR__ . '/../../../config/database.php';
require_once __DIR__ . '/../../../config/response.php';
require_once __DIR__ . '/../../../config/auth.php';
require_once __DIR__ . '/../../../config/refunds.php';

$payload = requireAuth('admin');

$page   = max(1, (int)($_GET['page'] ?? 1));
$limit  = min(100, max(1, (int)($_GET['limit'] ?? 20)));
$offset = ($page - 1) * $limit;

$statusFilter = isset($_GET['status']) ? trim((string)$_GET['status']) : '';
if ($statusFilter !== '' && !in_array($statusFilter, MG_REFUND_STATUSES, true)) {
    sendError('Status refund tidak valid', ['status' => 'invalid'], 400);
}

$search = isset($_GET['search']) ? trim((string)$_GET['search']) : '';

try {
    $where  = [];
    $params = [];
    $types  = '';

    if ($statusFilter !== '') {
        $where[]  = 'r.status = ?';
        $params[] = $statusFilter;
        $types   .= 's';
    }

    if ($search !== '') {
        $like     = '%' . $search . '%';
        $where[]  = '(r.refund_code LIKE ? OR o.order_code LIKE ? OR u.name LIKE ?)';
        $params[] = $like;
        $params[] = $like;
        $params[] = $like;
        $types   .= 'sss';
    }

    $whereSql = !empty($where) ? 'WHERE ' . implode(' AND ', $where) : '';

    $countSql = "SELECT COUNT(*) AS total
                 FROM refunds r
                 INNER JOIN orders o ON o.id = r.order_id
                 INNER JOIN users u ON u.id = r.user_id
                 $whereSql";
    $stmt = $conn->prepare($countSql);
    if (!empty($params)) {
        $stmt->bind_param($types, ...$params);
    }
    $stmt->execute();
    $total = (int)$stmt->get_result()->fetch_assoc()['total'];
    $stmt->close();

    $listSql = "SELECT r.id, r.refund_code, r.order_id, o.order_code, r.user_id,
                       u.name AS customer_name, u.email AS customer_email,
                       r.status, r.reason, r.items_amount, r.shipping_refund,
                       r.total_refund, r.processed_at, r.created_at
                FROM refunds r
                INNER JOIN orders o ON o.id = r.order_id
                INNER JOIN users u ON u.id = r.user_id
                $whereSql
                ORDER BY r.created_at DESC, r.id DESC
                LIMIT ? OFFSET ?";
    $listParams   = $params;
    $listParams[] = $limit;
    $listParams[] = $offset;
    $listTypes    = $types . 'ii';

    $stmt = $conn->prepare($listSql);
    $stmt->bind_param($listTypes, ...$listParams);
    $stmt->execute();
    $res = $stmt->get_result();

    $refunds   = [];
    $refundIds = [];
    while ($row = $res->fetch_assoc()) {
        $rid         = (int)$row['id'];
        $refundIds[] = $rid;
        $refunds[]   = [
            'id'              => $rid,
            'refund_code'     => $row['refund_code'],
            'order_id'        => (int)$row['order_id'],
            'order_code'      => $row['order_code'],
            'user_id'         => (int)$row['user_id'],
            'customer_name'   => $row['customer_name'],
            'customer_email'  => $row['customer_email'],
            'status'          => $row['status'],
            'reason'          => $row['reason'],
            'items_amount'    => (int)$row['items_amount'],
            'shipping_refund' => (int)$row['shipping_refund'],
            'total_refund'    => (int)$row['total_refund'],
            'processed_at'    => $row['processed_at'],
            'created_at'      => $row['created_at'],
            'preview'         => null,
        ];
    }
    $stmt->close();

    if (!empty($refundIds)) {
        $placeholders = implode(',', array_fill(0, count($refundIds), '?'));
        $pTypes       = str_repeat('i', count($refundIds));
        $stmt         = $conn->prepare(
            "SELECT ri.refund_id, oi.product_name
             FROM refund_items ri
             INNER JOIN order_items oi ON oi.id = ri.order_item_id
             WHERE ri.refund_id IN ($placeholders)
             ORDER BY ri.refund_id ASC, ri.id ASC"
        );
        $stmt->bind_param($pTypes, ...$refundIds);
        $stmt->execute();
        $itemRes = $stmt->get_result();

        $previewMap = [];
        while ($it = $itemRes->fetch_assoc()) {
            $rid = (int)$it['refund_id'];
            if (!isset($previewMap[$rid])) {
                $previewMap[$rid] = [
                    'product_name' => $it['product_name'],
                    'items_count'  => 0,
                ];
            }
            $previewMap[$rid]['items_count'] += 1;
        }
        $stmt->close();

        foreach ($refunds as &$ref) {
            $rid = $ref['id'];
            if (isset($previewMap[$rid])) {
                $ref['preview'] = $previewMap[$rid];
            }
        }
        unset($ref);
    }
} catch (Throwable $e) {
    sendError('Gagal mengambil daftar refund admin', ['db' => 'query_failed'], 500);
}

http_response_code(200);
header('Content-Type: application/json');
echo json_encode([
    'status'  => true,
    'message' => 'Daftar refund admin berhasil diambil',
    'data'    => $refunds,
    'meta'    => [
        'page'        => $page,
        'limit'       => $limit,
        'total'       => $total,
        'total_pages' => (int)ceil($total / $limit),
    ],
], JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
exit;
