<?php
// api/favorites/index.php - GET /api/favorites

require_once __DIR__ . '/../../config/app.php';
require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';
require_once __DIR__ . '/../../config/reviews.php';

$payload = requireAuth();
$userId = (int)$payload['sub'];

// Pagination
$page  = max(1, (int)($_GET['page'] ?? 1));
$limit = min(100, max(1, (int)($_GET['limit'] ?? 20)));
$offset = ($page - 1) * $limit;

// Hitung total
$stmt = $conn->prepare('SELECT COUNT(*) AS total FROM favorites WHERE user_id = ?');
$stmt->bind_param('i', $userId);
$stmt->execute();
$total = (int)$stmt->get_result()->fetch_assoc()['total'];
$stmt->close();

// Ambil data favorit + join produk
$stmt = $conn->prepare(
    'SELECT f.id, f.product_id, f.created_at AS favorited_at,
            p.name, p.category, p.brand, p.price, p.stock, p.image_url, p.description
     FROM favorites f
     JOIN products p ON p.id = f.product_id
     WHERE f.user_id = ?
     ORDER BY f.created_at DESC
     LIMIT ? OFFSET ?'
);
$stmt->bind_param('iii', $userId, $limit, $offset);
$stmt->execute();
$result = $stmt->get_result();

$favorites  = [];
$productIds = [];
while ($row = $result->fetch_assoc()) {
    $row['id']         = (int)$row['id'];
    $row['product_id'] = (int)$row['product_id'];
    $row['price']      = (int)$row['price'];
    $row['stock']      = (int)$row['stock'];
    $productIds[]      = $row['product_id'];

    // Susun ulang sesuai format Addendum B.5.1
    $favorites[] = [
        'id'         => $row['id'],
        'product_id' => $row['product_id'],
        'product'    => [
            'id'           => $row['product_id'],
            'name'         => $row['name'],
            'category'     => $row['category'],
            'brand'        => $row['brand'],
            'price'        => $row['price'],
            'stock'        => $row['stock'],
            'image_url'    => mg_resolve_image_url($row['image_url'] ?? ''),
            'description'  => $row['description'],
            'avg_rating'   => null,
            'review_count' => 0,
        ],
        'created_at' => $row['favorited_at'],
    ];
}
$stmt->close();

if (!empty($productIds)) {
    $ratingStats = mg_fetch_product_rating_stats($conn, $productIds);
    foreach ($favorites as &$fav) {
        $pid = $fav['product_id'];
        if (isset($ratingStats[$pid])) {
            $fav['product']['avg_rating']   = $ratingStats[$pid]['avg_rating'];
            $fav['product']['review_count'] = $ratingStats[$pid]['review_count'];
        }
    }
    unset($fav);
}

http_response_code(200);
header('Content-Type: application/json');
echo json_encode([
    'status'  => true,
    'message' => 'Daftar favorit berhasil diambil',
    'data'    => $favorites,
    'meta'    => [
        'page'        => $page,
        'limit'       => $limit,
        'total'       => $total,
        'total_pages' => (int)ceil($total / $limit),
    ],
], JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
exit;

