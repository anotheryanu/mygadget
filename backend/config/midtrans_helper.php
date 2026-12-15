<?php
// config/midtrans_helper.php - Helper integrasi Midtrans Snap & Status API (Sandbox)

require_once __DIR__ . '/response.php';
require_once __DIR__ . '/orders.php';

if (!function_exists('midtrans_load_config')) {
    /**
     * Memuat konfigurasi Midtrans secara aman tanpa menghentikan skrip.
     * Mengembalikan array konfigurasi valid atau null jika belum dikonfigurasi.
     */
    function midtrans_load_config() {
        $configPath = __DIR__ . '/midtrans.php';
        if (!is_file($configPath) || !is_readable($configPath)) {
            return null;
        }

        $cfg = require $configPath;
        if (!is_array($cfg)) {
            return null;
        }

        $serverKey    = trim((string)($cfg['server_key'] ?? ''));
        $isProduction = !empty($cfg['is_production']);
        $snapUrl      = trim((string)($cfg['snap_url'] ?? ''));
        $apiUrl       = rtrim(trim((string)($cfg['api_url'] ?? '')), '/');

        if ($serverKey === '' || $snapUrl === '' || $apiUrl === '') {
            return null;
        }

        // Tolak nilai placeholder
        if (
            $serverKey === 'ISI_SERVER_KEY_SANDBOX' ||
            stripos($serverKey, 'ISI_') === 0 ||
            stripos($serverKey, 'YOUR_') === 0
        ) {
            return null;
        }

        // Mode sandbox wajib memakai Server Key berawalan SB-Mid-server-
        if (!$isProduction && strpos($serverKey, 'SB-Mid-server-') !== 0) {
            return null;
        }

        return [
            'server_key'    => $serverKey,
            'is_production' => $isProduction,
            'snap_url'      => $snapUrl,
            'api_url'       => $apiUrl,
        ];
    }
}

if (!function_exists('midtrans_config')) {
    /**
     * Memuat konfigurasi Midtrans; menjawab HTTP 503 bila belum dikonfigurasi.
     */
    function midtrans_config() {
        $cfg = midtrans_load_config();
        if ($cfg === null) {
            sendError(
                'Pembayaran Midtrans belum dikonfigurasi di server',
                ['midtrans' => 'not_configured'],
                503
            );
        }
        return $cfg;
    }
}

