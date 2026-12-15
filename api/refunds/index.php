<?php
// api/refunds/index.php - GET /api/refunds (Endpoint No. 39, daftar refund milik user login)

require_once __DIR__ . '/../../config/app.php';
require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';
require_once __DIR__ . '/../../config/refunds.php';

$payload = requireAuth();
$userId  = (int)$payload['sub'];

$page   = max(1, (int)($_GET['page'] ?? 1));
$limit  = min(100, max(1, (int)($_GET['limit'] ?? 20)));
$offset = ($page - 1) * $limit;

$statusFilter = isset($_GET['status']) ? trim((string)$_GET['status']) : '';
if ($statusFilter !== '' && !in_array($statusFilter, MG_REFUND_STATUSES, true)) {
    sendError('Status refund tidak valid', ['status' => 'invalid'], 400);
}

try {
    if ($statusFilter !== '') {
        $stmt = $conn->prepare('SELECT COUNT(*) AS total FROM refunds WHERE user_id = ? AND status = ?');
        $stmt->bind_param('is', $userId, $statusFilter);
    } else {
        $stmt = $conn->prepare('SELECT COUNT(*) AS total FROM refunds WHERE user_id = ?');
        $stmt->bind_param('i', $userId);
    }
    $stmt->execute();
    $total = (int)$stmt->get_result()->fetch_assoc()['total'];
    $stmt->close();

    if ($statusFilter !== '') {
        $stmt = $conn->prepare(
            'SELECT r.id, r.refund_code, r.order_id, o.order_code, r.status,
                    r.reason, r.total_refund, r.created_at
             FROM refunds r
             INNER JOIN orders o ON o.id = r.order_id
             WHERE r.user_id = ? AND r.status = ?
             ORDER BY r.created_at DESC, r.id DESC
             LIMIT ? OFFSET ?'
        );
        $stmt->bind_param('isii', $userId, $statusFilter, $limit, $offset);
    } else {
        $stmt = $conn->prepare(
            'SELECT r.id, r.refund_code, r.order_id, o.order_code, r.status,
                    r.reason, r.total_refund, r.created_at
             FROM refunds r
             INNER JOIN orders o ON o.id = r.order_id
             WHERE r.user_id = ?
             ORDER BY r.created_at DESC, r.id DESC
             LIMIT ? OFFSET ?'
        );
        $stmt->bind_param('iii', $userId, $limit, $offset);
    }
    $stmt->execute();
    $res = $stmt->get_result();

    $refunds   = [];
    $refundIds = [];
    while ($row = $res->fetch_assoc()) {
        $rid         = (int)$row['id'];
        $refundIds[] = $rid;
        $refunds[]   = [
            'id'           => $rid,
            'refund_code'  => $row['refund_code'],
            'order_id'     => (int)$row['order_id'],
            'order_code'   => $row['order_code'],
            'status'       => $row['status'],
            'reason'       => $row['reason'],
            'total_refund' => (int)$row['total_refund'],
            'created_at'   => $row['created_at'],
            'preview'      => null,
        ];
    }
    $stmt->close();

    // Ambil preview produk pertama & jumlah item refund dalam satu query (tanpa N+1)
    if (!empty($refundIds)) {
        $placeholders = implode(',', array_fill(0, count($refundIds), '?'));
        $types        = str_repeat('i', count($refundIds));
        $stmt         = $conn->prepare(
            "SELECT ri.refund_id, oi.product_name, ri.quantity
             FROM refund_items ri
             INNER JOIN order_items oi ON oi.id = ri.order_item_id
             WHERE ri.refund_id IN ($placeholders)
             ORDER BY ri.refund_id ASC, ri.id ASC"
        );
        $stmt->bind_param($types, ...$refundIds);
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
    sendError('Gagal mengambil daftar refund', ['db' => 'query_failed'], 500);
}

http_response_code(200);
header('Content-Type: application/json');
echo json_encode([
    'status'  => true,
    'message' => 'Daftar refund berhasil diambil',
    'data'    => $refunds,
    'meta'    => [
        'page'        => $page,
        'limit'       => $limit,
        'total'       => $total,
        'total_pages' => (int)ceil($total / $limit),
    ],
], JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
exit;
