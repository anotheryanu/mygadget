-- Migrasi 006 (DOWN): Rollback Simulasi Ongkos Kirim & Nomor Resi Pengiriman
-- PERINGATAN: Menghapus kolom ongkir/resi di orders, weight_gram di products, dan tabel couriers.

ALTER TABLE orders
  DROP INDEX IF EXISTS idx_orders_tracking_number,
  DROP COLUMN IF EXISTS shipped_at,
  DROP COLUMN IF EXISTS tracking_number,
  DROP COLUMN IF EXISTS total_weight_gram,
  DROP COLUMN IF EXISTS shipping_courier_name,
  DROP COLUMN IF EXISTS shipping_courier_code,
  DROP COLUMN IF EXISTS shipping_cost,
  DROP COLUMN IF EXISTS subtotal;

ALTER TABLE products
  DROP CONSTRAINT IF EXISTS chk_products_weight_gram,
  DROP COLUMN IF EXISTS weight_gram;

DROP TABLE IF EXISTS couriers;
