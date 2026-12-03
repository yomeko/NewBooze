# 登録・ゲスト機能の不足テーブルを追加する

作成日：2026年12月3日

## 対象と確認結果

現行の `application-local.properties` が指す `localhost:3306/issho_no_deai` を読み取り確認した。`guest_` で始まる6テーブルと `member_search_interests` は未作成だった。参照先の `users.id`・`sake.id`・`tags.id` は `BIGINT UNSIGNED`、3テーブルは `InnoDB` であり、追加SQLの外部キーと型が一致する。

## 適用するファイル

`data/fix_registration_schema_20261203.sql`

`guest_schema.sql` と `member_search_interests_schema.sql` の既存定義をまとめ、接続先の選択と実行後の確認を加えた。会員・銘柄データの更新、削除、アカウント作成、メール認証状態の変更は含まない。

## 実行手順

1. アプリを停止し、対象DB `issho_no_deai` のバックアップを保存する。
2. phpMyAdminで `issho_no_deai` を選択し、「インポート」から上記SQLファイルを読み込んで実行する。SQLタブへファイル全文を貼り付けてもよい。
3. 最後の確認結果が7行で、すべて「作成済み」になることを確認する。
4. アプリを起動し、登録・メール認証・ログインを確認する。

`CREATE TABLE IF NOT EXISTS` のため、同じSQLを再実行しても既存テーブルや行を削除しない。ただし、既存テーブルの列・型・制約が異なる場合は修復しない。DDLは暗黙コミットされるので、トランザクションによる一括取り消しはできない。エラー時は途中まで作成された状態とエラー内容を確認する。

## 検証と残る対応

SQLの7つのCREATE文が既存の正式な差分SQL・新規作成SQLと一致し、GuestRepositoryの参照先と対応することを照合した。今回、対象DBへSQLは適用していないため、実行成功・登録成功は未確認。

別途確認されたGmail SMTP接続時の証明書検証エラーは、このSQLでは解消しない。DBの不足を解消した後も、確認メールの送信設定の修正が必要。
