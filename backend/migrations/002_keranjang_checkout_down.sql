-- Migrasi 002 (DOWN): membatalkan Keranjang & Checkout
-- PERINGATAN: menghapus tabel order_items, orders, cart_items beserta datanya.
-- Urutan penting: tabel anak dulu, baru tabel induk.
DROP TABLE IF EXISTS order_items;
DROP TABLE IF EXISTS orders;
DROP TABLE IF EXISTS cart_items;
