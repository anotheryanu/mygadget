<?php
// api/shipping/destinations.php - GET /api/shipping/destinations?search=... (Endpoint No. 43)
// Mencari ID tujuan pengiriman RajaOngkir (min. 3 karakter, maks. 10 hasil, cache 24 jam).
// Bila RajaOngkir tidak aktif / gagal: 503 dengan data kosong (aplikasi memakai simulasi).

require_once __DIR__ . '/../../config/app.php';
require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';
require_once __DIR__ . '/../../config/rajaongkir_helper.php';

$payload = requireAuth();

$search = isset($_GET['search']) && is_string($_GET['search']) ? trim($_GET['search']) : '';
$norm   = mg_ro_normalize_search($search);
if (mb_strlen($norm, 'UTF-8') < MG_RO_DEST_MIN_CHARS) {
    sendError(
        'Kata kunci pencarian minimal ' . MG_RO_DEST_MIN_CHARS . ' karakter',
        ['search' => 'too_short'],
        400
    );
}

$result = mg_ro_search_destinations($conn, $norm);
if (!$result['ok']) {
    sendError(
        'Pencarian tujuan RajaOngkir tidak tersedia saat ini',
        ['rajaongkir' => $result['error'], 'data' => []],
        503
    );
}

sendResponse(true, 'Tujuan pengiriman berhasil diambil', $result['data'], 200);
