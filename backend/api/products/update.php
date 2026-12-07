<?php
// api/products/update.php - PUT /api/products/{id} (admin)

require_once __DIR__ . '/../../config/app.php';
require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';
require_once __DIR__ . '/../../config/shipping.php';

$payload = requireAuth('admin');

$id = (int)($_GET['id'] ?? 0);
if ($id <= 0) sendError('ID produk tidak valid', ['id' => 'invalid'], 400);

// Cek produk ada
$stmt = $conn->prepare('SELECT id FROM products WHERE id = ?');
$stmt->bind_param('i', $id);
$stmt->execute();
if ($stmt->get_result()->num_rows === 0) {
    sendError('Produk tidak ditemukan', ['id' => 'not_found'], 404);
}
$stmt->close();

$input = json_decode(file_get_contents('php://input'), true);
if (!is_array($input) || empty($input)) {
    sendError('Tidak ada data untuk diupdate', ['body' => 'empty'], 400);
}

// Field yang boleh diupdate
$allowed = ['name','category','brand','price','stock','weight_gram','image_url','description','specifications'];
$sets   = [];
$params = [];
$types  = '';

$allowedCategories = ['Smartphone','Laptop','Tablet','Smartwatch','Headphone','Earbuds','Aksesoris'];

foreach ($allowed as $field) {
    if (!array_key_exists($field, $input)) continue;

    $value = $input[$field];

    if ($field === 'name') {
        $value = trim($value);
        if (strlen($value) < 2 || strlen($value) > 150) sendError('Validasi gagal', ['name' => 'invalid_length'], 400);
        $sets[] = 'name = ?'; $params[] = $value; $types .= 's';
    } elseif ($field === 'category') {
        if (!in_array($value, $allowedCategories, true)) sendError('Validasi gagal', ['category' => 'invalid_value'], 400);
        $sets[] = 'category = ?'; $params[] = $value; $types .= 's';
    } elseif ($field === 'brand') {
        $value = trim($value);
        if (strlen($value) < 1 || strlen($value) > 100) sendError('Validasi gagal', ['brand' => 'invalid_length'], 400);
        $sets[] = 'brand = ?'; $params[] = $value; $types .= 's';
    } elseif ($field === 'price') {
        $value = (int)$value;
        if ($value < 0) sendError('Validasi gagal', ['price' => 'invalid_value'], 400);
        $sets[] = 'price = ?'; $params[] = $value; $types .= 'i';
    } elseif ($field === 'stock') {
        $value = (int)$value;
        if ($value < 0) sendError('Validasi gagal', ['stock' => 'invalid_value'], 400);
        $sets[] = 'stock = ?'; $params[] = $value; $types .= 'i';
    } elseif ($field === 'weight_gram') {
        $validatedWeight = mg_validate_weight_gram($value);
        if ($validatedWeight === false) sendError('Validasi gagal', ['weight_gram' => 'invalid_value'], 400);
        $sets[] = 'weight_gram = ?'; $params[] = $validatedWeight; $types .= 'i';
    } elseif ($field === 'image_url') {
        $normalized = mg_normalize_image_for_storage($value);
        if ($normalized === false) sendError('Validasi gagal', ['image_url' => 'invalid_url'], 400);
        $sets[] = 'image_url = ?'; $params[] = $normalized; $types .= 's';
    } elseif ($field === 'description') {
        $value = trim($value);
        if (strlen($value) > 5000) sendError('Validasi gagal', ['description' => 'too_long'], 400);
        $sets[] = 'description = ?'; $params[] = $value; $types .= 's';
    } elseif ($field === 'specifications') {
        if ($value !== null && !is_array($value)) sendError('Validasi gagal', ['specifications' => 'invalid_type'], 400);
        $sets[] = 'specifications = ?';
        $params[] = $value !== null ? json_encode($value, JSON_UNESCAPED_UNICODE) : null;
        $types .= 's';
    }
}

if (empty($sets)) {
    sendError('Tidak ada field valid untuk diupdate', ['body' => 'no_valid_fields'], 400);
}

$params[] = $id;
$types .= 'i';

$sql = 'UPDATE products SET ' . implode(', ', $sets) . ' WHERE id = ?';
$stmt = $conn->prepare($sql);
$stmt->bind_param($types, ...$params);

if (!$stmt->execute()) {
    sendError('Gagal update produk', ['db' => 'update_failed'], 500);
}
$stmt->close();

// Ambil data terbaru
$stmt = $conn->prepare('SELECT id, name, category, brand, price, stock, weight_gram, image_url, description, specifications FROM products WHERE id = ?');
$stmt->bind_param('i', $id);
$stmt->execute();
$updated = $stmt->get_result()->fetch_assoc();
$stmt->close();

$updated['id']          = (int)$updated['id'];
$updated['price']       = (int)$updated['price'];
$updated['stock']       = (int)$updated['stock'];
$updated['weight_gram'] = (int)$updated['weight_gram'];
$updated['image_url']   = mg_resolve_image_url($updated['image_url'] ?? '');
$updated['specifications'] = $updated['specifications'] ? json_decode($updated['specifications'], true) : new stdClass();

sendResponse(true, 'Produk berhasil diperbarui', $updated, 200);