if (!function_exists('midtrans_request')) {
    /**
     * Mengirim permintaan HTTP ke Midtrans via cURL dengan Basic Auth & SSL aktif.
     *
     * @param string     $method      HTTP method (GET, POST, dll.)
     * @param string     $url         URL penuh endpoint Midtrans
     * @param array|null $body        Body JSON opsional
     * @param bool       $failWith502 Jika true, gangguan jaringan/JSON rusak langsung kirim HTTP 502
     * @param array|null $config      Konfigurasi Midtrans (opsional)
     * @return array ['ok' => bool, 'http_code' => int, 'data' => array|null, 'error' => string|null]
     */
    function midtrans_request($method, $url, $body = null, $failWith502 = true, ?array $config = null) {
        if ($config === null) {
            $config = $failWith502 ? midtrans_config() : midtrans_load_config();
        }
        if ($config === null) {
            return ['ok' => false, 'http_code' => 0, 'data' => null, 'error' => 'not_configured'];
        }

        $methodUpper = strtoupper(trim((string)$method));
        $safePath    = parse_url($url, PHP_URL_PATH) ?: '/midtrans';

        $ch = curl_init($url);
        if ($ch === false) {
            error_log("MyGadget Midtrans cURL init failed [{$methodUpper} {$safePath}]");
            if ($failWith502) {
                sendError('Layanan pembayaran tidak dapat dihubungi', ['midtrans' => 'gateway_error'], 502);
            }
            return ['ok' => false, 'http_code' => 0, 'data' => null, 'error' => 'curl_init_failed'];
        }

        $headers = [
            'Authorization: Basic ' . base64_encode($config['server_key'] . ':'),
            'Accept: application/json',
            'Content-Type: application/json',
        ];

        $opts = [
            CURLOPT_RETURNTRANSFER => true,
            CURLOPT_CUSTOMREQUEST  => $methodUpper,
            CURLOPT_HTTPHEADER     => $headers,
            CURLOPT_TIMEOUT        => 15,
            CURLOPT_CONNECTTIMEOUT => 10,
            CURLOPT_SSL_VERIFYPEER => true,
            CURLOPT_SSL_VERIFYHOST => 2,
        ];

        if ($body !== null) {
            $jsonBody = json_encode($body, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
            $opts[CURLOPT_POSTFIELDS] = $jsonBody;
        }

        curl_setopt_array($ch, $opts);
        $raw      = curl_exec($ch);
        $errno    = curl_errno($ch);
        $httpCode = (int)curl_getinfo($ch, CURLINFO_HTTP_CODE);
        curl_close($ch);

        if ($raw === false || $errno !== 0) {
            error_log("MyGadget Midtrans network error [{$methodUpper} {$safePath}] errno={$errno}");
            if ($failWith502) {
                sendError('Layanan pembayaran tidak dapat dihubungi', ['midtrans' => 'gateway_error'], 502);
            }
            return ['ok' => false, 'http_code' => 0, 'data' => null, 'error' => 'network'];
        }

        $decoded = json_decode($raw, true);
        if (json_last_error() !== JSON_ERROR_NONE || !is_array($decoded)) {
            error_log("MyGadget Midtrans invalid JSON [{$methodUpper} {$safePath}] http={$httpCode}");
            if ($failWith502) {
                sendError('Layanan pembayaran tidak dapat dihubungi', ['midtrans' => 'invalid_response'], 502);
            }
            return ['ok' => false, 'http_code' => $httpCode, 'data' => null, 'error' => 'invalid_json'];
        }

        if ($httpCode >= 500) {
            error_log("MyGadget Midtrans upstream 5xx [{$methodUpper} {$safePath}] http={$httpCode}");
            if ($failWith502) {
                sendError('Layanan pembayaran tidak dapat dihubungi', ['midtrans' => 'upstream_error'], 502);
            }
            return ['ok' => false, 'http_code' => $httpCode, 'data' => $decoded, 'error' => 'upstream_5xx'];
        }

        return [
            'ok'        => true,
            'http_code' => $httpCode,
            'data'      => $decoded,
            'error'     => null,
        ];
    }
}

if (!function_exists('midtrans_is_not_found_response')) {
    /**
     * Midtrans Status API kadang membalas HTTP 404 atau HTTP 200 dengan status_code "404"
     * saat pelanggan belum memilih metode pembayaran di halaman Snap.
     */
    function midtrans_is_not_found_response(array $resp) {
        if ((int)($resp['http_code'] ?? 0) === 404) {
            return true;
        }
        $statusCode = isset($resp['data']['status_code']) ? (string)$resp['data']['status_code'] : '';
        return $statusCode === '404';
    }
}

if (!function_exists('midtrans_map_status')) {
    /**
     * Fungsi murni pemetaan transaction_status + fraud_status Midtrans ke status internal:
     * paid | pending | failed | unknown.
     */
    function midtrans_map_status($transaction_status, $fraud_status = null) {
        $tx    = strtolower(trim((string)($transaction_status ?? '')));
        $fraud = strtolower(trim((string)($fraud_status ?? '')));

        if ($tx === 'settlement') {
            return 'paid';
        }
        if ($tx === 'capture') {
            return ($fraud === 'accept') ? 'paid' : 'pending';
        }
        if ($tx === 'pending') {
            return 'pending';
        }
        if (in_array($tx, ['deny', 'cancel', 'expire', 'failure'], true)) {
            return 'failed';
        }
        return 'unknown';
    }
}

if (!function_exists('midtrans_generate_order_id')) {
    /**
     * Membuat midtrans_order_id unik dari order_code + "-" + 6 karakter acak (maks 50 karakter,
     * hanya huruf, angka, dan tanda minus sesuai aturan Midtrans).
     */
    function midtrans_generate_order_id($orderCode) {
        $cleanPrefix = preg_replace('/[^A-Za-z0-9-]/', '', (string)$orderCode);
        if ($cleanPrefix === '') {
            $cleanPrefix = 'MG-' . date('Ymd');
        }
        $cleanPrefix = substr($cleanPrefix, 0, 43);

        $chars  = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789';
        $maxIdx = strlen($chars) - 1;
        $suffix = '';
        for ($i = 0; $i < 6; $i++) {
            $suffix .= $chars[random_int(0, $maxIdx)];
        }

        return $cleanPrefix . '-' . $suffix;
    }
}

if (!function_exists('midtrans_extract_token_from_url')) {
    /**
     * Mengekstrak Snap token dari segmen akhir midtrans_redirect_url saat URL dipakai ulang.
     */
    function midtrans_extract_token_from_url($redirectUrl) {
        $path = parse_url((string)$redirectUrl, PHP_URL_PATH);
        if (!$path) {
            return '';
        }
        return basename(rtrim($path, '/'));
    }
}

if (!function_exists('midtrans_truncate_name')) {
    /**
     * Memotong nama produk maksimal 50 karakter (aturan item_details Midtrans).
     */
    function midtrans_truncate_name($name, $maxLen = 50) {
        $clean = trim((string)$name);
        if ($clean === '') {
            return 'Produk MyGadget';
        }
        if (function_exists('mb_substr')) {
            return mb_substr($clean, 0, $maxLen, 'UTF-8');
        }
        return substr($clean, 0, $maxLen);
    }
}

if (!function_exists('midtrans_apply_paid_on_locked_order')) {
    /**
     * Menerapkan status dibayar pada baris pesanan yang SUDAH dikunci dengan SELECT ... FOR UPDATE.
     * Memverifikasi status lokal dan kecocokan gross_amount sebelum mengubah data.
     */
    function midtrans_apply_paid_on_locked_order(mysqli $conn, array $lockedOrder, array $midtransData) {
        $orderId     = (int)$lockedOrder['id'];
        $localStatus = (string)$lockedOrder['status'];
        $localTotal  = (int)$lockedOrder['total_price'];

        $grossRaw = $midtransData['gross_amount'] ?? null;
        $amountOk = is_numeric($grossRaw)
            && ((int)round((float)$grossRaw) === $localTotal)
            && (abs((float)$grossRaw - (float)$localTotal) < 0.01);

        if ($localStatus === 'menunggu_pembayaran') {
            if (!$amountOk) {
                error_log(
                    "MyGadget Midtrans gross_amount mismatch: order_id={$orderId} local={$localTotal} remote=" .
                    (is_scalar($grossRaw) ? (string)$grossRaw : 'invalid')
                );
                return $localStatus;
            }

            $stmt = $conn->prepare(
                "UPDATE orders
                 SET status = 'dibayar', paid_at = NOW(), paid_via = 'midtrans'
                 WHERE id = ?"
            );
            $stmt->bind_param('i', $orderId);
            $stmt->execute();
            $stmt->close();

            order_log_status($conn, $orderId, 'dibayar', 'sistem', 'Midtrans');
            return 'dibayar';
        }

        if ($localStatus === 'dibatalkan') {
            error_log(
                "MyGadget Midtrans anomaly: order_id={$orderId} sudah dibatalkan secara lokal tetapi Midtrans melaporkan paid"
            );
            return $localStatus;
        }

        return $localStatus;
    }
}

if (!function_exists('midtrans_sync_order')) {
    /**
     * Mengecek status transaksi Midtrans (di LUAR transaksi DB) lalu memperbarui pesanan
     * secara transaksional bila pembayaran sudah sah (paid) dan nominal cocok.
     *
     * @param mysqli $conn
     * @param array  $order      Minimal berisi: id, status, total_price, midtrans_order_id
     * @param bool   $bestEffort Jika true, error jaringan/config tidak menghentikan eksekusi
     * @return array ['ok' => bool, 'order_status' => string, 'payment_state' => string]
     */
    function midtrans_sync_order(mysqli $conn, array $order, $bestEffort = false) {
        $orderId         = (int)$order['id'];
        $localStatus     = (string)$order['status'];
        $midtransOrderId = trim((string)($order['midtrans_order_id'] ?? ''));

        if ($midtransOrderId === '') {
            return [
                'ok'            => false,
                'order_status'  => $localStatus,
                'payment_state' => 'unknown',
            ];
        }

        $cfg = $bestEffort ? midtrans_load_config() : midtrans_config();
        if ($cfg === null) {
            return [
                'ok'            => false,
                'order_status'  => $localStatus,
                'payment_state' => 'unknown',
            ];
        }

        $statusUrl = $cfg['api_url'] . '/v2/' . rawurlencode($midtransOrderId) . '/status';
        $resp      = midtrans_request('GET', $statusUrl, null, !$bestEffort, $cfg);

        if (!$resp['ok']) {
            return [
                'ok'            => false,
                'order_status'  => $localStatus,
                'payment_state' => 'unknown',
            ];
        }

        // 404 dari Midtrans = pelanggan belum memilih metode pembayaran (normal -> pending)
        if (midtrans_is_not_found_response($resp)) {
            return [
                'ok'            => true,
                'order_status'  => $localStatus,
                'payment_state' => 'pending',
            ];
        }

        $httpCode = (int)$resp['http_code'];
        if ($httpCode === 401 || $httpCode === 403) {
            error_log("MyGadget Midtrans auth rejected on status check: order_id={$orderId} http={$httpCode}");
            if (!$bestEffort) {
                sendError('Layanan pembayaran tidak dapat dihubungi', ['midtrans' => 'auth_error'], 502);
            }
            return [
                'ok'            => false,
                'order_status'  => $localStatus,
                'payment_state' => 'unknown',
            ];
        }

        $data         = is_array($resp['data']) ? $resp['data'] : [];
        $txStatus     = $data['transaction_status'] ?? '';
        $fraudStatus  = $data['fraud_status'] ?? null;
        $paymentState = midtrans_map_status($txStatus, $fraudStatus);

        if ($paymentState === 'paid') {
            $inTx = false;
            try {
                $conn->begin_transaction();
                $inTx = true;

                $stmt = $conn->prepare(
                    'SELECT id, status, total_price
                     FROM orders
                     WHERE id = ?
                     FOR UPDATE'
                );
                $stmt->bind_param('i', $orderId);
                $stmt->execute();
                $locked = $stmt->get_result()->fetch_assoc();
                $stmt->close();

                if ($locked) {
                    $localStatus = midtrans_apply_paid_on_locked_order($conn, $locked, $data);
                }

                $conn->commit();
                $inTx = false;
            } catch (Throwable $e) {
                if ($inTx) {
                    try {
                        $conn->rollback();
                    } catch (Throwable $ignored) {
                    }
                }
                error_log("MyGadget Midtrans sync DB error: order_id={$orderId}");
                if (!$bestEffort) {
                    sendError('Gagal menyinkronkan status pembayaran', ['db' => 'sync_failed'], 500);
                }
                return [
                    'ok'            => false,
                    'order_status'  => $localStatus,
                    'payment_state' => 'unknown',
                ];
            }
        }

        return [
            'ok'            => true,
            'order_status'  => $localStatus,
            'payment_state' => $paymentState,
        ];
    }
}
