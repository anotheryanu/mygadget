<?php
// api/cart/update.php - PUT /api/cart/{id}

require_once __DIR__ . '/../../config/app.php';
require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';

$payload = requireAuth();
$userId  = (int)$payload['sub'];

$cartItemId = (int)($_GET['id'] ?? 0);
if ($cartItemId <= 0) {
    sendError('ID item keranjang tidak valid', ['id' => 'invalid'], 400);
}

$rawBody = file_get_contents('php://input');
$input   = json_decode($rawBody, true);
if (!is_array($input) || json_last_error() !== JSON_ERROR_NONE) {
    sendError('Body JSON tidak valid', ['body' => 'invalid_json'], 400);
}

$parsePositiveInt = static function ($value) {
    if (is_int($value)) {
        return $value > 0 ? $value : null;
    }
    if (is_string($value) && preg_match('/^[1-9]\d*$/', $value)) {
        return (int)$value;
    }
    return null;
};

if (!array_key_exists('quantity', $input)) {
    sendError('quantity wajib diisi', ['quantity' => 'required'], 400);
}
$quantity = $parsePositiveInt($input['quantity']);
if ($quantity === null) {
    sendError('quantity harus berupa bilangan bulat minimal 1', ['quantity' => 'invalid'], 400);
}

$inTransaction = false;

try {
    $conn->begin_transaction();
    $inTransaction = true;

    // Pastikan item keranjang ada dan milik user yang login
    $stmt = $conn->prepare(
        'SELECT id, product_id
         FROM cart_items
         WHERE id = ? AND user_id = ?
         FOR UPDATE'
    );
    $stmt->bind_param('ii', $cartItemId, $userId);
    $stmt->execute();
    $cartRow = $stmt->get_result()->fetch_assoc();
    $stmt->close();

    if (!$cartRow) {
        $conn->rollback();
        $inTransaction = false;
        sendError('Item keranjang tidak ditemukan', ['id' => 'not_found'], 404);
    }

    $productId = (int)$cartRow['product_id'];

    // Kunci baris produk untuk mengecek stok terbaru secara aman
    $stmt = $conn->prepare(
        'SELECT id, name, brand, category, price, stock, image_url
         FROM products
         WHERE id = ?
         FOR UPDATE'
    );
    $stmt->bind_param('i', $productId);
    $stmt->execute();
    $product = $stmt->get_result()->fetch_assoc();
    $stmt->close();

    if (!$product) {
        $conn->rollback();
        $inTransaction = false;
        sendError('Produk tidak ditemukan', ['product_id' => 'not_found'], 404);
    }

    $stock = (int)$product['stock'];
    if ($stock <= 0) {
        $conn->rollback();
        $inTransaction = false;
        sendError('Stok produk sedang habis', ['stock' => 'out_of_stock'], 409);
    }
    if ($quantity > $stock) {
        $conn->rollback();
        $inTransaction = false;
        sendError(
            'Jumlah melebihi stok tersedia (stok: ' . $stock . ')',
            ['quantity' => 'exceeds_stock', 'available_stock' => $stock],
            409
        );
    }

    $stmt = $conn->prepare('UPDATE cart_items SET quantity = ? WHERE id = ? AND user_id = ?');
    $stmt->bind_param('iii', $quantity, $cartItemId, $userId);
    $stmt->execute();
    $stmt->close();

    $conn->commit();
    $inTransaction = false;
} catch (Throwable $e) {
    if ($inTransaction) {
        try {
            $conn->rollback();
        } catch (Throwable $ignored) {
        }
    }
    sendError('Gagal memperbarui jumlah item keranjang', ['db' => 'transaction_failed'], 500);
}

$price = (int)$product['price'];
$item  = [
    'id'         => $cartItemId,
    'product_id' => (int)$product['id'],
    'name'       => $product['name'],
    'brand'      => $product['brand'],
    'category'   => $product['category'],
    'price'      => $price,
    'image_url'  => mg_resolve_image_url($product['image_url'] ?? ''),
    'quantity'   => $quantity,
    'stock'      => $stock,
    'subtotal'   => $price * $quantity,
];

sendResponse(true, 'Jumlah item keranjang berhasil diperbarui', $item, 200);
