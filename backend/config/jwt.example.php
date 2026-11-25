<?php
// config/jwt.example.php - Contoh konfigurasi JWT (tanpa secret asli)
// Salin menjadi config/jwt.php dan ganti JWT_SECRET dengan string acak minimal 32 karakter.

define('JWT_SECRET', getenv('MYGADGET_JWT_SECRET') ?: 'GANTI_DENGAN_SECRET_ACAK_MINIMAL_32_KARAKTER');
define('JWT_ISSUER', 'mygadget-api');
define('JWT_EXPIRY', 86400);

function base64UrlEncode($data) {
    return rtrim(strtr(base64_encode($data), '+/', '-_'), '=');
}

function base64UrlDecode($data) {
    return base64_decode(strtr($data, '-_', '+/'));
}

function generateJWT($payload) {
    $header = base64UrlEncode(json_encode(['alg' => 'HS256', 'typ' => 'JWT']));
    $payload['iss'] = JWT_ISSUER;
    $payload['iat'] = time();
    $payload['exp'] = time() + JWT_EXPIRY;
    $body = base64UrlEncode(json_encode($payload));
    $signature = base64UrlEncode(hash_hmac('sha256', "$header.$body", JWT_SECRET, true));
    return "$header.$body.$signature";
}

function verifyJWT($token) {
    $parts = explode('.', (string)$token);
    if (count($parts) !== 3) return false;
    [$header, $body, $signature] = $parts;
    $expected = base64UrlEncode(hash_hmac('sha256', "$header.$body", JWT_SECRET, true));
    if (!hash_equals($expected, $signature)) return false;
    $data = json_decode(base64UrlDecode($body), true);
    if (!is_array($data) || empty($data['exp']) || $data['exp'] < time()) return false;
    return $data;
}
