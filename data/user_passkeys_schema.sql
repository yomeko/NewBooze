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
