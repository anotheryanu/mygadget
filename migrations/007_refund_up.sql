-- Migrasi 007 (UP): Fitur Refund per Produk (Revisi 3)
-- Menambah 2 tabel: refunds dan refund_items pada database mygadget.
-- Aman dijalankan ulang (IF NOT EXISTS), tidak mengubah tabel lama.

CREATE TABLE IF NOT EXISTS refunds (
  id              INT NOT NULL AUTO_INCREMENT,
  refund_code     VARCHAR(30) NOT NULL,
  order_id        INT NOT NULL,
  user_id         INT NOT NULL,
  status          ENUM('diajukan','disetujui','ditolak') NOT NULL DEFAULT 'diajukan',
  reason          ENUM('cacat_produk','rusak_pengiriman','salah_barang','lainnya') NOT NULL,
  description     TEXT NOT NULL,
  evidence_url    VARCHAR(255) NOT NULL,
  items_amount    BIGINT NOT NULL,
  shipping_refund BIGINT NOT NULL DEFAULT 0,
  total_refund    BIGINT NOT NULL,
  admin_note      VARCHAR(500) NULL DEFAULT NULL,
  processed_by    INT NULL DEFAULT NULL,
  processed_at    TIMESTAMP NULL DEFAULT NULL,
  created_at      TIMESTAMP NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at      TIMESTAMP NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uq_refunds_code (refund_code),
  KEY idx_refunds_order (order_id),
  KEY idx_refunds_user (user_id),
  KEY idx_refunds_status (status),
  KEY idx_refunds_processed_by (processed_by),
  CONSTRAINT fk_refunds_order
    FOREIGN KEY (order_id) REFERENCES orders (id) ON DELETE CASCADE,
  CONSTRAINT fk_refunds_user
    FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
  CONSTRAINT fk_refunds_processed_by
    FOREIGN KEY (processed_by) REFERENCES users (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS refund_items (
  id            INT NOT NULL AUTO_INCREMENT,
  refund_id     INT NOT NULL,
  order_item_id INT NOT NULL,
  quantity      INT NOT NULL,
  unit_price    BIGINT NOT NULL,
  amount        BIGINT NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_refund_items_refund_order_item (refund_id, order_item_id),
  KEY idx_refund_items_order_item (order_item_id),
  CONSTRAINT fk_refund_items_refund
    FOREIGN KEY (refund_id) REFERENCES refunds (id) ON DELETE CASCADE,
  CONSTRAINT fk_refund_items_order_item
    FOREIGN KEY (order_item_id) REFERENCES order_items (id) ON DELETE CASCADE,
  CONSTRAINT chk_refund_items_quantity CHECK (quantity >= 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
