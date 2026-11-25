<?php
// config/auth.php
require_once __DIR__ . '/jwt.php';
require_once __DIR__ . '/response.php';

function getBearerToken() {
    $authHeader = null;

    if (function_exists('getallheaders')) {
        $headers = getallheaders();
        if (is_array($headers)) {
            foreach ($headers as $key => $value) {
                if (strcasecmp($key, 'Authorization') === 0) {
                    $authHeader = $value;
                    break;
                }
            }
        }
    }

    if ($authHeader === null) {
        if (!empty($_SERVER['HTTP_AUTHORIZATION'])) {
            $authHeader = $_SERVER['HTTP_AUTHORIZATION'];
        } elseif (!empty($_SERVER['REDIRECT_HTTP_AUTHORIZATION'])) {
            $authHeader = $_SERVER['REDIRECT_HTTP_AUTHORIZATION'];
        }
    }

    if ($authHeader !== null && preg_match('/^\s*Bearer\s+(\S+)\s*$/i', $authHeader, $matches)) {
        return $matches[1];
    }

    return null;
}

function requireAuth($requiredRole = null) {
    $token = getBearerToken();
    if (!$token) {
        sendError('Token tidak ditemukan', ['auth' => 'missing_token'], 401);
    }

    $payload = verifyJWT($token);
    if (!$payload || empty($payload['sub'])) {
        sendError('Token tidak valid atau expired', ['auth' => 'invalid_token'], 401);
    }

    // Validasi ulang keberadaan user & role aktual di database agar token lama dari user
    // yang sudah dihapus atau dicabut rolenya tidak tetap berlaku sampai expired.
    // Catatan: tabel users saat ini belum memiliki kolom status/is_active.
    global $conn;
    if (!isset($conn) || !($conn instanceof mysqli)) {
        require_once __DIR__ . '/database.php';
    }

    $userId = (int)$payload['sub'];
    $stmt = $conn->prepare('SELECT id, role FROM users WHERE id = ? LIMIT 1');
    if (!$stmt) {
        sendError('Gagal memverifikasi sesi pengguna', ['auth' => 'db_error'], 500);
    }
    $stmt->bind_param('i', $userId);
    $stmt->execute();
    $user = $stmt->get_result()->fetch_assoc();
    $stmt->close();

    if (!$user) {
        sendError('Akun tidak ditemukan atau sesi tidak valid', ['auth' => 'user_not_found'], 401);
    }

    $payload['role'] = $user['role'];

    if ($requiredRole && $user['role'] !== $requiredRole) {
        sendError('Akses ditolak', ['auth' => 'forbidden'], 403);
    }

    return $payload;
}
