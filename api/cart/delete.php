<?php
// api/cart/delete.php - DELETE /api/cart/{id}

require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';

$payload = requireAuth();
$userId  = (int)$payload['sub'];

$cartItemId = (int)($_GET['id'] ?? 0);
if ($cartItemId <= 0) {
    sendError('ID item keranjang tidak valid', ['id' => 'invalid'], 400);
}

try {
    // Pastikan item keranjang ada dan milik user yang login
    $stmt = $conn->prepare('SELECT id FROM cart_items WHERE id = ? AND user_id = ?');
    $stmt->bind_param('ii', $cartItemId, $userId);
    $stmt->execute();
    if ($stmt->get_result()->num_rows === 0) {
        $stmt->close();
        sendError('Item keranjang tidak ditemukan', ['id' => 'not_found'], 404);
    }
    $stmt->close();

    $stmt = $conn->prepare('DELETE FROM cart_items WHERE id = ? AND user_id = ?');
    $stmt->bind_param('ii', $cartItemId, $userId);
    $stmt->execute();
    $stmt->close();
} catch (Throwable $e) {
    sendError('Gagal menghapus item dari keranjang', ['db' => 'delete_failed'], 500);
}

sendResponse(true, 'Item dihapus dari keranjang', null, 200);
