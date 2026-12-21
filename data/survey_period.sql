-- MariaDB。旧版の回答は1のまま保持し、切り替え後のアプリが2を明示する。
ALTER TABLE survey_responses ADD COLUMN IF NOT EXISTS survey_period TINYINT UNSIGNED NOT NULL DEFAULT 1 CHECK (survey_period IN (1, 2));
