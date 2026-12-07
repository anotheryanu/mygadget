<?php
// config/shipping.php - Helper perhitungan ongkos kirim simulasi, kurir aktif, berat produk, & resi

if (!defined('MG_PRODUCT_DEFAULT_WEIGHT_GRAM')) {
    define('MG_PRODUCT_DEFAULT_WEIGHT_GRAM', 500);
}
if (!defined('MG_PRODUCT_MIN_WEIGHT_GRAM')) {
    define('MG_PRODUCT_MIN_WEIGHT_GRAM', 1);
}
if (!defined('MG_PRODUCT_MAX_WEIGHT_GRAM')) {
    define('MG_PRODUCT_MAX_WEIGHT_GRAM', 100000);
}

if (!function_exists('mg_calculate_shipping_kg')) {
    /**
     * Menghitung berat tertagih dalam kg: ceil(berat_total_gram / 1000), minimal 1.
     */
    function mg_calculate_shipping_kg($totalWeightGram) {
        $grams = (int)$totalWeightGram;
        if ($grams <= 0) {
            return 1;
        }
        return max(1, (int)ceil($grams / 1000));
    }
}

if (!function_exists('mg_calculate_shipping_cost')) {
    /**
     * Rumus ongkir simulasi: base_fee + (kg - 1) * per_kg_fee.
     */
    function mg_calculate_shipping_cost(array $courier, $totalWeightGram) {
        $kg       = mg_calculate_shipping_kg($totalWeightGram);
        $baseFee  = (int)$courier['base_fee'];
        $perKgFee = (int)$courier['per_kg_fee'];
        return $baseFee + (($kg - 1) * $perKgFee);
    }
}

if (!function_exists('mg_format_shipping_option')) {
    /**
     * Memformat satu baris kurir + ongkir terhitung untuk respons GET /api/shipping/options.
     */
    function mg_format_shipping_option(array $courier, $totalWeightGram) {
        return [
            'code'          => (string)$courier['code'],
            'name'          => (string)$courier['name'],
            'estimate_days' => (string)$courier['estimate_days'],
            'cost'          => mg_calculate_shipping_cost($courier, $totalWeightGram),
        ];
    }
}

if (!function_exists('mg_get_active_couriers')) {
    /**
     * Mengambil semua kurir aktif urut id ASC menggunakan prepared statement.
     */
    function mg_get_active_couriers(mysqli $conn) {
        $stmt = $conn->prepare(
            'SELECT id, code, name, base_fee, per_kg_fee, estimate_days
             FROM couriers
             WHERE is_active = 1
             ORDER BY id ASC'
        );
        $stmt->execute();
        $res      = $stmt->get_result();
        $couriers = [];
        while ($row = $res->fetch_assoc()) {
            $couriers[] = [
                'id'            => (int)$row['id'],
                'code'          => (string)$row['code'],
                'name'          => (string)$row['name'],
                'base_fee'      => (int)$row['base_fee'],
                'per_kg_fee'    => (int)$row['per_kg_fee'],
                'estimate_days' => (string)$row['estimate_days'],
            ];
        }
        $stmt->close();
        return $couriers;
    }
}

if (!function_exists('mg_find_active_courier')) {
    /**
     * Mencari satu kurir aktif berdasarkan code (case-insensitive trim).
     * Mengembalikan array kurir atau null jika tidak ditemukan / tidak aktif.
     */
    function mg_find_active_courier(mysqli $conn, $code) {
        if (!is_string($code)) {
            return null;
        }
        $cleanCode = strtolower(trim($code));
        if ($cleanCode === '' || strlen($cleanCode) > 20) {
            return null;
        }

        $stmt = $conn->prepare(
            'SELECT id, code, name, base_fee, per_kg_fee, estimate_days
             FROM couriers
             WHERE code = ? AND is_active = 1
             LIMIT 1'
        );
        $stmt->bind_param('s', $cleanCode);
        $stmt->execute();
        $row = $stmt->get_result()->fetch_assoc();
        $stmt->close();

        if (!$row) {
            return null;
        }

        return [
            'id'            => (int)$row['id'],
            'code'          => (string)$row['code'],
            'name'          => (string)$row['name'],
            'base_fee'      => (int)$row['base_fee'],
            'per_kg_fee'    => (int)$row['per_kg_fee'],
            'estimate_days' => (string)$row['estimate_days'],
        ];
    }
}

if (!function_exists('mg_validate_weight_gram')) {
    /**
     * Memvalidasi berat produk (integer 1..100000).
     * Mengembalikan integer valid, atau false jika tipe/nilai tidak valid.
     */
    function mg_validate_weight_gram($raw) {
        if (is_bool($raw) || $raw === null || is_array($raw) || is_object($raw)) {
            return false;
        }
        if (is_int($raw)) {
            $val = $raw;
        } elseif (is_string($raw) && preg_match('/^[0-9]+$/', trim($raw))) {
            $val = (int)trim($raw);
        } else {
            return false;
        }

        if ($val < MG_PRODUCT_MIN_WEIGHT_GRAM || $val > MG_PRODUCT_MAX_WEIGHT_GRAM) {
            return false;
        }
        return $val;
    }
}

if (!function_exists('mg_validate_tracking_number')) {
    /**
     * Memvalidasi nomor resi: string 8-30 karakter, hanya huruf, angka, dan tanda minus.
     * Mengembalikan string huruf besar bila valid, atau false bila tidak valid.
     */
    function mg_validate_tracking_number($raw) {
        if (!is_string($raw)) {
            return false;
        }
        $clean = trim($raw);
        if (!preg_match('/^[A-Za-z0-9-]{8,30}$/', $clean)) {
            return false;
        }
        return strtoupper($clean);
    }
}
