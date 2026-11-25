<?php
// api/auth/login.php

require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/jwt.php';

$input = json_decode(file_get_contents('php://input'), true);

$email    = trim($input['email'] ?? '');
$password = $input['password'] ?? '';

// Validasi dasar
$errors = [];
if (!filter_var($email, FILTER_VALIDATE_EMAIL)) $errors['email'] = 'invalid_format';
if (empty($password)) $errors['password'] = 'required';

if (!empty($errors)) {
    sendError('Validasi gagal', $errors, 400);
}

// Ambil user berdasarkan email
$stmt = $conn->prepare('SELECT id, name, email, password, role FROM users WHERE email = ?');
$stmt->bind_param('s', $email);
$stmt->execute();
$result = $stmt->get_result();
$user = $result->fetch_assoc();
$stmt->close();

// Verifikasi password
if (!$user || !password_verify($password, $user['password'])) {
    sendError('Email atau password salah', ['credentials' => 'invalid'], 401);
}

// Generate token
$token = generateJWT($user['id'], $user['email'], $user['role']);

sendResponse(true, 'Login berhasil', [
    'token' => $token,
    'user'  => [
        'id'    => $user['id'],
        'name'  => $user['name'],
        'email' => $user['email'],
        'role'  => $user['role']
    ]
], 200);
