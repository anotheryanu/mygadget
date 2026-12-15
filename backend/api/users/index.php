<?php
// api/users/index.php - GET /api/users (admin)

require_once __DIR__ . '/../../config/database.php';
require_once __DIR__ . '/../../config/response.php';
require_once __DIR__ . '/../../config/auth.php';

$payload = requireAuth('admin');

$page  = max(1, (int)($_GET['page'] ?? 1));
$limit = min(100, max(1, (int)($_GET['limit'] ?? 20)));
$offset = ($page - 1) * $limit;

$search = trim($_GET['search'] ?? '');
$role   = trim($_GET['role'] ?? '');

$where = [];
$params = [];
$types = '';

if ($search !== '') {
    $where[] = '(name LIKE ? OR email LIKE ?)';
    $like = '%' . $search . '%';
    $params[] = $like;
    $params[] = $like;
    $types .= 'ss';
}

if ($role !== '') {
    if (!in_array($role, ['user', 'admin'], true)) {
        sendError('Role tidak valid', ['role' => 'invalid'], 400);
    }
    $where[] = 'role = ?';
    $params[] = $role;
    $types .= 's';
}

$whereSql = $where ? 'WHERE ' . implode(' AND ', $where) : '';

$stmt = $conn->prepare("SELECT COUNT(*) AS total FROM users $whereSql");
if ($params) $stmt->bind_param($types, ...$params);
$stmt->execute();
$total = (int)$stmt->get_result()->fetch_assoc()['total'];
$stmt->close();

$params[] = $limit;
$params[] = $offset;
$types .= 'ii';

$stmt = $conn->prepare(
    "SELECT id, name, email, role, created_at FROM users
     $whereSql ORDER BY created_at DESC LIMIT ? OFFSET ?"
);
$stmt->bind_param($types, ...$params);
$stmt->execute();
$result = $stmt->get_result();

$users = [];
while ($row = $result->fetch_assoc()) {
    $row['id'] = (int)$row['id'];
    $users[] = $row;
}
$stmt->close();

http_response_code(200);
header('Content-Type: application/json');
echo json_encode([
    'status'  => true,
    'message' => 'Daftar pengguna berhasil diambil',
    'data'    => $users,
    'meta'    => [
        'page'        => $page,
        'limit'       => $limit,
        'total'       => $total,
        'total_pages' => (int)ceil($total / $limit),
    ],
], JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
exit;
