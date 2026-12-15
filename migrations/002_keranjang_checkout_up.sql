-- Migrasi 002 (UP): Keranjang Belanja & Checkout MyGadget
-- Menambah 3 tabel: cart_items, orders, order_items (database mygadget)
-- Aman dijalankan ulang (IF NOT EXISTS), tidak mengubah tabel lama.

CREATE TABLE IF NOT EXISTS cart_items (
  id          INT NOT NULL AUTO_INCREMENT,
  user_id     INT NOT NULL,
  product_id  INT NOT NULL,
  quantity    INT NOT NULL DEFAULT 1,
  created_at  TIMESTAMP NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at  TIMESTAMP NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uq_cart_user_product (user_id, product_id),
  KEY idx_cart_product (product_id),
  CONSTRAINT fk_cart_user
    FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
  CONSTRAINT fk_cart_product
    FOREIGN KEY (product_id) REFERENCES products (id) ON DELETE CASCADE,
  CONSTRAINT chk_cart_quantity CHECK (quantity >= 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS orders (
  id               INT NOT NULL AUTO_INCREMENT,
  order_code       VARCHAR(30) NOT NULL,
  user_id          INT NOT NULL,
  total_price      BIGINT NOT NULL DEFAULT 0,
  payment_method   ENUM('transfer_bank','e_wallet','cod') NOT NULL,
  status           ENUM('menunggu_pembayaran','dibayar','dikirim','selesai','dibatalkan')
                   NOT NULL DEFAULT 'menunggu_pembayaran',
  recipient_name   VARCHAR(100) NOT NULL,
  recipient_phone  VARCHAR(20) NOT NULL,
  shipping_address TEXT NOT NULL,
  paid_at          TIMESTAMP NULL DEFAULT NULL,
  created_at       TIMESTAMP NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at       TIMESTAMP NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uq_orders_code (order_code),
  KEY idx_orders_user (user_id),
  KEY idx_orders_status (status),
  CONSTRAINT fk_orders_user
    FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS order_items (
  id            INT NOT NULL AUTO_INCREMENT,
  order_id      INT NOT NULL,
  product_id    INT NULL DEFAULT NULL,
  product_name  VARCHAR(150) NOT NULL,
  unit_price    BIGINT NOT NULL,
  quantity      INT NOT NULL,
  image_url     TEXT NULL,
  PRIMARY KEY (id),
  KEY idx_order_items_order (order_id),
  KEY idx_order_items_product (product_id),
  CONSTRAINT fk_order_items_order
    FOREIGN KEY (order_id) REFERENCES orders (id) ON DELETE CASCADE,
  CONSTRAINT fk_order_items_product
    FOREIGN KEY (product_id) REFERENCES products (id) ON DELETE SET NULL,
  CONSTRAINT chk_order_items_quantity CHECK (quantity >= 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
