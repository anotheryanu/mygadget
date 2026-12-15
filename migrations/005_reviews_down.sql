-- Migrasi 005 (DOWN): membatalkan tabel ulasan produk
-- PERINGATAN: menghapus tabel reviews beserta seluruh ulasan pengguna.
DROP TABLE IF EXISTS reviews;
