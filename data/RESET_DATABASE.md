# 既存DBを残して作り直す

`create_issho_no_deai.sql` は、新しい `issho_no_deai` DBに全31テーブルと初期データを作成します。既存の `newbooze` DBは削除・変更しません。

既存DBに利用後アンケートだけを追加する場合は、接続先とバックアップを確認し、[差分SQL](survey_schema.sql) を適用してください。[導入と確認の手順](../docs/GUEST_DISCOVERY.md#利用後アンケート) に従い、回答用の表と管理画面を確認します。

XAMPP付属のMySQLクライアントでこのファイルを読み込んでください。`--force` は指定しないでください。同名DBがすでにある場合は停止するため、別の未使用DB名に `CREATE DATABASE` と `USE` の両方を変更してから実行します。

初期データは商品10件、診断4問・選択肢16件、酒種・タグなどです。レビューの公開設定と索引も含みます。ユーザー・投稿・レビューは空の状態です。酒蔵マスタは空で、商品の酒蔵IDは未設定です。旧DBのユーザーや投稿は移行しません。旧シードは実行不要です。分岐診断を使う場合はdiagnosis_branching.sqlを追加実行します。既存DBに中立回答だけを追加する場合は、接続先とバックアップを確認してdiagnosis_neutral_choices.sqlを使用します。

## このPCの接続設定

リポジトリ直下の `application-local.properties` に次を設定し、リポジトリ直下を作業ディレクトリとしてアプリを起動してください。このファイルはGit管理対象外です。

```properties
spring.datasource.url=jdbc:mysql://localhost:3306/issho_no_deai?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Tokyo
```

アプリはこのファイルを任意で読み込みます。ファイルがない環境の既定接続先も `issho_no_deai` です。別のDBを使う環境は、このファイルまたは `SPRING_DATASOURCE_URL` 環境変数で接続先を指定してください。別の作業ディレクトリで起動すると、このローカル設定ファイルは読み込まれないため、必要な上書きは環境変数で指定してください。既に起動中のアプリには再起動が必要です。

接続設定後、`./gradlew test bootJar` で起動と動作を確認できます。旧DBへ接続する場合は、接続先DBの存在と構造を確認した上でローカル設定または環境変数にそのDBのURLを指定し、再起動してください。

## 削除を伴う旧手順

`reset_newbooze.sql` は既存の `newbooze` DBと全データを削除します。**既存データを残す今回の手順では実行しません。**
