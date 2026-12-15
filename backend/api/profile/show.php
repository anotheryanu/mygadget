<?php
// api/profile/show.php

require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';

$payload = requireAuth(); // 401 jika token tidak valid

$stmt = $conn->prepare('SELECT id, name, email, role, created_at FROM users WHERE id = ?');
$stmt->bind_param('i', $payload['sub']);
$stmt->execute();
$result = $stmt->get_result();
$user = $result->fetch_assoc();
$stmt->close();

if (!$user) {
    sendError('User tidak ditemukan', ['id' => 'not_found'], 404);
}

sendResponse(true, 'Profil berhasil diambil', $user, 200);
