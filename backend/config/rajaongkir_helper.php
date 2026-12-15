<?php
// config/rajaongkir_helper.php - Helper integrasi ongkir asli RajaOngkir (Komerce) + cache pencarian tujuan.
//
// Prinsip:
// - Mode hibrida: bila RajaOngkir tidak aktif / key kosong / API gagal, pemanggil memakai tarif simulasi.
// - Semua kegagalan menghasilkan hasil terkendali ['ok' => false, ...], BUKAN exception ke klien.
// - API key hanya dibaca dari config/rajaongkir.php (tidak masuk Git) dan TIDAK pernah dicatat/dikembalikan.
// - Fungsi parser murni (tanpa jaringan) agar dapat diuji offline.

if (!defined('MG_RO_DEST_MIN_CHARS')) {
    define('MG_RO_DEST_MIN_CHARS', 3);
}
if (!defined('MG_RO_DEST_MAX_RESULTS')) {
    define('MG_RO_DEST_MAX_RESULTS', 10);
}
if (!defined('MG_RO_DEST_CACHE_TTL')) {
    define('MG_RO_DEST_CACHE_TTL', 86400); // 24 jam
}

if (!function_exists('mg_ro_load_config')) {
    /**
     * Memuat konfigurasi RajaOngkir dengan aman.
     * Mengembalikan array konfigurasi aktif atau null bila tidak aktif / belum dikonfigurasi (mode simulasi).
     */
    function mg_ro_load_config() {
        $path = __DIR__ . '/rajaongkir.php';
        if (!is_file($path) || !is_readable($path)) {
            return null;
        }
        try {
            $cfg = require $path;
        } catch (Throwable $e) {
            return null;
        }
        if (!is_array($cfg) || empty($cfg['enabled'])) {
            return null;
        }

        $apiKey = trim((string)($cfg['api_key'] ?? ''));
        if ($apiKey === '' || stripos($apiKey, 'ISI_') === 0 || stripos($apiKey, 'YOUR_') === 0) {
            return null;
        }

        $baseUrl = trim((string)($cfg['base_url'] ?? 'https://rajaongkir.komerce.id/api/v1/'));
        if ($baseUrl === '' || stripos($baseUrl, 'https://') !== 0) {
            return null; // wajib HTTPS agar key tidak terkirim polos
        }
        $baseUrl = rtrim($baseUrl, '/') . '/';

        $origin = (int)($cfg['origin_destination_id'] ?? 0);
        if ($origin <= 0) {
            return null;
        }

        $couriers = [];
        foreach ((array)($cfg['couriers'] ?? ['jne', 'sicepat', 'jnt']) as $c) {
            $c = strtolower(trim((string)$c));
            if (preg_match('/^[a-z0-9_]{2,20}$/', $c)) {
                $couriers[$c] = $c;
            }
        }
        if (empty($couriers)) {
            $couriers = ['jne' => 'jne', 'sicepat' => 'sicepat', 'jnt' => 'jnt'];
        }

        return [
            'api_key'                 => $apiKey,
            'base_url'                => $baseUrl,
            'origin_destination_id'   => $origin,
            'origin_label'            => (string)($cfg['origin_label'] ?? ''),
            'couriers'                => array_values($couriers),
            'timeout_seconds'         => max(1, (int)($cfg['timeout_seconds'] ?? 6)),
            'connect_timeout_seconds' => max(1, (int)($cfg['connect_timeout_seconds'] ?? 3)),
        ];
    }
}

if (!function_exists('mg_ro_is_active')) {
    function mg_ro_is_active() {
        return mg_ro_load_config() !== null;
    }
}

