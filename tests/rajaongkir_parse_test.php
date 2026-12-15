<?php
// tests/rajaongkir_parse_test.php - Uji OFFLINE fungsi parser murni RajaOngkir.
// Tidak memakai jaringan, tidak memakai API key, tidak menyentuh database.
// Dijalankan oleh tests/rajaongkir_check.sh (dan aman dijalankan langsung).

require_once '/var/www/html/mygadget-api/config/rajaongkir_helper.php';

$pass = 0;
$fail = 0;

function ok($label) {
    global $pass;
    $pass++;
    echo "[LULUS] $label\n";
}

function bad($label, $detail) {
    global $fail;
    $fail++;
    echo "[GAGAL] $label ($detail)\n";
}

function expect($label, $cond, $detail = '') {
    if ($cond) {
        ok($label);
    } else {
        bad($label, $detail);
    }
}

// ---------------------------------------------------------------------------
// 1. Parser pencarian tujuan
// ---------------------------------------------------------------------------
$destSuccess = json_encode([
    'meta' => ['message' => 'Success Get Domestic Destinations', 'code' => 200, 'status' => 'success'],
    'data' => [
        [
            'id' => 1391,
            'label' => 'KOTABUMI, KOTABUMI, LAMPUNG UTARA, LAMPUNG, 34511',
            'province_name' => 'LAMPUNG',
            'city_name' => 'LAMPUNG UTARA',
            'district_name' => 'KOTABUMI',
            'subdistrict_name' => 'KOTABUMI',
            'zip_code' => '34511',
        ],
        [
            'id' => 1376,
            'label' => 'KEBAYORAN BARU, JAKARTA SELATAN, DKI JAKARTA, 12150',
            'province_name' => 'DKI JAKARTA',
            'city_name' => 'JAKARTA SELATAN',
            'district_name' => 'KEBAYORAN BARU',
            'subdistrict_name' => '',
            'zip_code' => '12150',
        ],
    ],
]);

$r = mg_ro_parse_destination_response($destSuccess);
expect('dest sukses: ok=true', $r['ok'] === true, json_encode($r));
expect('dest sukses: 2 hasil', is_array($r['data']) && count($r['data']) === 2, json_encode($r['data']));
expect('dest sukses: id pertama 1391', ($r['data'][0]['id'] ?? null) === 1391, json_encode($r['data'][0] ?? null));
expect('dest sukses: label pertama dipertahankan', strpos($r['data'][0]['label'] ?? '', 'KOTABUMI') !== false, $r['data'][0]['label'] ?? '');

// Label fallback bila field "label" tidak ada (gabungan nama wilayah)
$destNoLabel = json_encode([
    'meta' => ['message' => 'ok', 'code' => 200, 'status' => 'success'],
    'data' => [[
        'id' => 500,
        'subdistrict_name' => 'CIMAHI',
        'district_name' => 'CIMAHI TENGAH',
        'city_name' => 'CIMAHI',
        'province_name' => 'JAWA BARAT',
        'zip_code' => '40511',
    ]],
]);
$r = mg_ro_parse_destination_response($destNoLabel);
expect('dest tanpa label: fallback gabungan wilayah', $r['ok'] && ($r['data'][0]['label'] ?? '') === 'CIMAHI, CIMAHI TENGAH, CIMAHI, JAWA BARAT, 40511', json_encode($r['data'][0] ?? null));

// meta.code bukan 200
$destMeta404 = json_encode(['meta' => ['message' => 'Domestic Destinations Data not found', 'code' => 404, 'status' => 'error'], 'data' => null]);
$r = mg_ro_parse_destination_response($destMeta404);
expect('dest meta.code 404: ok=false', $r['ok'] === false && $r['data'] === [], json_encode($r));

// JSON rusak
$r = mg_ro_parse_destination_response('{ini bukan json');
expect('dest JSON rusak: ok=false invalid_json', $r['ok'] === false && $r['error'] === 'invalid_json', json_encode($r));

// Data kosong (array kosong) -> ok dengan list kosong
$destEmpty = json_encode(['meta' => ['message' => 'ok', 'code' => 200, 'status' => 'success'], 'data' => []]);
$r = mg_ro_parse_destination_response($destEmpty);
expect('dest data kosong: ok=true, list kosong', $r['ok'] === true && $r['data'] === [], json_encode($r));

// Baris tanpa id valid dibuang
$destBadRow = json_encode([
    'meta' => ['message' => 'ok', 'code' => 200, 'status' => 'success'],
    'data' => [['id' => 0, 'label' => 'x'], ['id' => 'abc', 'label' => 'y'], ['id' => 7, 'label' => 'Valid']],
]);
$r = mg_ro_parse_destination_response($destBadRow);
expect('dest baris id tidak valid dibuang', $r['ok'] && count($r['data']) === 1 && $r['data'][0]['id'] === 7, json_encode($r['data']));

