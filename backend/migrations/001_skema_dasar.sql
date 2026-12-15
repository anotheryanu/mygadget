-- Migrasi 001 (UP): Skema Dasar MyGadget
-- Membuat 3 tabel inti: users, products, dan favorites (database mygadget).
-- Struktur diambil dari SHOW CREATE TABLE pada database aktual: tanpa data dan
-- tanpa opsi nilai awal AUTO_INCREMENT (kolom id tetap AUTO_INCREMENT).
-- Aman dijalankan ulang (IF NOT EXISTS).
-- Urutan pembuatan: users -> products -> favorites, karena favorites memiliki
-- foreign key ke users dan products. Jalankan sebelum migrasi 002-008.

CREATE TABLE IF NOT EXISTS users (
  id          INT NOT NULL AUTO_INCREMENT,
  name        VARCHAR(100) NOT NULL,
  email       VARCHAR(150) NOT NULL,
  password    VARCHAR(255) NOT NULL,
  role        ENUM('user','admin') NOT NULL DEFAULT 'user',
  created_at  TIMESTAMP NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY email (email)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS products (
  id              INT NOT NULL AUTO_INCREMENT,
  name            VARCHAR(150) NOT NULL,
  category        VARCHAR(100) NOT NULL,
  brand           VARCHAR(100) NOT NULL,
  price           BIGINT NOT NULL DEFAULT 0,
  stock           INT NOT NULL DEFAULT 0,
  weight_gram     INT NOT NULL DEFAULT 500,
  image_url       TEXT DEFAULT NULL,
  description     TEXT DEFAULT NULL,
  specifications  LONGTEXT CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL
                  CHECK (json_valid(specifications)),
  created_at      TIMESTAMP NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_products_category (category),
  KEY idx_products_brand (brand),
  KEY idx_products_price (price),
  CONSTRAINT chk_products_weight_gram CHECK (weight_gram BETWEEN 1 AND 100000)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS favorites (
  id          INT NOT NULL AUTO_INCREMENT,
  user_id     INT NOT NULL,
  product_id  INT NOT NULL,
  created_at  TIMESTAMP NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uq_fav_user_product (user_id, product_id),
  KEY fk_fav_product (product_id),
  KEY idx_fav_user (user_id),
  CONSTRAINT fk_fav_product
    FOREIGN KEY (product_id) REFERENCES products (id) ON DELETE CASCADE,
  CONSTRAINT fk_fav_user
    FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