if (!function_exists('mg_ro_http_request')) {
    /**
     * Permintaan HTTP ke RajaOngkir (cURL, verifikasi SSL aktif, header "key").
     * Mengembalikan ['ok' => bool, 'http_code' => int, 'body' => string|null, 'error' => string|null].
     * Key TIDAK pernah dicatat ke log.
     */
    function mg_ro_http_request($method, $path, array $cfg, array $query = [], array $form = []) {
        if (!function_exists('curl_init')) {
            return ['ok' => false, 'http_code' => 0, 'body' => null, 'error' => 'curl_missing'];
        }

        $url = $cfg['base_url'] . ltrim($path, '/');
        if (!empty($query)) {
            $url .= '?' . http_build_query($query);
        }

        $ch = curl_init($url);
        if ($ch === false) {
            return ['ok' => false, 'http_code' => 0, 'body' => null, 'error' => 'curl_init_failed'];
        }

        $methodUpper = strtoupper($method);
        $opts = [
            CURLOPT_RETURNTRANSFER => true,
            CURLOPT_CUSTOMREQUEST  => $methodUpper,
            CURLOPT_HTTPHEADER     => [
                'key: ' . $cfg['api_key'],
                'Accept: application/json',
            ],
            CURLOPT_TIMEOUT        => (int)$cfg['timeout_seconds'],
            CURLOPT_CONNECTTIMEOUT => (int)$cfg['connect_timeout_seconds'],
            CURLOPT_SSL_VERIFYPEER => true,
            CURLOPT_SSL_VERIFYHOST => 2,
            CURLOPT_FOLLOWLOCATION => false,
        ];
        if ($methodUpper === 'POST') {
            // application/x-www-form-urlencoded
            $opts[CURLOPT_POSTFIELDS] = http_build_query($form);
        }
        curl_setopt_array($ch, $opts);

        $raw      = curl_exec($ch);
        $errno    = curl_errno($ch);
        $httpCode = (int)curl_getinfo($ch, CURLINFO_HTTP_CODE);
        curl_close($ch);

        $safePath = '/' . ltrim($path, '/');
        if ($raw === false || $errno !== 0) {
            error_log("MyGadget RajaOngkir network error [{$methodUpper} {$safePath}] errno={$errno}");
            return ['ok' => false, 'http_code' => 0, 'body' => null, 'error' => 'network'];
        }
        if ($httpCode !== 200) {
            error_log("MyGadget RajaOngkir http={$httpCode} [{$methodUpper} {$safePath}]");
            return ['ok' => false, 'http_code' => $httpCode, 'body' => (string)$raw, 'error' => 'http_' . $httpCode];
        }
        return ['ok' => true, 'http_code' => $httpCode, 'body' => (string)$raw, 'error' => null];
    }
}

if (!function_exists('mg_ro_decode_envelope')) {
    /**
     * Mengurai amplop respons {meta:{message,code,status}, data:...}.
     * Mengembalikan ['ok' => bool, 'data' => mixed, 'error' => string|null].
     */
    function mg_ro_decode_envelope($jsonString) {
        if (!is_string($jsonString) || trim($jsonString) === '') {
            return ['ok' => false, 'data' => null, 'error' => 'empty_response'];
        }
        $decoded = json_decode($jsonString, true);
        if (json_last_error() !== JSON_ERROR_NONE || !is_array($decoded)) {
            return ['ok' => false, 'data' => null, 'error' => 'invalid_json'];
        }
        $metaCode = $decoded['meta']['code'] ?? null;
        if (!is_numeric($metaCode) || (int)$metaCode !== 200) {
            return ['ok' => false, 'data' => null, 'error' => 'meta_code_' . (is_scalar($metaCode) ? (string)$metaCode : 'missing')];
        }
        if (!array_key_exists('data', $decoded) || !is_array($decoded['data'])) {
            return ['ok' => false, 'data' => null, 'error' => 'data_missing'];
        }
        return ['ok' => true, 'data' => $decoded['data'], 'error' => null];
    }
}

if (!function_exists('mg_ro_parse_destination_response')) {
    /**
     * Parser MURNI respons pencarian tujuan (GET destination/domestic-destination).
     * Tiap baris: id (int > 0) dan label (pakai "label" bila ada; bila tidak, gabungan nama wilayah).
     * Maksimal MG_RO_DEST_MAX_RESULTS hasil. Data kosong = ok dengan list kosong.
     * Mengembalikan ['ok' => bool, 'data' => [['id' => int, 'label' => string], ...], 'error' => string|null].
     */
    function mg_ro_parse_destination_response($jsonString) {
        $env = mg_ro_decode_envelope($jsonString);
        if (!$env['ok']) {
            return ['ok' => false, 'data' => [], 'error' => $env['error']];
        }

        $out = [];
        foreach ($env['data'] as $row) {
            if (!is_array($row)) {
                continue;
            }
            $id = $row['id'] ?? null;
            if (!(is_int($id) || (is_string($id) && ctype_digit($id)))) {
                continue;
            }
            $id = (int)$id;
            if ($id <= 0) {
                continue;
            }

            $label = isset($row['label']) && is_string($row['label']) ? trim($row['label']) : '';
            if ($label === '') {
                $parts = [];
                foreach (['subdistrict_name', 'district_name', 'city_name', 'province_name', 'zip_code'] as $k) {
                    if (isset($row[$k]) && is_scalar($row[$k]) && trim((string)$row[$k]) !== '') {
                        $parts[] = trim((string)$row[$k]);
                    }
                }
                $label = implode(', ', $parts);
            }
            if ($label === '') {
                continue;
            }
            if (mb_strlen($label, 'UTF-8') > 255) {
                $label = mb_substr($label, 0, 255, 'UTF-8');
            }

            $out[] = ['id' => $id, 'label' => $label];
            if (count($out) >= MG_RO_DEST_MAX_RESULTS) {
                break;
            }
        }
        return ['ok' => true, 'data' => $out, 'error' => null];
    }
}

