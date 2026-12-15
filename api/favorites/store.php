<?php
// api/favorites/store.php - POST /api/favorites

require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';

$payload = requireAuth();
$userId = (int)$payload['sub'];

$input = json_decode(file_get_contents('php://input'), true);
$productId = isset($input['product_id']) ? (int)$input['product_id'] : 0;

if ($productId <= 0) {
    sendError('product_id tidak valid', ['product_id' => 'invalid'], 400);
}

// Cek produk ada
$stmt = $conn->prepare('SELECT id FROM products WHERE id = ?');
$stmt->bind_param('i', $productId);
$stmt->execute();
if ($stmt->get_result()->num_rows === 0) {
    $stmt->close();
    sendError('Produk tidak ditemukan', ['product_id' => 'not_found'], 404);
}
$stmt->close();

// Cek sudah ada di favorit?
$stmt = $conn->prepare('SELECT id FROM favorites WHERE user_id = ? AND product_id = ?');
$stmt->bind_param('ii', $userId, $productId);
$stmt->execute();
if ($stmt->get_result()->num_rows > 0) {
    $stmt->close();
    sendError('Produk sudah ada di favorit', ['product_id' => 'already_exists'], 409);
}
$stmt->close();

// Insert
$stmt = $conn->prepare('INSERT INTO favorites (user_id, product_id) VALUES (?, ?)');
$stmt->bind_param('ii', $userId, $productId);

if (!$stmt->execute()) {
    sendError('Gagal menambahkan favorit', ['db' => 'insert_failed'], 500);
}

$favId = $stmt->insert_id;
$stmt->close();

sendResponse(true, 'Produk ditambahkan ke favorit', [
    'id'         => $favId,
    'product_id' => $productId,
], 201);
