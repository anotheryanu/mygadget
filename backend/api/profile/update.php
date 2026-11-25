<?php
// api/profile/update.php - PUT /api/profile

require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';

$payload = requireAuth();
$userId = (int)$payload['sub'];

$input = json_decode(file_get_contents('php://input'), true);
if (!is_array($input) || empty($input)) {
    sendError('Tidak ada data untuk diupdate', ['body' => 'empty'], 400);
}

$sets = [];
$params = [];
$types = '';

if (array_key_exists('name', $input)) {
    $name = trim($input['name']);
    if (strlen($name) < 2 || strlen($name) > 100) {
        sendError('Validasi gagal', ['name' => 'invalid_length'], 400);
    }
    $sets[] = 'name = ?';
    $params[] = $name;
    $types .= 's';
}

if (array_key_exists('email', $input)) {
    $email = trim($input['email']);
    if (!filter_var($email, FILTER_VALIDATE_EMAIL)) {
        sendError('Validasi gagal', ['email' => 'invalid_format'], 400);
    }
    $stmt = $conn->prepare('SELECT id FROM users WHERE email = ? AND id != ?');
    $stmt->bind_param('si', $email, $userId);
    $stmt->execute();
    if ($stmt->get_result()->num_rows > 0) {
        $stmt->close();
        sendError('Email sudah digunakan', ['email' => 'already_exists'], 409);
    }
    $stmt->close();

    $sets[] = 'email = ?';
    $params[] = $email;
    $types .= 's';
}

if (empty($sets)) {
    sendError('Tidak ada field valid untuk diupdate', ['body' => 'no_valid_fields'], 400);
}

$params[] = $userId;
$types .= 'i';

$sql = 'UPDATE users SET ' . implode(', ', $sets) . ' WHERE id = ?';
$stmt = $conn->prepare($sql);
$stmt->bind_param($types, ...$params);

if (!$stmt->execute()) {
    sendError('Gagal update profil', ['db' => 'update_failed'], 500);
}
$stmt->close();

$stmt = $conn->prepare('SELECT id, name, email, role, created_at FROM users WHERE id = ?');
$stmt->bind_param('i', $userId);
$stmt->execute();
$user = $stmt->get_result()->fetch_assoc();
$stmt->close();

$user['id'] = (int)$user['id'];
sendResponse(true, 'Profil berhasil diperbarui', $user, 200);
