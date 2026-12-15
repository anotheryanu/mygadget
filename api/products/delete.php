<?php
// api/products/delete.php - DELETE /api/products/{id} (admin)

require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';

$payload = requireAuth('admin');

$id = (int)($_GET['id'] ?? 0);
if ($id <= 0) sendError('ID produk tidak valid', ['id' => 'invalid'], 400);

$stmt = $conn->prepare('DELETE FROM products WHERE id = ?');
$stmt->bind_param('i', $id);

if (!$stmt->execute()) {
    sendError('Gagal menghapus produk', ['db' => 'delete_failed'], 500);
}

if ($stmt->affected_rows === 0) {
    sendError('Produk tidak ditemukan', ['id' => 'not_found'], 404);
}

$stmt->close();
sendResponse(true, 'Produk berhasil dihapus', null, 200);
