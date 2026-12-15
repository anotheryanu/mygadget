<?php
// index.php - Front controller & router

// CORS (untuk development; batasi origin di produksi)
header('Access-Control-Allow-Origin: *');
header('Access-Control-Allow-Methods: GET, POST, PUT, DELETE, OPTIONS');
header('Access-Control-Allow-Headers: Content-Type, Authorization');
if ($_SERVER['REQUEST_METHOD'] === 'OPTIONS') {
    http_response_code(200);
    exit;
}

require_once __DIR__ . '/config/response.php';
require_once __DIR__ . '/config/auth.php';

// Ambil path dari URL
$requestUri = parse_url($_SERVER['REQUEST_URI'], PHP_URL_PATH);
$basePath   = '/mygadget-api';
$path       = str_replace($basePath, '', $requestUri);
$path       = trim($path, '/');
$method     = $_SERVER['REQUEST_METHOD'];

// Routing
$routes = [
    'POST' => [
        'api/register'           => 'api/auth/register.php',
        'api/login'              => 'api/auth/login.php',
        'api/products'                 => 'api/products/store.php',
        'api/products/{id}/reviews'    => 'api/reviews/store.php',
        'api/uploads'                  => 'api/products/upload.php',
        'api/favorites'          => 'api/favorites/store.php',
        'api/cart'               => 'api/cart/store.php',
        'api/orders'                   => 'api/orders/store.php',
        'api/orders/{id}/pay'          => 'api/orders/pay.php',
        'api/orders/{id}/cancel'       => 'api/orders/cancel.php',
        'api/orders/{id}/midtrans'     => 'api/orders/midtrans.php',
        'api/orders/{id}/payment-sync' => 'api/orders/payment_sync.php',
        'api/orders/{id}/complete'     => 'api/orders/complete.php',
        'api/orders/{id}/refunds'      => 'api/orders/refund_store.php',
        'api/refunds/evidence'         => 'api/refunds/evidence.php',
    ],
    'GET' => [
        'api/products'         => 'api/products/index.php',
        'api/favorites'        => 'api/favorites/index.php',
        'api/cart'             => 'api/cart/index.php',
        'api/shipping/options'      => 'api/shipping/options.php',
        'api/shipping/destinations' => 'api/shipping/destinations.php',
        'api/orders'           => 'api/orders/index.php',
        'api/refunds'          => 'api/refunds/index.php',
        'api/admin/orders'     => 'api/admin/orders/index.php',
        'api/admin/refunds'    => 'api/admin/refunds/index.php',
        'api/admin/stats'      => 'api/admin/stats/index.php',
        'api/profile'          => 'api/profile/show.php',
        'api/users'            => 'api/users/index.php',
    ],
    'PUT' => [
        'api/profile'                  => 'api/profile/update.php',
        'api/products/{id}'            => 'api/products/update.php',
        'api/reviews/{id}'             => 'api/reviews/update.php',
        'api/cart/{id}'                => 'api/cart/update.php',
        'api/users/{id}/role'          => 'api/users/update_role.php',
        'api/admin/orders/{id}/status' => 'api/admin/orders/update_status.php',
        'api/admin/refunds/{id}'       => 'api/admin/refunds/update.php',
    ],
    'DELETE' => [
        'api/products/{id}'  => 'api/products/delete.php',
        'api/reviews/{id}'   => 'api/reviews/delete.php',
        'api/favorites/{id}' => 'api/favorites/delete.php',
        'api/cart/{id}'      => 'api/cart/delete.php',
        'api/users/{id}'     => 'api/users/delete.php',
    ],
];

// Tambahkan GET dengan parameter {id}
$routes['GET']['api/products/{id}']         = 'api/products/show.php';
$routes['GET']['api/products/{id}/reviews'] = 'api/reviews/index.php';
$routes['GET']['api/orders/{id}']           = 'api/orders/show.php';
$routes['GET']['api/refunds/{id}']          = 'api/refunds/show.php';

$matched = false;

// 1. Cek exact match
if (isset($routes[$method][$path])) {
    require __DIR__ . '/' . $routes[$method][$path];
    $matched = true;
} else {
    // 2. Cek pola dengan {id}
    foreach ($routes[$method] ?? [] as $route => $file) {
        if (strpos($route, '{id}') === false) continue;

        $pattern = '#^' . preg_replace('/\{id\}/', '(\d+)', $route) . '$#';
        if (preg_match($pattern, $path, $matches)) {
            $_GET['id'] = (int)$matches[1];
            require __DIR__ . '/' . $file;
            $matched = true;
            break;
        }
    }
}

if (!$matched) {
    sendError('Endpoint tidak ditemukan', ['path' => $path, 'method' => $method], 404);
}
