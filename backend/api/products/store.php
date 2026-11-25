<?php
// api/products/store.php - POST /api/products (admin)

require_once __DIR__ . '/../../config/app.php';
require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';

$payload = requireAuth('admin'); // 403 jika bukan admin

$input = json_decode(file_get_contents('php://input'), true);

$name        = trim($input['name'] ?? '');
$category    = trim($input['category'] ?? '');
$brand       = trim($input['brand'] ?? '');
$price       = isset($input['price']) ? (int)$input['price'] : -1;
$stock       = isset($input['stock']) ? (int)$input['stock'] : -1;
$image_url   = trim($input['image_url'] ?? '');
$description = trim($input['description'] ?? '');
$specs       = $input['specifications'] ?? null;

// Validasi
$errors = [];
$allowedCategories = ['Smartphone','Laptop','Tablet','Smartwatch','Headphone','Earbuds','Aksesoris'];

if (strlen($name) < 2 || strlen($name) > 150) $errors['name'] = 'invalid_length';
if (!in_array($category, $allowedCategories, true)) $errors['category'] = 'invalid_value';
if (strlen($brand) < 1 || strlen($brand) > 100) $errors['brand'] = 'invalid_length';
if ($price < 0) $errors['price'] = 'invalid_value';
if ($stock < 0) $errors['stock'] = 'invalid_value';
$normalizedImage = mg_normalize_image_for_storage($image_url);
if ($normalizedImage === false) {
    $errors['image_url'] = 'invalid_url';
} else {
    $image_url = $normalizedImage;
}
if (strlen($description) > 5000) $errors['description'] = 'too_long';
if ($specs !== null && !is_array($specs)) $errors['specifications'] = 'invalid_type';

if (!empty($errors)) {
    sendError('Validasi gagal', $errors, 400);
}

$specsJson = $specs !== null ? json_encode($specs, JSON_UNESCAPED_UNICODE) : null;

$stmt = $conn->prepare(
    'INSERT INTO products (name, category, brand, price, stock, image_url, description, specifications)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?)'
);
$stmt->bind_param(
    'sssiisss',
    $name, $category, $brand, $price, $stock, $image_url, $description, $specsJson
);

if (!$stmt->execute()) {
    sendError('Gagal menyimpan produk', ['db' => 'insert_failed'], 500);
}

$newId = $stmt->insert_id;
$stmt->close();

sendResponse(true, 'Produk berhasil ditambahkan', [
    'id'             => $newId,
    'name'           => $name,
    'category'       => $category,
    'brand'          => $brand,
    'price'          => $price,
    'stock'          => $stock,
    'image_url'      => mg_resolve_image_url($image_url),
    'description'    => $description,
    'specifications' => $specs ?? new stdClass(),
], 201);
