-- 接続先を確認した既存DBで実行する。利用後アンケートの選択肢は質問票の上から1始まり。
-- Q1〜Q3の6は「判断できない」、Q2の7は「推薦理由を見ていない」。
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
