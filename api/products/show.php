<?php
// api/products/show.php - GET /api/products/{id}

require_once __DIR__ . '/../../config/app.php';
require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/reviews.php';

$id = (int)($_GET['id'] ?? 0);

if ($id <= 0) {
    sendError('ID produk tidak valid', ['id' => 'invalid'], 400);
}

$stmt = $conn->prepare(
    'SELECT id, name, category, brand, price, stock, weight_gram, image_url, description, specifications, created_at
     FROM products WHERE id = ?'
);
$stmt->bind_param('i', $id);
$stmt->execute();
$result = $stmt->get_result();
$product = $result->fetch_assoc();
$stmt->close();

if (!$product) {
    sendError('Produk tidak ditemukan', ['id' => 'not_found'], 404);
}

// Cast tipe & decode JSON specifications
$product['id']          = (int)$product['id'];
$product['price']       = (int)$product['price'];
$product['stock']       = (int)$product['stock'];
$product['weight_gram'] = (int)$product['weight_gram'];
$product['image_url']   = mg_resolve_image_url($product['image_url'] ?? '');
$product['specifications'] = $product['specifications']
    ? json_decode($product['specifications'], true)
    : new stdClass();

$ratingStats = mg_fetch_product_rating_stats($conn, [$id]);
$product['avg_rating']   = isset($ratingStats[$id]) ? $ratingStats[$id]['avg_rating'] : null;
$product['review_count'] = isset($ratingStats[$id]) ? $ratingStats[$id]['review_count'] : 0;

sendResponse(true, 'Detail produk berhasil diambil', $product, 200);
