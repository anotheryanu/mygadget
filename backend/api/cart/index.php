<?php
// api/cart/index.php - GET /api/cart

require_once __DIR__ . '/../../config/app.php';
require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';

$payload = requireAuth();
$userId  = (int)$payload['sub'];

try {
    $stmt = $conn->prepare(
        'SELECT c.id, c.product_id, c.quantity,
                p.name, p.brand, p.category, p.price, p.stock, p.image_url
         FROM cart_items c
         JOIN products p ON p.id = c.product_id
         WHERE c.user_id = ?
         ORDER BY c.updated_at DESC, c.id DESC'
    );
    $stmt->bind_param('i', $userId);
    $stmt->execute();
    $result = $stmt->get_result();

    $items      = [];
    $totalItems = 0;
    $totalPrice = 0;

    while ($row = $result->fetch_assoc()) {
        $price    = (int)$row['price'];
        $quantity = (int)$row['quantity'];
        $subtotal = $price * $quantity;

        $items[] = [
            'id'         => (int)$row['id'],
            'product_id' => (int)$row['product_id'],
            'name'       => $row['name'],
            'brand'      => $row['brand'],
            'category'   => $row['category'],
            'price'      => $price,
            'image_url'  => mg_resolve_image_url($row['image_url'] ?? ''),
            'quantity'   => $quantity,
            'stock'      => (int)$row['stock'],
            'subtotal'   => $subtotal,
        ];

        $totalItems += $quantity;
        $totalPrice += $subtotal;
    }
    $stmt->close();
} catch (Throwable $e) {
    sendError('Gagal mengambil data keranjang', ['db' => 'query_failed'], 500);
}

http_response_code(200);
header('Content-Type: application/json');
echo json_encode([
    'status'  => true,
    'message' => 'Daftar keranjang berhasil diambil',
    'data'    => $items,
    'summary' => [
        'total_items' => $totalItems,
        'total_price' => $totalPrice,
    ],
], JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
exit;
