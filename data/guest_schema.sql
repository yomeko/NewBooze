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
