<?php
// config/refunds.php - Helper bersama untuk fitur Refund per Produk (Revisi 3)

require_once __DIR__ . '/app.php';

if (!defined('MG_REFUND_STATUSES')) {
    define('MG_REFUND_STATUSES', [
        'diajukan',
        'disetujui',
        'ditolak',
    ]);
}

if (!defined('MG_REFUND_REASONS')) {
    define('MG_REFUND_REASONS', [
        'cacat_produk',
        'rusak_pengiriman',
        'salah_barang',
        'lainnya',
    ]);
}

if (!defined('MG_REFUND_WINDOW_DAYS')) {
    define('MG_REFUND_WINDOW_DAYS', 7);
}

if (!defined('MG_REFUND_UPLOAD_REL_DIR')) {
    define('MG_REFUND_UPLOAD_REL_DIR', 'uploads/refunds');
}

if (!defined('MG_REFUND_UPLOAD_DIR')) {
    define('MG_REFUND_UPLOAD_DIR', __DIR__ . '/../uploads/refunds');
}

if (!function_exists('mg_generate_refund_code')) {
    function mg_generate_refund_code() {
        $chars  = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789';
        $maxIdx = strlen($chars) - 1;
        $suffix = '';
        for ($i = 0; $i < 6; $i++) {
            $suffix .= $chars[random_int(0, $maxIdx)];
        }
        return 'RF-' . date('Ymd') . '-' . $suffix;
    }
}

if (!function_exists('mg_validate_refund_evidence')) {
    /**
     * Memvalidasi path relatif bukti foto refund milik user tertentu dan memastikan file ada di disk.
     * Pola wajib: uploads/refunds/u{userId}-[a-f0-9]{16,}.(jpg|jpeg|png|webp)
     *
     * @return string|false Path relatif bersih jika valid, atau false.
     */
    function mg_validate_refund_evidence($rawUrl, $userId) {
        if (!is_string($rawUrl)) {
            return false;
        }
        $clean = trim($rawUrl);
        if ($clean === '' || strpos($clean, '..') !== false) {
            return false;
        }
        $uid   = (int)$userId;
        $regex = '/^uploads\/refunds\/u' . $uid . '-[a-f0-9]{16,}\.(jpg|jpeg|png|webp)$/';
        if (!preg_match($regex, $clean)) {
            return false;
        }

        $fullPath = __DIR__ . '/../' . $clean;
        if (!is_file($fullPath) || !is_readable($fullPath)) {
            return false;
        }
        return $clean;
    }
}

if (!function_exists('mg_get_order_completed_at')) {
    /**
     * Mengambil waktu pesanan menjadi 'selesai' dari order_status_history,
     * atau fallback ke orders.updated_at bila baris riwayat tidak ada.
     */
    function mg_get_order_completed_at(mysqli $conn, $orderId, $fallbackUpdatedAt = null) {
        $oid  = (int)$orderId;
        $stmt = $conn->prepare(
            "SELECT created_at
             FROM order_status_history
             WHERE order_id = ? AND status = 'selesai'
             ORDER BY created_at DESC, id DESC
             LIMIT 1"
        );
        $stmt->bind_param('i', $oid);
        $stmt->execute();
        $row = $stmt->get_result()->fetch_assoc();
        $stmt->close();

        if ($row && !empty($row['created_at'])) {
            return (string)$row['created_at'];
        }
        if ($fallbackUpdatedAt !== null && trim((string)$fallbackUpdatedAt) !== '') {
            return (string)$fallbackUpdatedAt;
        }
        return null;
    }
}

if (!function_exists('mg_get_order_refund_window')) {
    /**
     * Menghitung batas waktu pengajuan refund (7 hari sejak status 'selesai') menggunakan waktu MariaDB.
     *
     * @return array ['completed_at' => ?string, 'deadline' => ?string, 'within_window' => bool]
     */
    function mg_get_order_refund_window(mysqli $conn, array $order) {
        if (($order['status'] ?? '') !== 'selesai') {
            return [
                'completed_at'  => null,
                'deadline'      => null,
                'within_window' => false,
            ];
        }

        $completedAt = mg_get_order_completed_at(
            $conn,
            (int)$order['id'],
            $order['updated_at'] ?? null
        );
        if ($completedAt === null) {
            return [
                'completed_at'  => null,
                'deadline'      => null,
                'within_window' => false,
            ];
        }

        $days = (int)MG_REFUND_WINDOW_DAYS;
        $stmt = $conn->prepare(
            'SELECT DATE_ADD(?, INTERVAL ? DAY) AS deadline,
                    (NOW() <= DATE_ADD(?, INTERVAL ? DAY)) AS within_window'
        );
        $stmt->bind_param('sisi', $completedAt, $days, $completedAt, $days);
        $stmt->execute();
        $winRow = $stmt->get_result()->fetch_assoc();
        $stmt->close();

        return [
            'completed_at'  => $completedAt,
            'deadline'      => $winRow['deadline'] ?? null,
            'within_window' => ((int)($winRow['within_window'] ?? 0) === 1),
        ];
    }
}

