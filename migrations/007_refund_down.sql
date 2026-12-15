-- Migrasi 007 (DOWN): Rollback Fitur Refund per Produk
-- PERINGATAN: Menghapus tabel refund_items dan refunds beserta seluruh datanya.

DROP TABLE IF EXISTS refund_items;
DROP TABLE IF EXISTS refunds;
