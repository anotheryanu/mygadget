<?php
// api/auth/register.php

require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';

// Ambil input JSON
$input = json_decode(file_get_contents('php://input'), true);

$name     = trim($input['name'] ?? '');
$email    = trim($input['email'] ?? '');
$password = $input['password'] ?? '';
$confirm  = $input['password_confirmation'] ?? '';

// Validasi
$errors = [];
if (strlen($name) < 2 || strlen($name) > 100) $errors['name'] = 'invalid_length';
if (!filter_var($email, FILTER_VALIDATE_EMAIL)) $errors['email'] = 'invalid_format';
if (strlen($password) < 8) $errors['password'] = 'too_short';
if ($password !== $confirm) $errors['password_confirmation'] = 'mismatch';

if (!empty($errors)) {
    sendError('Validasi gagal', $errors, 400);
}

// Cek email duplikat
$stmt = $conn->prepare('SELECT id FROM users WHERE email = ?');
$stmt->bind_param('s', $email);
$stmt->execute();
if ($stmt->get_result()->num_rows > 0) {
    sendError('Email sudah terdaftar', ['email' => 'already_exists'], 409);
}
$stmt->close();

// Hash password
$hashed = password_hash($password, PASSWORD_ARGON2ID);

// Insert user
$stmt = $conn->prepare('INSERT INTO users (name, email, password, role) VALUES (?, ?, ?, "user")');
$stmt->bind_param('sss', $name, $email, $hashed);

if (!$stmt->execute()) {
    sendError('Gagal menyimpan user', ['db' => 'insert_failed'], 500);
}

$userId = $stmt->insert_id;
$stmt->close();

sendResponse(true, 'Registrasi berhasil', [
    'id'    => $userId,
    'name'  => $name,
    'email' => $email,
    'role'  => 'user'
], 201);
