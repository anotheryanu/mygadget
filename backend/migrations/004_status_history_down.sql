-- Migrasi 004 (DOWN): membatalkan tabel riwayat perubahan status pesanan
-- PERINGATAN: menghapus tabel order_status_history beserta seluruh datanya.
DROP TABLE IF EXISTS order_status_history;
