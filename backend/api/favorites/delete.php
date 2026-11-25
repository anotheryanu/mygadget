<?php
// api/favorites/delete.php - DELETE /api/favorites/{id}

require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';

$payload = requireAuth();
$userId = (int)$payload['sub'];

$favId = (int)($_GET['id'] ?? 0);
if ($favId <= 0) {
    sendError('ID favorit tidak valid', ['id' => 'invalid'], 400);
}

// Pastikan favorit milik user ini
$stmt = $conn->prepare('SELECT id FROM favorites WHERE id = ? AND user_id = ?');
$stmt->bind_param('ii', $favId, $userId);
$stmt->execute();
if ($stmt->get_result()->num_rows === 0) {
    $stmt->close();
    sendError('Favorit tidak ditemukan', ['id' => 'not_found'], 404);
}
$stmt->close();

// Hapus
$stmt = $conn->prepare('DELETE FROM favorites WHERE id = ? AND user_id = ?');
$stmt->bind_param('ii', $favId, $userId);
$stmt->execute();
$stmt->close();

sendResponse(true, 'Produk dihapus dari favorit', null, 200);