if (!function_exists('mg_get_order_refund_summary')) {
    /**
     * Merangkum status refund sebuah pesanan: jumlah per item (disetujui & diajukan),
     * keberadaan refund diajukan, total dana sudah direfund, dan apakah ongkir sudah direfund.
     */
    function mg_get_order_refund_summary(mysqli $conn, $orderId) {
        $oid = (int)$orderId;

        $stmt = $conn->prepare(
            "SELECT
                SUM(CASE WHEN status = 'diajukan' THEN 1 ELSE 0 END) AS pending_count,
                COALESCE(SUM(CASE WHEN status = 'disetujui' THEN total_refund ELSE 0 END), 0) AS total_refunded,
                COALESCE(SUM(CASE WHEN status IN ('diajukan','disetujui') THEN shipping_refund ELSE 0 END), 0) AS shipping_refunded
             FROM refunds
             WHERE order_id = ?"
        );
        $stmt->bind_param('i', $oid);
        $stmt->execute();
        $agg = $stmt->get_result()->fetch_assoc();
        $stmt->close();

        $stmt = $conn->prepare(
            "SELECT ri.order_item_id,
                    COALESCE(SUM(CASE WHEN r.status = 'disetujui' THEN ri.quantity ELSE 0 END), 0) AS refunded_qty,
                    COALESCE(SUM(CASE WHEN r.status = 'diajukan'  THEN ri.quantity ELSE 0 END), 0) AS pending_qty
             FROM refund_items ri
             INNER JOIN refunds r ON r.id = ri.refund_id
             WHERE r.order_id = ? AND r.status IN ('diajukan', 'disetujui')
             GROUP BY ri.order_item_id"
        );
        $stmt->bind_param('i', $oid);
        $stmt->execute();
        $res = $stmt->get_result();

        $byItem = [];
        while ($row = $res->fetch_assoc()) {
            $itemId          = (int)$row['order_item_id'];
            $byItem[$itemId] = [
                'refunded_qty' => (int)$row['refunded_qty'],
                'pending_qty'  => (int)$row['pending_qty'],
            ];
        }
        $stmt->close();

        return [
            'has_pending'               => ((int)($agg['pending_count'] ?? 0) > 0),
            'total_refunded'            => (int)($agg['total_refunded'] ?? 0),
            'shipping_already_refunded' => ((int)($agg['shipping_refunded'] ?? 0) > 0),
            'by_item'                   => $byItem,
        ];
    }
}

if (!function_exists('mg_fetch_refund_detail')) {
    /**
     * Mengambil detail lengkap satu refund beserta items[] dan URL gambar absolut.
     */
    function mg_fetch_refund_detail(mysqli $conn, $refundId) {
        $rid  = (int)$refundId;
        $stmt = $conn->prepare(
            'SELECT r.id, r.refund_code, r.order_id, o.order_code, r.user_id,
                    u.name AS customer_name, u.email AS customer_email,
                    r.status, r.reason, r.description, r.evidence_url,
                    r.items_amount, r.shipping_refund, r.total_refund,
                    r.admin_note, r.processed_by, p.name AS processed_by_name,
                    r.processed_at, r.created_at, r.updated_at
             FROM refunds r
             INNER JOIN orders o ON o.id = r.order_id
             INNER JOIN users u ON u.id = r.user_id
             LEFT JOIN users p ON p.id = r.processed_by
             WHERE r.id = ?
             LIMIT 1'
        );
        $stmt->bind_param('i', $rid);
        $stmt->execute();
        $row = $stmt->get_result()->fetch_assoc();
        $stmt->close();

        if (!$row) {
            return null;
        }

        $stmt = $conn->prepare(
            'SELECT ri.id, ri.order_item_id, oi.product_name, ri.quantity,
                    ri.unit_price, ri.amount, oi.image_url
             FROM refund_items ri
             INNER JOIN order_items oi ON oi.id = ri.order_item_id
             WHERE ri.refund_id = ?
             ORDER BY ri.id ASC'
        );
        $stmt->bind_param('i', $rid);
        $stmt->execute();
        $itemRes = $stmt->get_result();

        $items = [];
        while ($it = $itemRes->fetch_assoc()) {
            $items[] = [
                'order_item_id' => (int)$it['order_item_id'],
                'product_name'  => $it['product_name'],
                'quantity'      => (int)$it['quantity'],
                'unit_price'    => (int)$it['unit_price'],
                'amount'        => (int)$it['amount'],
                'image_url'     => mg_resolve_image_url($it['image_url'] ?? ''),
            ];
        }
        $stmt->close();

        return [
            'id'                => (int)$row['id'],
            'refund_code'       => $row['refund_code'],
            'order_id'          => (int)$row['order_id'],
            'order_code'        => $row['order_code'],
            'user_id'           => (int)$row['user_id'],
            'customer_name'     => $row['customer_name'],
            'customer_email'    => $row['customer_email'],
            'status'            => $row['status'],
            'reason'            => $row['reason'],
            'description'       => $row['description'],
            'evidence_url'      => mg_resolve_image_url($row['evidence_url'] ?? ''),
            'items_amount'      => (int)$row['items_amount'],
            'shipping_refund'   => (int)$row['shipping_refund'],
            'total_refund'      => (int)$row['total_refund'],
            'admin_note'        => $row['admin_note'],
            'processed_by'      => $row['processed_by'] !== null ? (int)$row['processed_by'] : null,
            'processed_by_name' => $row['processed_by_name'],
            'processed_at'      => $row['processed_at'],
            'created_at'        => $row['created_at'],
            'updated_at'        => $row['updated_at'],
            'items'             => $items,
        ];
    }
}
