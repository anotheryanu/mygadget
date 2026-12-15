<?php
// api/cart/store.php - POST /api/cart

require_once __DIR__ . '/../../config/app.php';
require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';

$payload = requireAuth();
$userId  = (int)$payload['sub'];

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

if (!array_key_exists('product_id', $input)) {
    sendError('product_id wajib diisi', ['product_id' => 'required'], 400);
}
$productId = $parsePositiveInt($input['product_id']);
if ($productId === null) {
    sendError('product_id tidak valid', ['product_id' => 'invalid'], 400);
}

$quantity = 1;
if (array_key_exists('quantity', $input)) {
    $parsedQty = $parsePositiveInt($input['quantity']);
    if ($parsedQty === null) {
        sendError('quantity harus berupa bilangan bulat minimal 1', ['quantity' => 'invalid'], 400);
    }
    $quantity = $parsedQty;
}

$inTransaction = false;

try {
    $conn->begin_transaction();
    $inTransaction = true;

    // Kunci baris produk untuk mencegah kondisi balapan (race condition) pada stok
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

    // Cek apakah produk sudah ada di keranjang user ini
    $stmt = $conn->prepare(
        'SELECT id, quantity
         FROM cart_items
         WHERE user_id = ? AND product_id = ?
         FOR UPDATE'
    );
    $stmt->bind_param('ii', $userId, $productId);
    $stmt->execute();
    $existing = $stmt->get_result()->fetch_assoc();
    $stmt->close();

    if ($existing) {
        $currentQty = (int)$existing['quantity'];
        $newQty     = $currentQty + $quantity;
        if ($newQty > $stock) {
            $conn->rollback();
            $inTransaction = false;
            sendError(
                'Jumlah melebihi stok tersedia (stok: ' . $stock . ', di keranjang: ' . $currentQty . ')',
                ['quantity' => 'exceeds_stock', 'available_stock' => $stock],
                409
            );
        }

        $cartItemId = (int)$existing['id'];
        $stmt = $conn->prepare('UPDATE cart_items SET quantity = ? WHERE id = ? AND user_id = ?');
        $stmt->bind_param('iii', $newQty, $cartItemId, $userId);
        $stmt->execute();
        $stmt->close();
    } else {
        if ($quantity > $stock) {
            $conn->rollback();
            $inTransaction = false;
            sendError(
                'Jumlah melebihi stok tersedia (stok: ' . $stock . ')',
                ['quantity' => 'exceeds_stock', 'available_stock' => $stock],
                409
            );
        }

        $newQty = $quantity;
        $stmt = $conn->prepare('INSERT INTO cart_items (user_id, product_id, quantity) VALUES (?, ?, ?)');
        $stmt->bind_param('iii', $userId, $productId, $newQty);
        $stmt->execute();
        $cartItemId = (int)$stmt->insert_id;
        $stmt->close();
    }

    $conn->commit();
    $inTransaction = false;
} catch (Throwable $e) {
    if ($inTransaction) {
        try {
            $conn->rollback();
        } catch (Throwable $ignored) {
        }
    }
    sendError('Gagal menambahkan produk ke keranjang', ['db' => 'transaction_failed'], 500);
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
    'quantity'   => $newQty,
    'stock'      => $stock,
    'subtotal'   => $price * $newQty,
];

sendResponse(true, 'Produk berhasil ditambahkan ke keranjang', $item, 201);
