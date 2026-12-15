<?php
// config/reviews.php - Helper bersama untuk ulasan dan rating produk

require_once __DIR__ . '/auth.php';

if (!function_exists('mg_optional_auth')) {
    /**
     * Membaca JWT opsional untuk endpoint baca publik (GET /api/products/{id}/reviews).
     * Mengembalikan payload user jika token valid dan akun masih ada, atau null jika tamu/tidak valid.
     */
    function mg_optional_auth(mysqli $conn) {
        $token = getBearerToken();
        if (!$token) {
            return null;
        }
        $payload = verifyJWT($token);
        if (!$payload || empty($payload['sub'])) {
            return null;
        }

        $userId = (int)$payload['sub'];
        $stmt   = $conn->prepare('SELECT id, role FROM users WHERE id = ? LIMIT 1');
        if (!$stmt) {
            return null;
        }
        $stmt->bind_param('i', $userId);
        $stmt->execute();
        $user = $stmt->get_result()->fetch_assoc();
        $stmt->close();

        if (!$user) {
            return null;
        }
        $payload['role'] = $user['role'];
        return $payload;
    }
}

if (!function_exists('mg_validate_review_input')) {
    /**
     * Validasi body ulasan: rating wajib bilangan bulat 1..5 (tolak desimal/string/null/bool),
     * comment opsional (dipangkas spasi, maks 1000 karakter, disimpan apa adanya sebagai teks polos).
     *
     * @return array ['ok' => bool, 'rating' => int|null, 'comment' => string|null, 'errors' => array]
     */
    function mg_validate_review_input($input) {
        if (!is_array($input)) {
            return ['ok' => false, 'rating' => null, 'comment' => null, 'errors' => ['body' => 'invalid_json']];
        }

        $errors = [];
        $rating = null;

        if (!array_key_exists('rating', $input) || !is_int($input['rating'])) {
            $errors['rating'] = 'Rating wajib berupa bilangan bulat 1 sampai 5';
        } elseif ($input['rating'] < 1 || $input['rating'] > 5) {
            $errors['rating'] = 'Rating harus antara 1 sampai 5';
        } else {
            $rating = $input['rating'];
        }

        $comment = null;
        if (array_key_exists('comment', $input) && $input['comment'] !== null) {
            if (!is_string($input['comment'])) {
                $errors['comment'] = 'Komentar harus berupa teks';
            } else {
                $trimmed = trim($input['comment']);
                if ($trimmed !== '') {
                    $len = function_exists('mb_strlen')
                        ? mb_strlen($trimmed, 'UTF-8')
                        : strlen($trimmed);
                    if ($len > 1000) {
                        $errors['comment'] = 'Komentar maksimal 1000 karakter';
                    } else {
                        $comment = $trimmed;
                    }
                }
            }
        }

        return [
            'ok'      => empty($errors),
            'rating'  => $rating,
            'comment' => $comment,
            'errors'  => $errors,
        ];
    }
}

if (!function_exists('mg_user_can_review_product')) {
    /**
     * Memeriksa apakah user memiliki minimal satu pesanan berstatus 'selesai'
     * yang memuat product_id tersebut.
     */
    function mg_user_can_review_product(mysqli $conn, $userId, $productId) {
        $uid  = (int)$userId;
        $pid  = (int)$productId;
        $stmt = $conn->prepare(
            "SELECT 1
             FROM orders o
             INNER JOIN order_items oi ON oi.order_id = o.id
             WHERE o.user_id = ? AND o.status = 'selesai' AND oi.product_id = ?
             LIMIT 1"
        );
        $stmt->bind_param('ii', $uid, $pid);
        $stmt->execute();
        $found = $stmt->get_result()->num_rows > 0;
        $stmt->close();
        return $found;
    }
}

if (!function_exists('mg_format_review_row')) {
    function mg_format_review_row(array $row, $currentUserId = null) {
        $uid = (int)$row['user_id'];
        return [
            'id'         => (int)$row['id'],
            'user_id'    => $uid,
            'user_name'  => $row['user_name'] ?? '-',
            'rating'     => (int)$row['rating'],
            'comment'    => $row['comment'],
            'created_at' => $row['created_at'],
            'updated_at' => $row['updated_at'],
            'is_mine'    => ($currentUserId !== null && (int)$currentUserId === $uid),
        ];
    }
}

if (!function_exists('mg_fetch_product_rating_stats')) {
    /**
     * Mengambil avg_rating (1 desimal atau null) & review_count untuk banyak product_id
     * dalam satu query GROUP BY (menghindari N+1).
     */
    function mg_fetch_product_rating_stats(mysqli $conn, array $productIds) {
        $ids = array_values(array_unique(array_filter(array_map('intval', $productIds), static function ($v) {
            return $v > 0;
        })));
        if (empty($ids)) {
            return [];
        }

        $placeholders = implode(',', array_fill(0, count($ids), '?'));
        $types        = str_repeat('i', count($ids));
        $stmt         = $conn->prepare(
            "SELECT product_id, ROUND(AVG(rating), 1) AS avg_rating, COUNT(*) AS review_count
             FROM reviews
             WHERE product_id IN ($placeholders)
             GROUP BY product_id"
        );
        $stmt->bind_param($types, ...$ids);
        $stmt->execute();
        $res = $stmt->get_result();

        $stats = [];
        while ($row = $res->fetch_assoc()) {
            $pid   = (int)$row['product_id'];
            $count = (int)$row['review_count'];
            $stats[$pid] = [
                'avg_rating'   => $count > 0 ? round((float)$row['avg_rating'], 1) : null,
                'review_count' => $count,
            ];
        }
        $stmt->close();

        return $stats;
    }
}
