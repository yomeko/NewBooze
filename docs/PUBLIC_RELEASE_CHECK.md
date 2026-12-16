# 一般公開の切り替えと復元試験

## 公開前

1. 限定公開の設定とDBを分離し、テスト中は `GUEST_MEASUREMENT_ENABLED=false` を維持する。公開用の作業ディレクトリに application-local.properties を置かない。
2. 移行元の接続先と銘柄数を確認し、読み取り専用の接続設定ファイルを CATALOG_CNF、ローカルソケットを CATALOG_SOCKET に指定する。MariaDB 10.11 の mariadb-dump を PATH または MARIADB_DUMP で指定する。
3. `python3 scripts/export-public-catalog.py /保護された場所/catalog.sql` で新規作成SQLを生成する。10件以下では停止する。対象は酒蔵、酒種、タグ、質問、選択肢、選択肢のタグ、銘柄、銘柄のタグ、詳細、おつまみ・酒器。会員・通報・投稿・集計は含めない。自由記入欄、URL、画像の権利・内容を別途点検する。出力はGit管理外で保護する。
4. 既存DBがない新規の移行先でのみ `mariadb --defaults-file="$TARGET_CNF" --skip-force < /保護された場所/catalog.sql` を実行。SQLエラー時は公開しない。移行元と銘柄件数が一致し、会員0件であること、分岐診断、検索の次ページ、画像ファイルの永続保存先を確認する。既存DBへ上書きしない。
5. HTTPSの APP_BASE_URL、SPRING_DATASOURCE_URL、SPRING_DATASOURCE_USERNAME、SPRING_DATASOURCE_PASSWORD、ADMIN_TOTP_DIR、MAIL_HOST、MAIL_PORT、MAIL_FROM を専用の環境に設定する。SMTPの認証・TLSも配送先に合わせて設定。管理者の鍵は公開先で登録し、別環境のユーザーIDに紐づく鍵を流用しない。
6. 検証用会員で再設定メールの到着、HTTPSリンク、旧パスワードと使用済みリンクの拒否を確認する。管理者はコードなし・誤り・再利用で拒否され、新しいコードでログインできること。投稿、別会員からの通報、管理者の処理、退会後のセッション無効化を確認する。
7. 一般公開時にのみ `SPRING_PROFILES_ACTIVE=public` を設定し、限定公開の計測設定を外す。Secure Cookieを使う。新しいブラウザでゲスト保存を開始し、管理者の /admin/guest-funnel で対象日の集計を確認する。全訪問者を数える指標ではない。

## バックアップと復元

- 本番の定期実行先を `/bin/bash scripts/backup-public.sh` にする。日本時間2026年12月18日から2027年1月17日まで新規開始を許可する。スケジューラー自体の登録・停止と実行中ジョブの完了確認は別途必要。BACKUP_DIR、BACKUP_CNF、BACKUP_SOCKET、BACKUP_CERT、MARIADB_DUMP、OPENSSL_BIN は絶対パスで設定する。復号鍵は本番に置かない。
- 復元試験は別の隔離したMariaDBに限る。RESTORE_CNF は nb_restore_ 接頭辞の検証DBのみに権限を持つ専用設定、RESTORE_SOCKET は検証用ソケットとする。BACKUP_CERT、BACKUP_KEY、OPENSSL_BIN、MARIADB_BIN を指定し、自分で取得した信頼できるファイルのみ `bash scripts/restore-check.sh /保護された場所/backup.sql.gz.cms` に渡す。復号検証が成功した場合のみ新規DBを作成する。件数、代表データ、ログイン、検索を照合し、試験後は検証DBを管理対象に含める。DB外の画像と鍵は別途復旧試験が必要。
- 2027年1月18日午前0時にサービスとバックアップ作成を停止。1月25日の個人情報削除に向け、保存済みのバックアップ、検証コピー、ログの扱いと担当者を公開前に確定する。自動削除は行わない。
