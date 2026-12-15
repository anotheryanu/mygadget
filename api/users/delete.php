<?php
// api/users/delete.php - DELETE /api/users/{id} (admin)

require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';

$payload = requireAuth('admin');
$adminId = (int)$payload['sub'];

$targetId = (int)($_GET['id'] ?? 0);
if ($targetId <= 0) sendError('ID user tidak valid', ['id' => 'invalid'], 400);

if ($targetId === $adminId) {
    sendError('Tidak bisa menghapus akun sendiri', ['id' => 'self_forbidden'], 403);
}

$stmt = $conn->prepare('DELETE FROM users WHERE id = ?');
$stmt->bind_param('i', $targetId);
$stmt->execute();

if ($stmt->affected_rows === 0) {
    $stmt->close();
    sendError('User tidak ditemukan', ['id' => 'not_found'], 404);
}
$stmt->close();

sendResponse(true, 'Pengguna berhasil dihapus', null, 200);