if (!function_exists('mg_ro_sanitize_service')) {
    /**
     * Menormalkan kode layanan agar aman dipakai sebagai bagian courier_code "<kurir>:<service>".
     * Mengembalikan string (maks. 20 karakter) atau '' bila tidak valid.
     */
    function mg_ro_sanitize_service($service) {
        if (!is_scalar($service)) {
            return '';
        }
        $clean = preg_replace('/[^A-Za-z0-9_.\-]+/', '-', trim((string)$service));
        $clean = trim((string)$clean, '-');
        return substr($clean, 0, 20);
    }
}

if (!function_exists('mg_ro_parse_cost_response')) {
    /**
     * Parser MURNI respons hitung ongkir (POST calculate/domestic-cost).
     * Setiap opsi: code ("<kurir>:<service>"), courier_code, name (mis. "JNE REG"), service,
     * description, cost (int >= 0), etd (string). Diurutkan dari termurah.
     * Mengembalikan ['ok' => bool, 'data' => [...], 'error' => string|null]; data kosong => ok=false ('no_services').
     */
    function mg_ro_parse_cost_response($jsonString) {
        $env = mg_ro_decode_envelope($jsonString);
        if (!$env['ok']) {
            return ['ok' => false, 'data' => [], 'error' => $env['error']];
        }

        $out  = [];
        $seen = [];
        foreach ($env['data'] as $row) {
            if (!is_array($row)) {
                continue;
            }
            $courier = isset($row['code']) && is_scalar($row['code']) ? strtolower(trim((string)$row['code'])) : '';
            if (!preg_match('/^[a-z0-9_]{2,20}$/', $courier)) {
                continue;
            }
            $service = mg_ro_sanitize_service($row['service'] ?? '');
            if ($service === '') {
                continue;
            }

            $costRaw = $row['cost'] ?? null;
            if (is_int($costRaw) || is_float($costRaw)) {
                $cost = (int)round($costRaw);
            } elseif (is_string($costRaw) && preg_match('/^[0-9]+(\.[0-9]+)?$/', trim($costRaw))) {
                $cost = (int)round((float)trim($costRaw));
            } else {
                continue;
            }
            if ($cost < 0) {
                continue;
            }

            $key = $courier . ':' . strtolower($service);
            if (isset($seen[$key])) {
                continue;
            }
            $seen[$key] = true;

            $etd = isset($row['etd']) && is_scalar($row['etd']) ? trim((string)$row['etd']) : '';
            $etd = mb_substr($etd, 0, 40, 'UTF-8');
            $description = isset($row['description']) && is_scalar($row['description'])
                ? mb_substr(trim((string)$row['description']), 0, 120, 'UTF-8') : '';

            $out[] = [
                'code'         => $courier . ':' . $service,
                'courier_code' => $courier,
                'name'         => strtoupper($courier) . ' ' . $service,
                'service'      => $service,
                'description'  => $description,
                'cost'         => $cost,
                'etd'          => $etd,
            ];
        }

        if (empty($out)) {
            return ['ok' => false, 'data' => [], 'error' => 'no_services'];
        }

        usort($out, function ($a, $b) {
            return $a['cost'] === $b['cost'] ? strcmp($a['code'], $b['code']) : $a['cost'] <=> $b['cost'];
        });
        return ['ok' => true, 'data' => $out, 'error' => null];
    }
}

// ---------------------------------------------------------------------------
// Cache sederhana berbasis tabel rajaongkir_cache
// ---------------------------------------------------------------------------

if (!function_exists('mg_ro_cache_get')) {
    /** Mengambil payload cache yang belum kedaluwarsa, atau null. */
    function mg_ro_cache_get(mysqli $conn, $key) {
        try {
            $stmt = $conn->prepare('SELECT payload FROM rajaongkir_cache WHERE cache_key = ? AND expires_at > NOW() LIMIT 1');
            $stmt->bind_param('s', $key);
            $stmt->execute();
            $row = $stmt->get_result()->fetch_assoc();
            $stmt->close();
            return $row ? (string)$row['payload'] : null;
        } catch (Throwable $e) {
            return null;
        }
    }
}

if (!function_exists('mg_ro_cache_set')) {
    /** Menyimpan payload ke cache dengan TTL detik. Kegagalan diabaikan (cache bersifat opsional). */
    function mg_ro_cache_set(mysqli $conn, $key, $payload, $ttlSeconds) {
        try {
            $ttl = max(1, (int)$ttlSeconds);
            $stmt = $conn->prepare(
                'INSERT INTO rajaongkir_cache (cache_key, payload, expires_at)
                 VALUES (?, ?, DATE_ADD(NOW(), INTERVAL ? SECOND))
                 ON DUPLICATE KEY UPDATE payload = VALUES(payload), expires_at = VALUES(expires_at), created_at = NOW()'
            );
            $stmt->bind_param('ssi', $key, $payload, $ttl);
            $stmt->execute();
            $stmt->close();
            // Bersihkan baris kedaluwarsa secara oportunistik
            $conn->query('DELETE FROM rajaongkir_cache WHERE expires_at < DATE_SUB(NOW(), INTERVAL 1 DAY)');
            return true;
        } catch (Throwable $e) {
            return false;
        }
    }
}

