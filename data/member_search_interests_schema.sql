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
