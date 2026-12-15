<?php
// api/products/index.php - GET /api/products

require_once __DIR__ . '/../../config/app.php';
require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/reviews.php';

// Pagination
$page  = max(1, (int)($_GET['page'] ?? 1));
$limit = min(100, max(1, (int)($_GET['limit'] ?? 20)));
$offset = ($page - 1) * $limit;

// Filter
$search   = trim($_GET['search'] ?? '');
$category = trim($_GET['category'] ?? '');
$brand    = trim($_GET['brand'] ?? '');
$inStock  = isset($_GET['in_stock']) && $_GET['in_stock'] === 'true';

// Sort
$sortMap = [
    'newest'     => 'created_at DESC',
    'price_asc'  => 'price ASC',
    'price_desc' => 'price DESC',
];
$sortKey = $_GET['sort'] ?? 'newest';
$orderBy = $sortMap[$sortKey] ?? $sortMap['newest'];

// Bangun WHERE dinamis
$where = [];
$params = [];
$types  = '';

if ($search !== '') {
    $where[] = '(name LIKE ? OR brand LIKE ?)';
    $like = '%' . $search . '%';
    $params[] = $like;
    $params[] = $like;
    $types .= 'ss';
}

if ($category !== '') {
    $where[] = 'category = ?';
    $params[] = $category;
    $types .= 's';
}

if ($brand !== '') {
    $where[] = 'brand = ?';
    $params[] = $brand;
    $types .= 's';
}

if ($inStock) {
    $where[] = 'stock > 0';
}

$whereSql = $where ? 'WHERE ' . implode(' AND ', $where) : '';

// Hitung total
$countSql = "SELECT COUNT(*) AS total FROM products $whereSql";
$stmt = $conn->prepare($countSql);
if ($params) $stmt->bind_param($types, ...$params);
$stmt->execute();
$total = (int)$stmt->get_result()->fetch_assoc()['total'];
$stmt->close();

// Ambil data
$sql = "SELECT id, name, category, brand, price, stock, weight_gram, image_url, description, created_at
        FROM products
        $whereSql
        ORDER BY $orderBy
        LIMIT ? OFFSET ?";

$params[] = $limit;
$params[] = $offset;
$types .= 'ii';

$stmt = $conn->prepare($sql);
$stmt->bind_param($types, ...$params);
$stmt->execute();
$result = $stmt->get_result();

$products   = [];
$productIds = [];
while ($row = $result->fetch_assoc()) {
    $pid                = (int)$row['id'];
    $productIds[]       = $pid;
    $row['id']          = $pid;
    $row['price']       = (int)$row['price'];
    $row['stock']       = (int)$row['stock'];
    $row['weight_gram'] = (int)$row['weight_gram'];
    $row['image_url']   = mg_resolve_image_url($row['image_url'] ?? '');
    $row['avg_rating']   = null;
    $row['review_count'] = 0;
    $products[] = $row;
}
$stmt->close();

// Ambil rata-rata rating & jumlah ulasan halaman ini dalam satu query agregasi (tanpa N+1)
if (!empty($productIds)) {
    $ratingStats = mg_fetch_product_rating_stats($conn, $productIds);
    foreach ($products as &$prod) {
        $pid = $prod['id'];
        if (isset($ratingStats[$pid])) {
            $prod['avg_rating']   = $ratingStats[$pid]['avg_rating'];
            $prod['review_count'] = $ratingStats[$pid]['review_count'];
        }
    }
    unset($prod);
}

// Respons
http_response_code(200);
header('Content-Type: application/json');
echo json_encode([
    'status'  => true,
    'message' => 'Produk berhasil diambil',
    'data'    => $products,
    'meta'    => [
        'page'        => $page,
        'limit'       => $limit,
        'total'       => $total,
        'total_pages' => (int)ceil($total / $limit),
    ],
], JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
exit;

