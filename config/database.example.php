<?php
// config/database.example.php - Contoh konfigurasi koneksi database MySQL
// Salin menjadi config/database.php dan isi kredensial sesuai lingkungan server Anda.

$host = getenv('MYGADGET_DB_HOST') ?: '127.0.0.1';
$db   = getenv('MYGADGET_DB_NAME') ?: 'mygadget_db';
$user = getenv('MYGADGET_DB_USER') ?: 'ISI_USERNAME_DB';
$pass = getenv('MYGADGET_DB_PASS') ?: 'ISI_PASSWORD_DB';

$conn = new mysqli($host, $user, $pass, $db);
if ($conn->connect_error) {
    http_response_code(500);
    header('Content-Type: application/json');
    echo json_encode(['status' => false, 'message' => 'Koneksi database gagal']);
    exit;
}
$conn->set_charset('utf8mb4');
