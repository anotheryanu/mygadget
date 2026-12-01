-- Migrasi 004 (UP): Riwayat Perubahan Status Pesanan (Timeline)
-- Menambah tabel order_status_history serta backfill aman untuk pesanan lama.
-- Aman dijalankan ulang (IF NOT EXISTS + INSERT ... WHERE NOT EXISTS).

CREATE TABLE IF NOT EXISTS order_status_history (
  id         INT NOT NULL AUTO_INCREMENT,
  order_id   INT NOT NULL,
  status     ENUM('menunggu_pembayaran','dibayar','dikirim','selesai','dibatalkan') NOT NULL,
  actor_role ENUM('pelanggan','admin','sistem') NOT NULL,
  note       VARCHAR(100) NULL DEFAULT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_osh_order_time_id (order_id, created_at, id),
  CONSTRAINT fk_osh_order
    FOREIGN KEY (order_id) REFERENCES orders (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 1. Backfill status awal: menunggu_pembayaran pada created_at
INSERT INTO order_status_history (order_id, status, actor_role, note, created_at)
SELECT
  o.id,
  'menunggu_pembayaran',
  'pelanggan',
  NULL,
  COALESCE(o.created_at, NOW())
FROM orders o
WHERE NOT EXISTS (
  SELECT 1 FROM order_status_history h
  WHERE h.order_id = o.id AND h.status = 'menunggu_pembayaran'
);

-- 2. Backfill status dibayar (jika paid_at terisi atau status sudah melewati dibayar)
INSERT INTO order_status_history (order_id, status, actor_role, note, created_at)
SELECT
  o.id,
  'dibayar',
  CASE WHEN o.paid_via = 'midtrans' THEN 'sistem' ELSE 'pelanggan' END,
  CASE
    WHEN o.paid_at IS NULL THEN 'Data awal, waktu perkiraan'
    WHEN o.paid_via = 'midtrans' THEN 'Midtrans'
    WHEN o.paid_via = 'simulasi' THEN 'Simulasi'
    ELSE NULL
  END,
  COALESCE(o.paid_at, o.updated_at, o.created_at, NOW())
FROM orders o
WHERE (o.paid_at IS NOT NULL OR o.status IN ('dibayar', 'dikirim', 'selesai'))
  AND NOT EXISTS (
    SELECT 1 FROM order_status_history h
    WHERE h.order_id = o.id AND h.status = 'dibayar'
  );

-- 3. Backfill status dikirim (untuk pesanan yang saat ini dikirim atau selesai)
INSERT INTO order_status_history (order_id, status, actor_role, note, created_at)
SELECT
  o.id,
  'dikirim',
  'admin',
  'Data awal, waktu perkiraan',
  COALESCE(o.updated_at, o.paid_at, o.created_at, NOW())
FROM orders o
WHERE o.status IN ('dikirim', 'selesai')
  AND NOT EXISTS (
    SELECT 1 FROM order_status_history h
    WHERE h.order_id = o.id AND h.status = 'dikirim'
  );

-- 4. Backfill status selesai (untuk pesanan yang saat ini selesai)
INSERT INTO order_status_history (order_id, status, actor_role, note, created_at)
SELECT
  o.id,
  'selesai',
  'admin',
  'Data awal, waktu perkiraan',
  COALESCE(o.updated_at, o.paid_at, o.created_at, NOW())
FROM orders o
WHERE o.status = 'selesai'
  AND NOT EXISTS (
    SELECT 1 FROM order_status_history h
    WHERE h.order_id = o.id AND h.status = 'selesai'
  );

-- 5. Backfill status dibatalkan (untuk pesanan yang saat ini dibatalkan)
INSERT INTO order_status_history (order_id, status, actor_role, note, created_at)
SELECT
  o.id,
  'dibatalkan',
  'pelanggan',
  'Data awal, waktu perkiraan',
  COALESCE(o.updated_at, o.created_at, NOW())
FROM orders o
WHERE o.status = 'dibatalkan'
  AND NOT EXISTS (
    SELECT 1 FROM order_status_history h
    WHERE h.order_id = o.id AND h.status = 'dibatalkan'
  );
