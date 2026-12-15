<?php
// api/users/update_role.php - PUT /api/users/{id}/role (admin)

require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';

$payload = requireAuth('admin');
$adminId = (int)$payload['sub'];

$targetId = (int)($_GET['id'] ?? 0);
if ($targetId <= 0) sendError('ID user tidak valid', ['id' => 'invalid'], 400);

if ($targetId === $adminId) {
    sendError('Tidak bisa mengubah role sendiri', ['id' => 'self_forbidden'], 403);
}

$input = json_decode(file_get_contents('php://input'), true);
$newRole = $input['role'] ?? '';

if (!in_array($newRole, ['user', 'admin'], true)) {
    sendError('Role tidak valid', ['role' => 'invalid'], 400);
}

$stmt = $conn->prepare('SELECT id FROM users WHERE id = ?');
$stmt->bind_param('i', $targetId);
$stmt->execute();
if ($stmt->get_result()->num_rows === 0) {
    $stmt->close();
    sendError('User tidak ditemukan', ['id' => 'not_found'], 404);
}
$stmt->close();

$stmt = $conn->prepare('UPDATE users SET role = ? WHERE id = ?');
$stmt->bind_param('si', $newRole, $targetId);
$stmt->execute();
$stmt->close();

sendResponse(true, 'Role berhasil diperbarui', [
    'id'   => $targetId,
    'role' => $newRole,
], 200);