if (!function_exists('mg_ro_normalize_search')) {
    /** Normalisasi kata kunci pencarian: trim, spasi tunggal, huruf kecil. */
    function mg_ro_normalize_search($query) {
        $q = mb_strtolower(trim((string)$query), 'UTF-8');
        return preg_replace('/\s+/u', ' ', $q);
    }
}

if (!function_exists('mg_ro_search_destinations')) {
    /**
     * Mencari tujuan (min. 3 karakter, maks. 10 hasil, cache 24 jam per kata kunci ternormalisasi).
     * Mengembalikan ['ok' => bool, 'data' => [...], 'error' => string|null, 'cached' => bool].
     * Bila RajaOngkir tidak aktif => ok=false, error='not_active'.
     */
    function mg_ro_search_destinations(mysqli $conn, $query) {
        $cfg = mg_ro_load_config();
        if ($cfg === null) {
            return ['ok' => false, 'data' => [], 'error' => 'not_active', 'cached' => false];
        }

        $norm = mg_ro_normalize_search($query);
        if (mb_strlen($norm, 'UTF-8') < MG_RO_DEST_MIN_CHARS) {
            return ['ok' => false, 'data' => [], 'error' => 'too_short', 'cached' => false];
        }

        $cacheKey = 'dest:' . sha1($norm);
        $cached   = mg_ro_cache_get($conn, $cacheKey);
        if ($cached !== null) {
            $parsed = mg_ro_parse_destination_response($cached);
            if ($parsed['ok']) {
                return ['ok' => true, 'data' => $parsed['data'], 'error' => null, 'cached' => true];
            }
        }

        $resp = mg_ro_http_request('GET', 'destination/domestic-destination', $cfg, ['search' => $norm]);
        if (!$resp['ok']) {
            return ['ok' => false, 'data' => [], 'error' => $resp['error'], 'cached' => false];
        }
        $parsed = mg_ro_parse_destination_response($resp['body']);
        if (!$parsed['ok']) {
            return ['ok' => false, 'data' => [], 'error' => $parsed['error'], 'cached' => false];
        }

        mg_ro_cache_set($conn, $cacheKey, $resp['body'], MG_RO_DEST_CACHE_TTL);
        return ['ok' => true, 'data' => $parsed['data'], 'error' => null, 'cached' => false];
    }
}

if (!function_exists('mg_ro_calculate_cost')) {
    /**
     * Menghitung ongkir asli ke tujuan untuk berat (gram) dan daftar kurir. TIDAK di-cache.
     * Mengembalikan ['ok' => bool, 'data' => [opsi...], 'error' => string|null].
     * Bila RajaOngkir tidak aktif => ok=false, error='not_active'.
     */
    function mg_ro_calculate_cost($destinationId, $weightGram, $couriers = null) {
        $cfg = mg_ro_load_config();
        if ($cfg === null) {
            return ['ok' => false, 'data' => [], 'error' => 'not_active'];
        }

        $destinationId = (int)$destinationId;
        if ($destinationId <= 0) {
            return ['ok' => false, 'data' => [], 'error' => 'invalid_destination'];
        }
        $weight = max(1, (int)$weightGram);

        $list = [];
        foreach ((array)($couriers ?? $cfg['couriers']) as $c) {
            $c = strtolower(trim((string)$c));
            if (preg_match('/^[a-z0-9_]{2,20}$/', $c)) {
                $list[$c] = $c;
            }
        }
        if (empty($list)) {
            $list = array_combine($cfg['couriers'], $cfg['couriers']);
        }

        $resp = mg_ro_http_request('POST', 'calculate/domestic-cost', $cfg, [], [
            'origin'      => (int)$cfg['origin_destination_id'],
            'destination' => $destinationId,
            'weight'      => $weight,
            'courier'     => implode(':', array_values($list)),
        ]);
        if (!$resp['ok']) {
            return ['ok' => false, 'data' => [], 'error' => $resp['error']];
        }
        return mg_ro_parse_cost_response($resp['body']);
    }
}

if (!function_exists('mg_ro_find_option')) {
    /** Mencari opsi berdasarkan code "<kurir>:<service>" (tidak peka huruf besar/kecil). */
    function mg_ro_find_option(array $options, $code) {
        $needle = strtolower(trim((string)$code));
        foreach ($options as $opt) {
            if (strtolower($opt['code']) === $needle) {
                return $opt;
            }
        }
        return null;
    }
}
