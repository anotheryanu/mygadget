<?php
// api/reviews/index.php - GET /api/products/{id}/reviews (Endpoint No. 31)

require_once __DIR__ . '/../../config/app.php';
require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/reviews.php';

$productId = (int)($_GET['id'] ?? 0);
if ($productId <= 0) {
    sendError('ID produk tidak valid', ['id' => 'invalid'], 400);
}

$page   = max(1, (int)($_GET['page'] ?? 1));
$limit  = min(50, max(1, (int)($_GET['limit'] ?? 10)));
$offset = ($page - 1) * $limit;

$optionalPayload = mg_optional_auth($conn);
$currentUserId   = $optionalPayload ? (int)$optionalPayload['sub'] : null;

try {
    // Pastikan produk ada
    $stmt = $conn->prepare('SELECT id FROM products WHERE id = ? LIMIT 1');
    $stmt->bind_param('i', $productId);
    $stmt->execute();
    $exists = $stmt->get_result()->num_rows > 0;
    $stmt->close();

    if (!$exists) {
        sendError('Produk tidak ditemukan', ['id' => 'not_found'], 404);
    }

    // Ringkasan distribusi, jumlah, dan rata-rata dalam satu query agregasi
    $distribution = ['1' => 0, '2' => 0, '3' => 0, '4' => 0, '5' => 0];
    $totalCount   = 0;
    $totalScore   = 0;

    $stmt = $conn->prepare(
        'SELECT rating, COUNT(*) AS cnt
         FROM reviews
         WHERE product_id = ?
         GROUP BY rating'
    );
    $stmt->bind_param('i', $productId);
    $stmt->execute();
    $distRes = $stmt->get_result();
    while ($d = $distRes->fetch_assoc()) {
        $star = (int)$d['rating'];
        $cnt  = (int)$d['cnt'];
        if ($star >= 1 && $star <= 5) {
            $distribution[(string)$star] = $cnt;
            $totalCount += $cnt;
            $totalScore += ($star * $cnt);
        }
    }
    $stmt->close();

    $average = $totalCount > 0 ? round($totalScore / $totalCount, 1) : null;

    // Daftar ulasan berhalaman, terbaru di atas
    $stmt = $conn->prepare(
        'SELECT r.id, r.user_id, u.name AS user_name, r.rating, r.comment, r.created_at, r.updated_at
         FROM reviews r
         INNER JOIN users u ON u.id = r.user_id
         WHERE r.product_id = ?
         ORDER BY r.created_at DESC, r.id DESC
         LIMIT ? OFFSET ?'
    );
    $stmt->bind_param('iii', $productId, $limit, $offset);
    $stmt->execute();
    $res     = $stmt->get_result();
    $reviews = [];
    while ($row = $res->fetch_assoc()) {
        $reviews[] = mg_format_review_row($row, $currentUserId);
    }
    $stmt->close();

    // Hak ulas & ulasan milik sendiri (hanya bila login)
    $canReview = false;
    $myReview  = null;
    if ($currentUserId !== null) {
        $canReview = mg_user_can_review_product($conn, $currentUserId, $productId);

        $stmt = $conn->prepare(
            'SELECT r.id, r.user_id, u.name AS user_name, r.rating, r.comment, r.created_at, r.updated_at
             FROM reviews r
             INNER JOIN users u ON u.id = r.user_id
             WHERE r.product_id = ? AND r.user_id = ?
             LIMIT 1'
        );
        $stmt->bind_param('ii', $productId, $currentUserId);
        $stmt->execute();
        $myRow = $stmt->get_result()->fetch_assoc();
        $stmt->close();
        if ($myRow) {
            $myReview = mg_format_review_row($myRow, $currentUserId);
        }
    }
} catch (Throwable $e) {
    sendError('Gagal memuat ulasan produk', ['db' => 'query_failed'], 500);
}

http_response_code(200);
header('Content-Type: application/json');
echo json_encode([
    'status'  => true,
    'message' => 'Daftar ulasan berhasil diambil',
    'data'    => $reviews,
    'summary' => [
        'average'      => $average,
        'count'        => $totalCount,
        'distribution' => $distribution,
        'can_review'   => $canReview,
        'my_review'    => $myReview,
    ],
    'meta'    => [
        'page'        => $page,
        'limit'       => $limit,
        'total'       => $totalCount,
        'total_pages' => (int)ceil($totalCount / $limit),
    ],
], JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
exit;
