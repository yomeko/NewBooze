-- 簡単診断と追加診断を含む。旧版の追加分岐は不要。
-- 一升の出会い：既存DBを残して、新しいDBを作成する。
-- 同名DBが存在する場合はエラーで停止する。mysql --force は使用しない。
-- 既存DBに対するDROP/ALTER/UPDATEは行わない。
SET NAMES utf8mb4;
SET time_zone = '+09:00';

CREATE DATABASE `issho_no_deai`
  CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;
USE `issho_no_deai`;

SET FOREIGN_KEY_CHECKS = 1;

-- ---------- Master tables ----------

CREATE TABLE `users` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `name` VARCHAR(50) NOT NULL,
  `email` VARCHAR(255) NOT NULL,
  `password_hash` VARCHAR(255) NOT NULL,
  `admin` TINYINT(1) NOT NULL DEFAULT 0,
  `temporary_password` TINYINT(1) NOT NULL DEFAULT 0,
  `email_verified` TINYINT(1) NOT NULL DEFAULT 1,
  `email_verification_hash` VARCHAR(64) NULL UNIQUE,
  `email_verification_expires_at` DATETIME NULL,
  `email_verification_sent_at` DATETIME NULL,
  `password_reset_hash` VARCHAR(64) NULL,
  `password_reset_expires_at` DATETIME NULL,
  `password_reset_sent_at` DATETIME NULL,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_users_email` (`email`),
  UNIQUE KEY `uk_users_password_reset_hash` (`password_reset_hash`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 対象DBを選択してから適用。パスキーは一般会員ごとに1件。端末の秘密鍵は保存しない。
CREATE TABLE IF NOT EXISTS user_passkeys (
  user_id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
  user_handle BINARY(32) NOT NULL UNIQUE,
  credential_id VARBINARY(1023) NOT NULL UNIQUE,
  public_key BLOB NOT NULL,
  sign_count BIGINT UNSIGNED NOT NULL,
  account_version BINARY(32) NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_passkey_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE `breweries` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `name` VARCHAR(100) NOT NULL,
  `prefecture` VARCHAR(50) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_breweries_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `sake_types` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `name` VARCHAR(50) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_sake_types_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `tags` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `name` VARCHAR(50) NOT NULL,
  `category` VARCHAR(30) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_tags_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `diagnosis_questions` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `question_text` VARCHAR(255) NOT NULL,
  `sort_order` INT NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_diagnosis_questions_text` (`question_text`),
  UNIQUE KEY `uk_diagnosis_questions_sort` (`sort_order`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------- Tables depending on master tables ----------

CREATE TABLE `sake` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `brewery_id` BIGINT UNSIGNED DEFAULT NULL,
  `sake_type_id` BIGINT UNSIGNED NOT NULL,
  `name` VARCHAR(100) NOT NULL,
  `region` VARCHAR(50) DEFAULT NULL,
  `abv` DECIMAL(4,1) DEFAULT NULL COMMENT 'アルコール度数(%)',
  `price` INT UNSIGNED DEFAULT NULL COMMENT '価格(円)',
  `description` TEXT DEFAULT NULL,
  `image_url` VARCHAR(255) DEFAULT NULL,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_sake_name` (`name`),
  KEY `idx_sake_brewery` (`brewery_id`),
  KEY `idx_sake_type` (`sake_type_id`),
  CONSTRAINT `fk_sake_brewery`
    FOREIGN KEY (`brewery_id`) REFERENCES `breweries` (`id`) ON DELETE SET NULL,
  CONSTRAINT `fk_sake_type`
    FOREIGN KEY (`sake_type_id`) REFERENCES `sake_types` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS sake_page_details (
  sake_id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
  detail_json LONGTEXT NOT NULL,
  CONSTRAINT fk_sake_page_details FOREIGN KEY (sake_id) REFERENCES sake(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 公式サイトへの遷移数。タグの変更後も遷移時点の属性ごとの件数を保持する。
CREATE TABLE IF NOT EXISTS analytics_sake_clicks (
  sake_id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
  click_count BIGINT UNSIGNED NOT NULL DEFAULT 0,
  CONSTRAINT fk_analytics_sake_clicks_sake FOREIGN KEY (sake_id) REFERENCES sake(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS analytics_tag_clicks (
  tag_id BIGINT UNSIGNED NOT NULL,
  sake_id BIGINT UNSIGNED NOT NULL,
  click_count BIGINT UNSIGNED NOT NULL DEFAULT 0,
  PRIMARY KEY (tag_id, sake_id),
  KEY idx_analytics_tag_clicks_sake (sake_id),
  CONSTRAINT fk_analytics_tag_clicks_tag FOREIGN KEY (tag_id) REFERENCES tags(id) ON DELETE CASCADE,
  CONSTRAINT fk_analytics_tag_clicks_sake FOREIGN KEY (sake_id) REFERENCES sake(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 日本時間の日別PV。会員ID・IP・クエリー文字列などの個人情報を保存しない。
CREATE TABLE IF NOT EXISTS analytics_page_views (
  view_date DATE NOT NULL,
  page_path VARCHAR(255) NOT NULL,
  view_count BIGINT UNSIGNED NOT NULL DEFAULT 0,
  PRIMARY KEY (view_date, page_path)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `diagnosis_choices` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `question_id` BIGINT UNSIGNED NOT NULL,
  `choice_text` VARCHAR(255) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_diagnosis_choice` (`question_id`, `choice_text`),
  CONSTRAINT `fk_diagnosis_choice_question`
    FOREIGN KEY (`question_id`) REFERENCES `diagnosis_questions` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `diagnosis_sessions` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `user_id` BIGINT UNSIGNED NOT NULL,
  `taken_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_diagnosis_sessions_user` (`user_id`),
  CONSTRAINT `fk_diagnosis_session_user`
    FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `drink_posts` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `user_id` BIGINT UNSIGNED NOT NULL,
  `sake_name` VARCHAR(100) NOT NULL,
  `comment` VARCHAR(500) DEFAULT NULL,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_drink_posts_user` (`user_id`),
  CONSTRAINT `fk_drink_post_user`
    FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `user_profile_images` (
  `user_id` BIGINT UNSIGNED NOT NULL,
  `image_data` MEDIUMBLOB NOT NULL,
  `content_type` VARCHAR(50) NOT NULL,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `position_x` INT NOT NULL DEFAULT 50,
  `position_y` INT NOT NULL DEFAULT 50,
  `zoom` INT NOT NULL DEFAULT 100,
  PRIMARY KEY (`user_id`),
  CONSTRAINT `fk_user_profile_image_user`
    FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------- Junction and activity tables ----------

CREATE TABLE `choice_tags` (
  `choice_id` BIGINT UNSIGNED NOT NULL,
  `tag_id` BIGINT UNSIGNED NOT NULL,
  `weight` TINYINT UNSIGNED NOT NULL DEFAULT 1,
  PRIMARY KEY (`choice_id`, `tag_id`),
  KEY `idx_choice_tags_tag` (`tag_id`),
  CONSTRAINT `fk_choice_tags_choice`
    FOREIGN KEY (`choice_id`) REFERENCES `diagnosis_choices` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_choice_tags_tag`
    FOREIGN KEY (`tag_id`) REFERENCES `tags` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `diagnosis_answers` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `session_id` BIGINT UNSIGNED NOT NULL,
  `question_id` BIGINT UNSIGNED NOT NULL,
  `choice_id` BIGINT UNSIGNED NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_diagnosis_answer_session_question` (`session_id`, `question_id`),
  KEY `idx_diagnosis_answers_question` (`question_id`),
  KEY `idx_diagnosis_answers_choice` (`choice_id`),
  CONSTRAINT `fk_diagnosis_answer_session`
    FOREIGN KEY (`session_id`) REFERENCES `diagnosis_sessions` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_diagnosis_answer_question`
    FOREIGN KEY (`question_id`) REFERENCES `diagnosis_questions` (`id`),
  CONSTRAINT `fk_diagnosis_answer_choice`
    FOREIGN KEY (`choice_id`) REFERENCES `diagnosis_choices` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `drink_post_likes` (
  `user_id` BIGINT UNSIGNED NOT NULL,
  `post_id` BIGINT UNSIGNED NOT NULL,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`user_id`, `post_id`),
  KEY `idx_drink_post_likes_post` (`post_id`),
  CONSTRAINT `fk_drink_post_like_user`
    FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_drink_post_like_post`
    FOREIGN KEY (`post_id`) REFERENCES `drink_posts` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `drink_post_reports` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `reporter_id` BIGINT UNSIGNED NOT NULL,
  `post_id` BIGINT UNSIGNED NOT NULL,
  `reason` VARCHAR(30) NOT NULL,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_drink_post_reporter` (`reporter_id`, `post_id`),
  KEY `idx_drink_post_reports_post` (`post_id`),
  CONSTRAINT `fk_drink_post_report_user`
    FOREIGN KEY (`reporter_id`) REFERENCES `users` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_drink_post_report_post`
    FOREIGN KEY (`post_id`) REFERENCES `drink_posts` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `favorites` (
  `user_id` BIGINT UNSIGNED NOT NULL,
  `sake_id` BIGINT UNSIGNED NOT NULL,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`user_id`, `sake_id`),
  KEY `idx_favorites_sake` (`sake_id`),
  CONSTRAINT `fk_favorite_user`
    FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_favorite_sake`
    FOREIGN KEY (`sake_id`) REFERENCES `sake` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `sake_tags` (
  `sake_id` BIGINT UNSIGNED NOT NULL,
  `tag_id` BIGINT UNSIGNED NOT NULL,
  `score` TINYINT UNSIGNED NOT NULL DEFAULT 3,
  PRIMARY KEY (`sake_id`, `tag_id`),
  KEY `idx_sake_tags_tag` (`tag_id`),
  CONSTRAINT `fk_sake_tags_sake`
    FOREIGN KEY (`sake_id`) REFERENCES `sake` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_sake_tags_tag`
    FOREIGN KEY (`tag_id`) REFERENCES `tags` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `user_preferences` (
  `user_id` BIGINT UNSIGNED NOT NULL,
  `tag_id` BIGINT UNSIGNED NOT NULL,
  `score` INT NOT NULL DEFAULT 0,
  PRIMARY KEY (`user_id`, `tag_id`),
  KEY `idx_user_preferences_tag` (`tag_id`),
  CONSTRAINT `fk_user_preference_user`
    FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_user_preference_tag`
    FOREIGN KEY (`tag_id`) REFERENCES `tags` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE sake_reviews (
  user_id BIGINT UNSIGNED NOT NULL,
  sake_id BIGINT UNSIGNED NOT NULL,
  published BOOLEAN NOT NULL DEFAULT FALSE,
  rating TINYINT UNSIGNED NOT NULL,
  comment VARCHAR(500) NOT NULL DEFAULT '',
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (user_id, sake_id),
  KEY idx_reviews_public (sake_id, published, updated_at, user_id),
  CONSTRAINT fk_sake_reviews_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
  CONSTRAINT fk_sake_reviews_sake FOREIGN KEY (sake_id) REFERENCES sake(id) ON DELETE CASCADE,
  CONSTRAINT chk_sake_reviews_rating CHECK (rating BETWEEN 1 AND 5)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------- Guest access and research measurements ----------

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

-- 利用後アンケート。回答者情報や診断結果への参照は持たない。
CREATE TABLE IF NOT EXISTS survey_responses (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  found_sake TINYINT UNSIGNED NOT NULL CHECK (found_sake BETWEEN 1 AND 6),
  reason_agreement TINYINT UNSIGNED NOT NULL CHECK (reason_agreement BETWEEN 1 AND 7),
  ease_of_choice TINYINT UNSIGNED NOT NULL CHECK (ease_of_choice BETWEEN 1 AND 6),
  experience TINYINT UNSIGNED NOT NULL CHECK (experience BETWEEN 1 AND 3),
  feedback VARCHAR(500) NULL,
  survey_period TINYINT UNSIGNED NOT NULL DEFAULT 1 CHECK (survey_period IN (1, 2)),
  PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------- Initial master and diagnosis data ----------

START TRANSACTION;

INSERT INTO `sake_types` (`id`, `name`) VALUES
  (1, '純米大吟醸'), (2, '生酒'), (3, '本醸造'), (4, '吟醸'),
  (5, '特別純米'), (6, '特別本醸造'), (7, '純米酒');

INSERT INTO `tags` (`id`, `name`, `category`) VALUES
  (1, 'フルーティー', '香り'), (2, '旨口', '味わい'), (3, '辛口', '味わい'),
  (4, '軽快', '口当たり'), (5, '濃醇', '口当たり'), (6, '酸味', '味わい'), (7, '甘口', '味わい');

INSERT INTO `diagnosis_questions` (`id`, `question_text`, `sort_order`) VALUES
  (1, 'まず、気分に近い一杯は？', 1),
  (2, '口当たりの好みは？', 2),
  (3, '合わせたい場面は？', 3),
  (4, '甘さの印象は？', 4);

INSERT INTO `diagnosis_choices` (`id`, `question_id`, `choice_text`) VALUES
  (1, 1, '果物のように華やかな香り'),
  (2, 1, '米のうまみをしっかり感じたい'),
  (3, 1, 'すっきりシャープに飲みたい'),
  (4, 2, '軽やかでさらり'),
  (5, 2, 'ふくよかで飲みごたえあり'),
  (6, 2, 'きゅっと爽やかな酸味'),
  (7, 3, '乾杯・プレゼント'),
  (8, 3, '食事とゆっくり'),
  (9, 3, '暑い日に冷やして'),
  (10, 4, 'やさしい甘みが好き'),
  (11, 4, '甘すぎないバランス派'),
  (12, 4, 'キレのある辛口派'),
  (13, 1, 'まだわからない・どちらでもよい'),
  (14, 2, 'まだわからない・どちらでもよい'),
  (15, 3, 'まだわからない・どちらでもよい'),
  (16, 4, 'まだわからない・どちらでもよい');

INSERT INTO `choice_tags` (`choice_id`, `tag_id`, `weight`) VALUES
  (1,1,5), (2,2,5), (3,3,5), (4,4,5), (5,5,5), (6,6,5),
  (7,1,3), (7,7,2), (8,2,3), (8,3,2), (9,4,3), (9,6,3),
  (10,7,5), (11,2,3), (11,6,2), (12,3,5);

-- ---------- Sake catalog demo data ----------

INSERT INTO `sake` (`id`, `sake_type_id`, `name`, `region`, `abv`, `price`, `description`) VALUES
  -- ABV source checked 2026-10-21: https://www.dassaistore.com/product-detail/47
  -- Catalog price is legacy capacity-unspecified demo data; it is not the verified 720ml price.
  (1, 1, '獺祭 純米大吟醸45', '山口県', 15.0, 2180, '華やかな香りと、透明感のあるやわらかな甘みが特徴です。'),
  (2, 2, '新政 No.6', '秋田県', 13.0, 2500, '爽やかな酸味とみずみずしい口当たりを楽しめる生酒です。'),
  (3, 3, '十四代 本丸', '山形県', 15.0, 3200, 'やさしい旨みと上品な甘みが広がる、なめらかな味わいです。'),
  (4, 4, '黒龍 いっちょらい', '福井県', 15.0, 1650, 'すっきりとした切れ味と、穏やかな吟醸香のバランスが魅力です。'),
  (5, 5, '而今 特別純米', '三重県', 16.0, 2800, '果実感のある香りに、米のふくらみと心地よい余韻が続きます。'),
  (6, 5, '田酒 特別純米', '青森県', 16.0, 1900, '米の旨みをしっかり感じられる、落ち着いた食中酒です。'),
  (7, 4, '出羽桜 桜花吟醸', '山形県', 15.0, 1500, '華やかな香りと軽やかな飲み口で、日本酒入門にもおすすめです。'),
  (8, 6, '八海山 特別本醸造', '新潟県', 15.5, 1400, '淡麗でキレが良く、料理に寄り添うすっきりした味わいです。'),
  (9, 7, '風の森 秋津穂', '奈良県', 17.0, 1600, '微発泡感と鮮やかな酸味を持つ、瑞々しい純米酒です。'),
  (10, 5, '鍋島 特別純米', '佐賀県', 15.0, 1800, 'ジューシーな甘みとほどよい酸味を備えた、親しみやすい一本です。');

INSERT INTO `sake_tags` (`sake_id`, `tag_id`, `score`) VALUES
  (1,1,5), (1,7,4), (1,4,3),
  (2,6,5), (2,1,4), (2,4,4),
  (3,7,5), (3,2,4), (3,1,3),
  (4,3,4), (4,4,5), (4,1,2),
  (5,1,4), (5,2,4), (5,6,3),
  (6,2,5), (6,3,3), (6,5,4),
  (7,1,5), (7,4,4), (7,7,3),
  (8,3,5), (8,4,4), (8,2,2),
  (9,6,5), (9,1,3), (9,4,4),
  (10,7,4), (10,6,4), (10,2,3);

COMMIT;

-- No sample users or activity data are inserted. The application creates them.

-- 既存の設問・回答を保持する。101〜103 は簡単診断、104〜106 は任意の追加診断。
-- 既存DBは適用前に同じ表示順を別の質問が使用していないことを確認する。
SET NAMES utf8mb4;
START TRANSACTION;
INSERT INTO diagnosis_questions (sort_order, question_text)
SELECT v.ord, v.prompt FROM (
  SELECT 101 AS ord, '普段はどんな飲み物が好きですか？' AS prompt
  UNION ALL SELECT 102, 'どんな香りが好きですか？'
  UNION ALL SELECT 103, 'どんなときに飲みたいですか？'
  UNION ALL SELECT 104, 'レモンのような酸味はどのくらい好きですか？'
  UNION ALL SELECT 105, 'どちらの飲みごたえが好みですか？'
  UNION ALL SELECT 106, '飲んだ後は、どちらが好みですか？'
) v WHERE NOT EXISTS (SELECT 1 FROM diagnosis_questions q WHERE q.question_text = v.prompt AND q.sort_order = v.ord);

INSERT INTO diagnosis_choices (question_id, choice_text)
SELECT q.id, v.label FROM (
  SELECT 101 AS ord, 0 AS pos, '甘いジュース' AS label
  UNION ALL SELECT 101, 1, 'ほんのり甘い紅茶'
  UNION ALL SELECT 101, 2, '無糖のお茶や炭酸水'
  UNION ALL SELECT 101, 3, 'まだわからない・どちらでもよい'
  UNION ALL SELECT 102, 4, '果物のように華やかな香り'
  UNION ALL SELECT 102, 5, '炊きたてのごはんのような香り'
  UNION ALL SELECT 102, 6, 'ほのかに香るもの'
  UNION ALL SELECT 102, 7, 'まだわからない・どちらでもよい'
  UNION ALL SELECT 103, 8, '食事と一緒に'
  UNION ALL SELECT 103, 9, '友達との集まりで'
  UNION ALL SELECT 103, 10, '一人でゆっくり'
  UNION ALL SELECT 103, 11, 'まだわからない・どちらでもよい'
  UNION ALL SELECT 104, 12, '爽やかな酸味が好き'
  UNION ALL SELECT 104, 13, '酸味は控えめが好き'
  UNION ALL SELECT 104, 14, 'まだわからない・どちらでもよい'
  UNION ALL SELECT 105, 15, 'さらりと軽い'
  UNION ALL SELECT 105, 16, 'コクがあって濃厚'
  UNION ALL SELECT 105, 17, 'まだわからない・どちらでもよい'
  UNION ALL SELECT 106, 18, 'すっと味が消える'
  UNION ALL SELECT 106, 19, '味の余韻が長く続く'
  UNION ALL SELECT 106, 20, 'まだわからない・どちらでもよい'
) v JOIN diagnosis_questions q ON q.sort_order = v.ord
WHERE NOT EXISTS (SELECT 1 FROM diagnosis_choices c WHERE c.question_id = q.id AND c.choice_text = v.label)
ORDER BY v.pos;

INSERT INTO choice_tags (choice_id, tag_id, weight)
SELECT c.id, t.id, v.points FROM (
  SELECT 101 AS ord, '甘いジュース' AS label, '甘口' AS tag, 5 AS points
  UNION ALL SELECT 101, 'ほんのり甘い紅茶', '甘口', 2
  UNION ALL SELECT 101, 'ほんのり甘い紅茶', '軽快', 2
  UNION ALL SELECT 101, '無糖のお茶や炭酸水', '辛口', 4
  UNION ALL SELECT 101, '無糖のお茶や炭酸水', '軽快', 2
  UNION ALL SELECT 102, '果物のように華やかな香り', 'フルーティー', 5
  UNION ALL SELECT 102, '炊きたてのごはんのような香り', '旨口', 4
  UNION ALL SELECT 102, 'ほのかに香るもの', '軽快', 3
  UNION ALL SELECT 103, '食事と一緒に', '旨口', 3
  UNION ALL SELECT 103, '食事と一緒に', '辛口', 2
  UNION ALL SELECT 103, '友達との集まりで', 'フルーティー', 2
  UNION ALL SELECT 103, '友達との集まりで', '軽快', 2
  UNION ALL SELECT 103, '一人でゆっくり', '旨口', 2
  UNION ALL SELECT 103, '一人でゆっくり', '甘口', 1
  UNION ALL SELECT 104, '爽やかな酸味が好き', '酸味', 5
  UNION ALL SELECT 104, '酸味は控えめが好き', '旨口', 2
  UNION ALL SELECT 104, '酸味は控えめが好き', '甘口', 1
  UNION ALL SELECT 105, 'さらりと軽い', '軽快', 5
  UNION ALL SELECT 105, 'コクがあって濃厚', '濃醇', 5
  UNION ALL SELECT 106, 'すっと味が消える', '辛口', 3
  UNION ALL SELECT 106, 'すっと味が消える', '軽快', 2
  UNION ALL SELECT 106, '味の余韻が長く続く', '濃醇', 3
  UNION ALL SELECT 106, '味の余韻が長く続く', '旨口', 2
) v JOIN diagnosis_questions q ON q.sort_order = v.ord
JOIN diagnosis_choices c ON c.question_id = q.id AND c.choice_text = v.label
JOIN tags t ON t.name = v.tag
WHERE NOT EXISTS (SELECT 1 FROM choice_tags ct WHERE ct.choice_id = c.id AND ct.tag_id = t.id);

-- 蔵元の商品説明をもとにしたサイト内の比較用スコア。既存の点数は変更しない。
-- 確認日 2026-12-21　https://dassai.com/product/main/45.html
-- https://www.hakkaisan.co.jp/sake/honjyozo/　https://www.dewazakura.co.jp/item/cat03/oka.html
INSERT INTO sake_tags (sake_id, tag_id, score)
SELECT s.id, t.id, v.points FROM (
  SELECT '獺祭 純米大吟醸45' AS product, 'フルーティー' AS tag, 5 AS points
  UNION ALL SELECT '獺祭 純米大吟醸45', '甘口', 4
  UNION ALL SELECT '八海山 特別本醸造', '軽快', 5
  UNION ALL SELECT '八海山 特別本醸造', '辛口', 3
  UNION ALL SELECT '出羽桜 桜花吟醸', 'フルーティー', 5
  UNION ALL SELECT '出羽桜 桜花吟醸', '軽快', 4
) v JOIN sake s ON s.name = v.product JOIN tags t ON t.name = v.tag
WHERE NOT EXISTS (SELECT 1 FROM sake_tags st WHERE st.sake_id = s.id AND st.tag_id = t.id);
COMMIT;
