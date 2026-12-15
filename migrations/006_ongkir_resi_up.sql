-- Migrasi 006 (UP): Simulasi Ongkos Kirim & Nomor Resi Pengiriman (Revisi 1)
-- Menambah tabel couriers, kolom weight_gram pada products, serta kolom ongkir & resi pada orders.
-- Aman dijalankan ulang (IF NOT EXISTS / INSERT IGNORE).

-- 1. Tabel kurir simulasi (snapshot disalin ke orders saat checkout)
CREATE TABLE IF NOT EXISTS couriers (
  id            INT NOT NULL AUTO_INCREMENT,
  code          VARCHAR(20) NOT NULL,
  name          VARCHAR(50) NOT NULL,
  base_fee      BIGINT NOT NULL,
  per_kg_fee    BIGINT NOT NULL,
  estimate_days VARCHAR(20) NOT NULL,
  is_active     TINYINT(1) NOT NULL DEFAULT 1,
  PRIMARY KEY (id),
  UNIQUE KEY uq_couriers_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Seed 3 kurir simulasi (idempoten)
INSERT IGNORE INTO couriers (code, name, base_fee, per_kg_fee, estimate_days, is_active) VALUES
  ('jne',     'JNE Reguler',     10000, 4000, '2-3 hari', 1),
  ('jnt',     'J&T Express',      9000, 3500, '2-4 hari', 1),
  ('sicepat', 'SiCepat Reguler',  8000, 3000, '3-5 hari', 1);

-- 2. Tambah berat produk (gram) pada tabel products
ALTER TABLE products
  ADD COLUMN IF NOT EXISTS weight_gram INT NOT NULL DEFAULT 500 AFTER stock;

ALTER TABLE products
  ADD CONSTRAINT IF NOT EXISTS chk_products_weight_gram
    CHECK (weight_gram BETWEEN 1 AND 100000);

-- Isi berat realistis untuk produk yang sudah ada berdasarkan kategori (hanya yang masih default 500)
UPDATE products
SET weight_gram = CASE category
  WHEN 'Smartphone' THEN 250
  WHEN 'Laptop'     THEN 1500
  WHEN 'Tablet'     THEN 600
  WHEN 'Smartwatch' THEN 100
  WHEN 'Headphone'  THEN 300
  WHEN 'Earbuds'    THEN 100
  WHEN 'Aksesoris'  THEN 300
  ELSE weight_gram
END
WHERE weight_gram = 500;

-- 3. Tambah kolom snapshot ongkir & resi pada tabel orders
ALTER TABLE orders
  ADD COLUMN IF NOT EXISTS subtotal              BIGINT NOT NULL DEFAULT 0 AFTER total_price,
  ADD COLUMN IF NOT EXISTS shipping_cost         BIGINT NOT NULL DEFAULT 0 AFTER subtotal,
  ADD COLUMN IF NOT EXISTS shipping_courier_code VARCHAR(20) NULL DEFAULT NULL AFTER shipping_cost,
  ADD COLUMN IF NOT EXISTS shipping_courier_name VARCHAR(50) NULL DEFAULT NULL AFTER shipping_courier_code,
  ADD COLUMN IF NOT EXISTS total_weight_gram     INT NOT NULL DEFAULT 0 AFTER shipping_courier_name,
  ADD COLUMN IF NOT EXISTS tracking_number       VARCHAR(40) NULL DEFAULT NULL AFTER total_weight_gram,
  ADD COLUMN IF NOT EXISTS shipped_at            TIMESTAMP NULL DEFAULT NULL AFTER tracking_number;

ALTER TABLE orders
  ADD KEY IF NOT EXISTS idx_orders_tracking_number (tracking_number);

-- Backfill pesanan lama (sebelum migrasi 006): subtotal = total_price, ongkir 0
UPDATE orders
SET subtotal = total_price
WHERE subtotal = 0 AND total_price > 0 AND shipping_cost = 0;
