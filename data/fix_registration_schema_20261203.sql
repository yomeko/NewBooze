-- 一升の出会い：登録・ゲスト機能で不足するテーブルの追加
-- 作成日：2026-12-03
-- 対象：issho_no_deai（現行のローカル接続先）
-- 実行前に対象DBとバックアップを確認する。
-- 会員・銘柄の行を更新・削除せず、不足する7テーブルだけを作成する。
-- IF NOT EXISTS は既存テーブルの列や制約を修正しない。
-- MySQL/MariaDBのDDLは暗黙コミットされる。途中エラー時は原因を確認して再実行する。
-- SMTPの証明書エラーはこのSQLとは別に修正が必要。

USE `issho_no_deai`;
SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 1;

-- 外部キー参照元：users.id / sake.id / tags.id は BIGINT UNSIGNED、InnoDB。
-- 既存の正式な差分SQLと同じ定義を使用する。

-- 既存の接続先スキーマを選択して適用する。既存の会員・カタログ行を変更しない。

CREATE TABLE IF NOT EXISTS guest_sessions (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  token_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  expires_at DATETIME(6) NOT NULL,
  measurable BOOLEAN NOT NULL,
  started_on DATE NULL,
  offer_shown BOOLEAN NOT NULL DEFAULT FALSE,
  signup_started BOOLEAN NOT NULL DEFAULT FALSE,
  registered BOOLEAN NOT NULL DEFAULT FALSE,
  PRIMARY KEY (id),
  UNIQUE KEY uk_guest_sessions_token_hash (token_hash),
  KEY idx_guest_sessions_expiry (expires_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS guest_diagnoses (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  guest_id BIGINT UNSIGNED NOT NULL,
  taken_at DATETIME(6) NOT NULL,
  choices_json TEXT NOT NULL,
  scores_json TEXT NOT NULL,
  PRIMARY KEY (id),
  KEY idx_guest_diagnoses_latest (guest_id, taken_at, id),
  CONSTRAINT fk_guest_diagnoses_guest FOREIGN KEY (guest_id) REFERENCES guest_sessions(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS guest_favorites (
  guest_id BIGINT UNSIGNED NOT NULL,
  sake_id BIGINT UNSIGNED NOT NULL,
  created_at DATETIME(6) NOT NULL,
  PRIMARY KEY (guest_id, sake_id),
  KEY idx_guest_favorites_latest (guest_id, created_at, sake_id),
  CONSTRAINT fk_guest_favorites_guest FOREIGN KEY (guest_id) REFERENCES guest_sessions(id) ON DELETE CASCADE,
  CONSTRAINT fk_guest_favorites_sake FOREIGN KEY (sake_id) REFERENCES sake(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS guest_search_interests (
  guest_id BIGINT UNSIGNED NOT NULL,
  tag_id BIGINT UNSIGNED NOT NULL,
  seen_on DATE NOT NULL,
  PRIMARY KEY (guest_id, tag_id),
  KEY idx_guest_search_interests_age (seen_on),
  CONSTRAINT fk_guest_search_interests_guest FOREIGN KEY (guest_id) REFERENCES guest_sessions(id) ON DELETE CASCADE,
  CONSTRAINT fk_guest_search_interests_tag FOREIGN KEY (tag_id) REFERENCES tags(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS guest_signup_links (
  user_id BIGINT UNSIGNED NOT NULL,
  guest_id BIGINT UNSIGNED NOT NULL,
  PRIMARY KEY (user_id),
  CONSTRAINT fk_guest_signup_links_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
  CONSTRAINT fk_guest_signup_links_guest FOREIGN KEY (guest_id) REFERENCES guest_sessions(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 古いゲスト行から初回利用日ごとに集計した件数。個別のIDや行動内容を含まない。
CREATE TABLE IF NOT EXISTS guest_funnel_daily (
  started_on DATE NOT NULL,
  started BIGINT UNSIGNED NOT NULL,
  offer_shown BIGINT UNSIGNED NOT NULL,
  signup_started BIGINT UNSIGNED NOT NULL,
  registered BIGINT UNSIGNED NOT NULL,
  transferred BIGINT UNSIGNED NOT NULL,
  PRIMARY KEY (started_on)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 既存DBに会員の検索タグの最終利用日を追加する。事前に接続先を確認する。
CREATE TABLE IF NOT EXISTS member_search_interests (
  user_id BIGINT UNSIGNED NOT NULL,
  tag_id BIGINT UNSIGNED NOT NULL,
  seen_on DATE NOT NULL,
  PRIMARY KEY (user_id, tag_id),
  KEY idx_member_search_interests_tag (tag_id),
  KEY idx_member_search_interests_seen (seen_on),
  CONSTRAINT fk_member_search_interests_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
  CONSTRAINT fk_member_search_interests_tag FOREIGN KEY (tag_id) REFERENCES tags(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 実行結果の確認：7行すべてが「作成済み」になること。
SELECT expected.table_name,
       CASE WHEN actual.table_name IS NULL THEN '未作成' ELSE '作成済み' END AS status
FROM (
  SELECT 'guest_sessions' AS table_name
  UNION ALL SELECT 'guest_diagnoses'
  UNION ALL SELECT 'guest_favorites'
  UNION ALL SELECT 'guest_search_interests'
  UNION ALL SELECT 'guest_signup_links'
  UNION ALL SELECT 'guest_funnel_daily'
  UNION ALL SELECT 'member_search_interests'
) AS expected
LEFT JOIN information_schema.tables AS actual
  ON actual.table_schema = DATABASE()
 AND actual.table_name = expected.table_name
ORDER BY expected.table_name;
