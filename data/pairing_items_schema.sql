-- 既存DBを選択し、バックアップを確認してから実行する。既存の銘柄・料理例は変更しない。
SET NAMES utf8mb4;

-- 会員向け「おつまみ・酒器」の追加掲載分。銘柄別の料理例とは独立して管理する。
CREATE TABLE IF NOT EXISTS pairing_items (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  category VARCHAR(8) NOT NULL CHECK (category IN ('SNACK', 'VESSEL')),
  name VARCHAR(100) NOT NULL,
  description VARCHAR(500) NOT NULL,
  reference_url VARCHAR(1000) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_pairing_category_name (category, name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
