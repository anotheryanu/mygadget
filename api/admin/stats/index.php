<?php
// api/admin/stats/index.php - GET /api/admin/stats (Endpoint No. 35, khusus admin, hanya baca)

require_once __DIR__ . '/../../../config/app.php';
require_once __DIR__ . '/../../../config/database.php';
require_once __DIR__ . '/../../../config/response.php';
require_once __DIR__ . '/../../../config/auth.php';
require_once __DIR__ . '/../../../config/orders.php';

$payload = requireAuth('admin');

// Validasi query opsional days (hanya 7 atau 30, default 7)
$days = 7;
if (isset($_GET['days'])) {
    $rawDays = trim((string)$_GET['days']);
    if ($rawDays === '7') {
        $days = 7;
    } elseif ($rawDays === '30') {
        $days = 30;
    } else {
        sendError('Parameter days hanya boleh bernilai 7 atau 30', ['days' => 'invalid'], 400);
    }
}

// Pesanan berpendapatan: dibayar, dikirim, selesai (tidak termasuk menunggu_pembayaran & dibatalkan)
$revenueStatuses = ['dibayar', 'dikirim', 'selesai'];

try {
    // 1. Total user, total produk, dan tanggal hari ini langsung dari server MariaDB (seragam dengan DATE(created_at))
    $metaStmt = $conn->prepare(
        'SELECT (SELECT COUNT(*) FROM users) AS users_total,
                (SELECT COUNT(*) FROM products) AS products_total,
                CURDATE() AS db_today'
    );
    $metaStmt->execute();
    $metaRow       = $metaStmt->get_result()->fetch_assoc();
    $usersTotal    = (int)$metaRow['users_total'];
    $productsTotal = (int)$metaRow['products_total'];
    $dbToday       = (string)$metaRow['db_today'];
    $metaStmt->close();

    // 2. Agregasi pesanan per status & total pendapatan seluruh waktu
    $ordersByStatus = [
        'menunggu_pembayaran' => 0,
        'dibayar'             => 0,
        'dikirim'             => 0,
        'selesai'             => 0,
        'dibatalkan'          => 0,
    ];
    $ordersTotal = 0;
    $revenue     = 0;

    $ordStmt = $conn->prepare(
        'SELECT status, COUNT(*) AS cnt, COALESCE(SUM(total_price), 0) AS sum_price
         FROM orders
         GROUP BY status'
    );
    $ordStmt->execute();
    $ordRes = $ordStmt->get_result();
    while ($row = $ordRes->fetch_assoc()) {
        $st  = (string)$row['status'];
        $cnt = (int)$row['cnt'];
        $sum = (int)$row['sum_price'];
        if (array_key_exists($st, $ordersByStatus)) {
            $ordersByStatus[$st] = $cnt;
        }
        $ordersTotal += $cnt;
        if (in_array($st, $revenueStatuses, true)) {
            $revenue += $sum;
        }
    }
    $ordStmt->close();

    // 3. Total item terjual (hanya pesanan berpendapatan)
    $itemStmt = $conn->prepare(
        "SELECT COALESCE(SUM(oi.quantity), 0) AS items_sold
         FROM order_items oi
         INNER JOIN orders o ON o.id = oi.order_id
         WHERE o.status IN ('dibayar', 'dikirim', 'selesai')"
    );
    $itemStmt->execute();
    $itemsSold = (int)$itemStmt->get_result()->fetch_assoc()['items_sold'];
    $itemStmt->close();

    // 4. Pendapatan & jumlah pesanan berpendapatan harian (berdasarkan DATE(created_at) & CURDATE() MariaDB)
    $offsetDays = $days - 1;
    $dailyMap   = [];
    $dailyStmt  = $conn->prepare(
        "SELECT DATE(created_at) AS order_date,
                COUNT(*) AS orders_count,
                COALESCE(SUM(total_price), 0) AS daily_revenue
         FROM orders
         WHERE status IN ('dibayar', 'dikirim', 'selesai')
           AND DATE(created_at) >= DATE_SUB(CURDATE(), INTERVAL ? DAY)
           AND DATE(created_at) <= CURDATE()
         GROUP BY DATE(created_at)
         ORDER BY order_date ASC"
    );
    $dailyStmt->bind_param('i', $offsetDays);
    $dailyStmt->execute();
    $dailyRes = $dailyStmt->get_result();
    while ($row = $dailyRes->fetch_assoc()) {
        $dKey            = (string)$row['order_date'];
        $dailyMap[$dKey] = [
            'revenue' => (int)$row['daily_revenue'],
            'orders'  => (int)$row['orders_count'],
        ];
    }
    $dailyStmt->close();

    // Susun tepat $days elemen berurutan naik sampai $dbToday (tanpa bergantung zona waktu PHP)
    $daily     = [];
    $utcZone   = new DateTimeZone('UTC');
    $todayDate = DateTimeImmutable::createFromFormat('!Y-m-d', $dbToday, $utcZone);
    for ($i = $offsetDays; $i >= 0; $i--) {
        $dStr    = $todayDate->sub(new DateInterval('P' . $i . 'D'))->format('Y-m-d');
        $entry   = $dailyMap[$dStr] ?? ['revenue' => 0, 'orders' => 0];
        $daily[] = [
            'date'    => $dStr,
            'revenue' => $entry['revenue'],
            'orders'  => $entry['orders'],
        ];
    }

    // 5. Produk terlaris (maks 5, urut quantity_sold DESC lalu revenue DESC, pesanan berpendapatan saja)
    $topProducts = [];
    $topStmt     = $conn->prepare(
        "SELECT oi.product_id,
                MAX(oi.product_name) AS product_name,
                COALESCE(SUM(oi.quantity), 0) AS quantity_sold,
                COALESCE(SUM(oi.quantity * oi.unit_price), 0) AS revenue
         FROM order_items oi
         INNER JOIN orders o ON o.id = oi.order_id
         WHERE o.status IN ('dibayar', 'dikirim', 'selesai')
         GROUP BY oi.product_id, CASE WHEN oi.product_id IS NULL THEN oi.product_name ELSE '' END
         ORDER BY quantity_sold DESC, revenue DESC
         LIMIT 5"
    );
    $topStmt->execute();
    $topRes = $topStmt->get_result();
    while ($row = $topRes->fetch_assoc()) {
        $topProducts[] = [
            'product_id'    => $row['product_id'] !== null ? (int)$row['product_id'] : null,
            'product_name'  => (string)$row['product_name'],
            'quantity_sold' => (int)$row['quantity_sold'],
            'revenue'       => (int)$row['revenue'],
        ];
    }
    $topStmt->close();

    // 6. Produk dengan stok menipis (stock <= 5, maks 10, urut stok naik)
    $lowStock = [];
    $lowStmt  = $conn->prepare(
        'SELECT id, name, stock
         FROM products
         WHERE stock <= 5
         ORDER BY stock ASC, id ASC
         LIMIT 10'
    );
    $lowStmt->execute();
    $lowRes = $lowStmt->get_result();
    while ($row = $lowRes->fetch_assoc()) {
        $lowStock[] = [
            'id'    => (int)$row['id'],
            'name'  => (string)$row['name'],
            'stock' => (int)$row['stock'],
        ];
    }
    $lowStmt->close();

    // 7. Total dana refund yang sudah disetujui (field baru, tidak mengubah revenue)
    $refStmt = $conn->prepare(
        "SELECT COALESCE(SUM(total_refund), 0) AS total_refunded
         FROM refunds
         WHERE status = 'disetujui'"
    );
    $refStmt->execute();
    $totalRefunded = (int)$refStmt->get_result()->fetch_assoc()['total_refunded'];
    $refStmt->close();

    sendResponse(true, 'Statistik penjualan berhasil diambil', [
        'days'         => $days,
        'totals'       => [
            'revenue'          => $revenue,
            'orders_total'     => $ordersTotal,
            'orders_by_status' => $ordersByStatus,
            'items_sold'       => $itemsSold,
            'users_total'      => $usersTotal,
            'products_total'   => $productsTotal,
            'total_refunded'   => $totalRefunded,
        ],
        'daily'        => $daily,
        'top_products' => $topProducts,
        'low_stock'    => $lowStock,
    ], 200);
} catch (Throwable $e) {
    error_log('Admin stats error: ' . $e->getMessage());
    sendError('Gagal memuat statistik penjualan', null, 500);
}
