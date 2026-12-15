-- Migrasi 008 (UP): Ongkir Asli RajaOngkir (Revisi 5)
-- Menambah kolom snapshot RajaOngkir pada orders, melebarkan kolom kode/nama kurir,
-- dan membuat tabel cache rajaongkir_cache (cache pencarian tujuan 24 jam).
-- Aman dijalankan ulang (IF NOT EXISTS / MODIFY idempoten). Pesanan lama tetap valid.

-- 1. Lebarkan kode & nama kurir (kode RajaOngkir berformat "<kurir>:<service>", mis. "jne:REG")
ALTER TABLE orders
  MODIFY COLUMN shipping_courier_code VARCHAR(30) NULL DEFAULT NULL,
  MODIFY COLUMN shipping_courier_name VARCHAR(80) NULL DEFAULT NULL;

-- 2. Kolom snapshot layanan, estimasi, sumber tarif, dan tujuan pengiriman
ALTER TABLE orders
  ADD COLUMN IF NOT EXISTS shipping_service           VARCHAR(30)  NULL DEFAULT NULL AFTER shipping_courier_name,
  ADD COLUMN IF NOT EXISTS shipping_etd               VARCHAR(40)  NULL DEFAULT NULL AFTER shipping_service,
  ADD COLUMN IF NOT EXISTS shipping_source            ENUM('rajaongkir','simulasi') NOT NULL DEFAULT 'simulasi' AFTER shipping_etd,
  ADD COLUMN IF NOT EXISTS shipping_destination_id    INT          NULL DEFAULT NULL AFTER shipping_source,
  ADD COLUMN IF NOT EXISTS shipping_destination_label VARCHAR(255) NULL DEFAULT NULL AFTER shipping_destination_id;

-- 3. Cache pencarian tujuan RajaOngkir (ongkir TIDAK di-cache)
CREATE TABLE IF NOT EXISTS rajaongkir_cache (
  cache_key  VARCHAR(120) NOT NULL,
  payload    MEDIUMTEXT   NOT NULL,
  expires_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  created_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (cache_key),
  KEY idx_rajaongkir_cache_expires (expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
