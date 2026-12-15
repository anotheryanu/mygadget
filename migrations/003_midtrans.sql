-- Migrasi 003 (UP): Integrasi Pembayaran Midtrans Snap (Sandbox)
-- Menambah 4 kolom opsional (NULL) pada tabel orders di database mygadget.
-- Aman dijalankan ulang (IF NOT EXISTS pada MariaDB 10.0.2+).

ALTER TABLE orders
  ADD COLUMN IF NOT EXISTS midtrans_order_id VARCHAR(50) NULL DEFAULT NULL AFTER paid_at,
  ADD COLUMN IF NOT EXISTS midtrans_redirect_url VARCHAR(500) NULL DEFAULT NULL AFTER midtrans_order_id,
  ADD COLUMN IF NOT EXISTS midtrans_created_at DATETIME NULL DEFAULT NULL AFTER midtrans_redirect_url,
  ADD COLUMN IF NOT EXISTS paid_via ENUM('simulasi','midtrans') NULL DEFAULT NULL AFTER midtrans_created_at;

ALTER TABLE orders
  ADD UNIQUE KEY IF NOT EXISTS uq_orders_midtrans_id (midtrans_order_id);

-- ============================================================================
-- Cara Rollback (jalankan manual HANYA jika ingin membatalkan migrasi 003):
-- PERINGATAN: data midtrans_order_id, midtrans_redirect_url,
-- midtrans_created_at, dan paid_via akan ikut terhapus.
--
-- ALTER TABLE orders
--   DROP INDEX IF EXISTS uq_orders_midtrans_id,
--   DROP COLUMN IF EXISTS paid_via,
--   DROP COLUMN IF EXISTS midtrans_created_at,
--   DROP COLUMN IF EXISTS midtrans_redirect_url,
--   DROP COLUMN IF EXISTS midtrans_order_id;
-- ============================================================================