// ---------------------------------------------------------------------------
// 2. Parser hitung ongkir
// ---------------------------------------------------------------------------
$costSuccess = json_encode([
    'meta' => ['message' => 'Success Calculate Domestic Shipping cost', 'code' => 200, 'status' => 'success'],
    'data' => [
        ['name' => 'JNE', 'code' => 'jne', 'service' => 'REG', 'description' => 'Reguler', 'cost' => 18000, 'etd' => '2-3 day'],
        ['name' => 'JNE', 'code' => 'jne', 'service' => 'OKE', 'description' => 'Ongkos Kirim Ekonomis', 'cost' => 15000, 'etd' => '3-4 day'],
        ['name' => 'SiCepat', 'code' => 'sicepat', 'service' => 'REG', 'description' => 'Reguler', 'cost' => 14000, 'etd' => '2-4 day'],
    ],
]);

$r = mg_ro_parse_cost_response($costSuccess);
expect('cost sukses: ok=true', $r['ok'] === true, json_encode($r));
expect('cost sukses: 3 layanan', count($r['data']) === 3, json_encode($r['data']));
expect('cost sukses: urut termurah (sicepat 14000 dulu)', ($r['data'][0]['code'] ?? '') === 'sicepat:REG' && ($r['data'][0]['cost'] ?? 0) === 14000, json_encode($r['data'][0] ?? null));
$jneReg = null;
foreach ($r['data'] as $o) {
    if ($o['code'] === 'jne:REG') { $jneReg = $o; }
}
expect('cost sukses: jne:REG name="JNE REG"', $jneReg !== null && $jneReg['name'] === 'JNE REG', json_encode($jneReg));
expect('cost sukses: jne:REG service="REG"', $jneReg !== null && $jneReg['service'] === 'REG', json_encode($jneReg));
expect('cost sukses: jne:REG etd dipertahankan', $jneReg !== null && $jneReg['etd'] === '2-3 day', json_encode($jneReg));

// meta.code bukan 200
$costMeta400 = json_encode(['meta' => ['message' => 'Missing Params', 'code' => 400, 'status' => 'error'], 'data' => null]);
$r = mg_ro_parse_cost_response($costMeta400);
expect('cost meta.code 400: ok=false', $r['ok'] === false && $r['data'] === [], json_encode($r));

// JSON rusak
$r = mg_ro_parse_cost_response('not-json');
expect('cost JSON rusak: ok=false invalid_json', $r['ok'] === false && $r['error'] === 'invalid_json', json_encode($r));

// Data kosong -> ok=false no_services
$costEmpty = json_encode(['meta' => ['message' => 'ok', 'code' => 200, 'status' => 'success'], 'data' => []]);
$r = mg_ro_parse_cost_response($costEmpty);
expect('cost data kosong: ok=false no_services', $r['ok'] === false && $r['error'] === 'no_services', json_encode($r));

// Duplikat layanan dibuang, cost string numerik diterima
$costDup = json_encode([
    'meta' => ['message' => 'ok', 'code' => 200, 'status' => 'success'],
    'data' => [
        ['code' => 'jnt', 'service' => 'EZ', 'cost' => '9000', 'etd' => '2-3'],
        ['code' => 'jnt', 'service' => 'ez', 'cost' => 9500, 'etd' => '2-3'],
    ],
]);
$r = mg_ro_parse_cost_response($costDup);
expect('cost duplikat dibuang & cost string diterima', $r['ok'] && count($r['data']) === 1 && $r['data'][0]['cost'] === 9000, json_encode($r['data']));

// ---------------------------------------------------------------------------
// 3. Fungsi pendukung
// ---------------------------------------------------------------------------
$opts = [
    ['code' => 'jne:REG', 'cost' => 18000],
    ['code' => 'sicepat:REG', 'cost' => 14000],
];
expect('find_option cocok case-insensitive', (mg_ro_find_option($opts, 'JNE:reg')['cost'] ?? null) === 18000, 'gagal');
expect('find_option tidak ditemukan -> null', mg_ro_find_option($opts, 'jne:YES') === null, 'gagal');
expect('normalize_search: trim + spasi tunggal + huruf kecil', mg_ro_normalize_search('  Jakarta   Selatan ') === 'jakarta selatan', mg_ro_normalize_search('  Jakarta   Selatan '));
expect('sanitize_service valid', mg_ro_sanitize_service('REG') === 'REG', mg_ro_sanitize_service('REG'));

echo "\n==============================================================================\n";
echo " Ringkasan Parser RajaOngkir (offline): LULUS=$pass | GAGAL=$fail\n";
echo "==============================================================================\n";

exit($fail > 0 ? 1 : 0);
