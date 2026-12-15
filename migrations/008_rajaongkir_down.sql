-- Migrasi 008 (DOWN): Rollback Ongkir Asli RajaOngkir
-- PERINGATAN: Menghapus kolom snapshot RajaOngkir di orders dan tabel rajaongkir_cache.
-- Lebar kolom shipping_courier_code/name sengaja TIDAK dikembalikan (mencegah data terpotong).

DROP TABLE IF EXISTS rajaongkir_cache;

ALTER TABLE orders
  DROP COLUMN IF EXISTS shipping_destination_label,
  DROP COLUMN IF EXISTS shipping_destination_id,
  DROP COLUMN IF EXISTS shipping_source,
  DROP COLUMN IF EXISTS shipping_etd,
  DROP COLUMN IF EXISTS shipping_service;
