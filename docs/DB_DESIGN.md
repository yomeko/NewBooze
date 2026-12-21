# 一升の出会い DB設計書

版数 第0.9版　更新日 2026年12月21日

作成日：2026年10月3日　実DB確認日：2026年10月5日　メール認証仕様更新日：2026年10月19日　安全対策のコード・DDL更新日：2026年10月21日　認証処理の更新日 2026年11月9日　接続先・起動確認日：2026年11月14日　集計機能のコード・DDL更新日：2026年11月18日　ゲスト保存と検索関心のコード・DDL更新日：2026年11月30日

確認基準日　2026年12月21日。ゲストの自動保存は隔離環境で確認した。公開時の確認記録はPUBLIC_RELEASE_CHECK.mdを参照する。

関連資料：要件定義書 第3.5版、外部設計書 第2.3版、内部設計書 第3.2版。全31テーブルの列・主キー・外部キーは現行DDLを基準とし、表示幅とBOOLEAN/TINYINTの表記差は区別する。

公開用の新規DBは、移行リハーサルで30テーブル、日本酒6,230件、会員0件を確認しました。本番の公開時記録でも日本酒6,230件と廃止した専用紹介表がないことを確認しています。全列・外部キーの照合は作成SQLに基づきます。

## 1. 対象と前提

本書は NewBooze（日本酒紹介・好み診断アプリ）のDB構造を示す設計書です。2026年10月5日に指定のphpMyAdminへログインし、`issho_no_deai` と `newbooze` の全18テーブルのCREATE定義を確認しました。その後に `sake_page_details` を追加し、2026年11月18日の人気・閲覧数集計で3テーブル・外部キー3本を追加した時点では22テーブル・外部キー27本でした。ゲスト保存・移行集計・会員の検索関心に7テーブルと9本の外部キーを追加した時点では29テーブル・外部キー36本です。会員用パスキーと独立した利用後アンケートの表を加えた現行DDLは31テーブル・外部キー37本です。2026年10月19日のメール認証仕様ではusersに4列と一意索引、2026年10月21日のパスワード再設定仕様ではNULL許容3列と一意索引を追加し、テーブル数と外部キー数は変えません。以下は作成SQL・差分SQLに合わせた定義です。公開用の移行速報は冒頭の記録を参照してください。過去の実DB照合結果は第8章に日付を明記して保持します。主な対象は既定・ローカル接続設定が指す `issho_no_deai` です。

- 確認サーバー：127.0.0.1、MariaDB 10.11.19（Homebrew）。phpMyAdmin 5.2.3。
- 既定・ローカル接続設定：`issho_no_deai`。2026年11月14日に `localhost:3306` を確認し、同DBが19テーブルを持ち、`newbooze` は存在しないことを確認しました。同DBへのアプリの正常起動を確認しました。今回の確認はDB名・テーブル数・起動に限り、列・索引・外部キーの再照合は行っていません。
- ストレージエンジン：InnoDB。文字コード：utf8mb4。照合順序：utf8mb4_unicode_ci。
- 接続URLの時刻指定：Asia/Tokyo。DBのセッション・グローバルタイムゾーンは未取得のため、接続時に統一して運用します。
- 現行作成SQLは全31テーブル、外部キー37本。従来18テーブル・23本に商品詳細の1対1テーブルと外部キーを追加し、人気・閲覧数集計で3テーブル・外部キー3本を追加。パスキーは会員を参照する表で管理します。単独の `id` は BIGINT(20) UNSIGNED・自動採番。中間・集計テーブルは対象IDや日付・パスを主キーに使用します。
- 調査では構造の参照のみを行いました。DBの定義・保存データは変更していません。

## 2. テーブル一覧

| テーブル | 役割 |
|---|---|
| `users` | ユーザー情報と認証 |
| `user_passkeys` | 一般会員のパスキー公開鍵と署名カウンター |
| `breweries` | 酒蔵マスタ |
| `sake_types` | 酒種マスタ |
| `tags` | 味わい・香りのタグマスタ |
| `diagnosis_questions` | 好み診断の設問 |
| `sake` | 日本酒カタログ |
| `diagnosis_choices` | 設問ごとの選択肢 |
| `diagnosis_sessions` | ユーザーの診断実施履歴 |
| `drink_posts` | 飲酒投稿 |
| `user_profile_images` | ユーザーのプロフィール画像と表示位置 |
| `choice_tags` | 選択肢とタグの対応・加点重み |
| `diagnosis_answers` | 診断ごとの回答履歴 |
| `drink_post_likes` | 投稿へのいいね |
| `drink_post_reports` | 投稿への通報 |
| `favorites` | 日本酒のお気に入り |
| `sake_tags` | 日本酒とタグの対応・特徴スコア |
| `user_preferences` | ユーザーのタグ別嗜好スコア |
| `sake_reviews` | 日本酒の評価・レビューと公開設定 |
| `sake_page_details` | 銘柄別の詳細紹介JSON |
| `analytics_sake_clicks` | 銘柄別の公式サイト遷移数 |
| `analytics_tag_clicks` | 計測時点のタグ・銘柄別の公式サイト遷移数 |
| `analytics_page_views` | 日本時間の日付・ページパス別の閲覧数（PV） |
| `guest_sessions` | ブラウザ照合用ハッシュ、有効期限、日別集計までの進捗 |
| `guest_diagnoses` | ゲストの診断日、選択肢、タグ別点数 |
| `guest_favorites` | ゲストが保存した銘柄 |
| `guest_search_interests` | ゲストが明示して検索したタグの最終利用日 |
| `guest_signup_links` | 認証待ち会員と登録開始ブラウザの対応 |
| `guest_funnel_daily` | 資格のあるゲストの日付別の集計件数 |
| `member_search_interests` | 会員が明示して検索したタグの最終利用日 |
| `survey_responses` | 利用後アンケートの匿名回答 |

## 3. ER図

実線は識別関係（子の主キーに親のキーを含む）、点線は非識別関係です。任意の酒蔵・プロフィール画像を含めて、多重度を示しています。survey_responsesは独立した表で、他の表を参照しません。

```mermaid
erDiagram
    survey_responses {
        bigint id PK
        tinyint found_sake
        tinyint reason_agreement
        tinyint ease_of_choice
        tinyint experience
        varchar feedback
    }
    users ||--o| user_passkeys : "user_id"
    breweries |o..o{ sake : "brewery_id"
    sake_types ||..o{ sake : "sake_type_id"
    diagnosis_questions ||..o{ diagnosis_choices : "question_id"
    users ||..o{ diagnosis_sessions : "user_id"
    users ||..o{ drink_posts : "user_id"
    users ||--o| user_profile_images : "user_id"
    diagnosis_choices ||--o{ choice_tags : "choice_id"
    tags ||--o{ choice_tags : "tag_id"
    diagnosis_sessions ||..o{ diagnosis_answers : "session_id"
    diagnosis_questions ||..o{ diagnosis_answers : "question_id"
    diagnosis_choices ||..o{ diagnosis_answers : "choice_id"
    users ||--o{ drink_post_likes : "user_id"
    drink_posts ||--o{ drink_post_likes : "post_id"
    users ||..o{ drink_post_reports : "reporter_id"
    drink_posts ||..o{ drink_post_reports : "post_id"
    users ||--o{ favorites : "user_id"
    sake ||--o{ favorites : "sake_id"
    sake ||--o{ sake_tags : "sake_id"
    tags ||--o{ sake_tags : "tag_id"
    users ||--o{ user_preferences : "user_id"
    tags ||--o{ user_preferences : "tag_id"
    users ||--o{ sake_reviews : "user_id"
    sake ||--o{ sake_reviews : "sake_id"
    sake ||--o| sake_page_details : "sake_id"
    sake ||--o| analytics_sake_clicks : "sake_id"
    sake ||--o{ analytics_tag_clicks : "sake_id"
    tags ||--o{ analytics_tag_clicks : "tag_id"
    guest_sessions ||..o{ guest_diagnoses : "guest_id"
    guest_sessions ||--o{ guest_favorites : "guest_id"
    sake ||--o{ guest_favorites : "sake_id"
    guest_sessions ||--o{ guest_search_interests : "guest_id"
    tags ||--o{ guest_search_interests : "tag_id"
    users ||--o| guest_signup_links : "user_id"
    guest_sessions ||..o{ guest_signup_links : "guest_id"
    users ||--o{ member_search_interests : "user_id"
    tags ||--o{ member_search_interests : "tag_id"
    guest_funnel_daily {
        DATE started_on PK
        BIGINT started
        BIGINT registered
        BIGINT transferred
    }
    analytics_page_views {
        DATE view_date PK
        VARCHAR page_path PK
        BIGINT view_count
    }
```

## 4. テーブル定義

「必須」は NOT NULL を示します。PK＝主キー、FK＝外部キー。型は現行DDLを基準とし、既存部分は過去の実DBの表示幅表記も残しています。BIGINT(20)・INT(11)等の括弧内は表示幅で、桁数制限ではありません。真偽値項目はTINYINT(1)で保持します。デフォルトなしの必須項目は登録時に値を指定します。

### 4.1 `users` — ユーザー情報と認証

| カラム | 型 | 必須 | 初期値・自動設定 | キー |
|---|---|---|---|---|
| `id` | BIGINT(20) UNSIGNED | ○ | 自動採番 | PK |
| `name` | VARCHAR(50) | ○ | — | — |
| `email` | VARCHAR(255) | ○ | — | — |
| `password_hash` | VARCHAR(255) | ○ | — | — |
| `temporary_password` | TINYINT(1) | ○ | 0 | — |
| `created_at` | DATETIME | ○ | CURRENT_TIMESTAMP | — |
| `admin` | TINYINT(1) | ○ | 0 | — |
| `email_verified` | TINYINT(1) | ○ | 1 | — |
| `email_verification_hash` | VARCHAR(64) | — | NULL | UK |
| `email_verification_expires_at` | DATETIME | — | NULL | — |
| `email_verification_sent_at` | DATETIME | — | NULL | — |
| `password_reset_hash` | VARCHAR(64) | — | NULL | UK |
| `password_reset_expires_at` | DATETIME | — | NULL | — |
| `password_reset_sent_at` | DATETIME | — | NULL | — |

一意制約・索引・値制約：

- `UNIQUE KEY uk_users_email (email)`
- `UNIQUE KEY uk_users_email_verification_hash (email_verification_hash)`
- `UNIQUE KEY uk_users_password_reset_hash (password_reset_hash)`

`email_verified` の初期値1は既存ユーザーの利用継続のためです。新規登録Serviceは0を明示し、メール内の確認操作が完了するまでログインを許可しません。登録依頼時の `password_hash` には非公開の乱数のBCryptハッシュを置き、メール確認時に本人が設定したパスワードのハッシュへ置き換えます。列定義は共通です。認証待ちの値だけを一意にするため、トークンハッシュはNULLを許容します。

`password_reset_hash` はメール認証とは別のSHA-256ハッシュです。30分間の再設定待ちだけ値を持ち、使用済み・パスワード変更・メールアドレス変更でハッシュと期限をNULLへ戻します。`password_reset_sent_at` は60秒の送信間隔を守るため、使用後も維持します。再設定要求だけでは `password_hash` を変更しません。`temporary_password` は旧方式で発行済みの会員との互換性のため残し、新規の仮パスワードは発行せず、新パスワード確定時に0へ戻します。

### 4.2 `breweries` — 酒蔵マスタ

| カラム | 型 | 必須 | 初期値・自動設定 | キー |
|---|---|---|---|---|
| `id` | BIGINT(20) UNSIGNED | ○ | 自動採番 | PK |
| `name` | VARCHAR(100) | ○ | — | — |
| `prefecture` | VARCHAR(50) | — | NULL | — |

一意制約・索引・値制約：

- `UNIQUE KEY uk_breweries_name (name)`

### 4.3 `sake_types` — 酒種マスタ

| カラム | 型 | 必須 | 初期値・自動設定 | キー |
|---|---|---|---|---|
| `id` | BIGINT(20) UNSIGNED | ○ | 自動採番 | PK |
| `name` | VARCHAR(50) | ○ | — | — |

一意制約・索引・値制約：

- `UNIQUE KEY uk_sake_types_name (name)`

### 4.4 `tags` — 味わい・香りのタグマスタ

| カラム | 型 | 必須 | 初期値・自動設定 | キー |
|---|---|---|---|---|
| `id` | BIGINT(20) UNSIGNED | ○ | 自動採番 | PK |
| `name` | VARCHAR(50) | ○ | — | — |
| `category` | VARCHAR(30) | ○ | — | — |

一意制約・索引・値制約：

- `UNIQUE KEY uk_tags_name (name)`

### 4.5 `diagnosis_questions` — 好み診断の設問

| カラム | 型 | 必須 | 初期値・自動設定 | キー |
|---|---|---|---|---|
| `id` | BIGINT(20) UNSIGNED | ○ | 自動採番 | PK |
| `question_text` | VARCHAR(255) | ○ | — | — |
| `sort_order` | INT(11) | ○ | 0 | — |

一意制約・索引・値制約：

- `UNIQUE KEY uk_diagnosis_questions_text (question_text)`
- `UNIQUE KEY uk_diagnosis_questions_sort (sort_order)`

### 4.6 `sake` — 日本酒カタログ

| カラム | 型 | 必須 | 初期値・自動設定 | キー |
|---|---|---|---|---|
| `id` | BIGINT(20) UNSIGNED | ○ | 自動採番 | PK |
| `brewery_id` | BIGINT(20) UNSIGNED | — | NULL | FK → breweries.id |
| `sake_type_id` | BIGINT(20) UNSIGNED | ○ | — | FK → sake_types.id |
| `name` | VARCHAR(100) | ○ | — | — |
| `region` | VARCHAR(50) | — | NULL | — |
| `abv` | DECIMAL(4,1) | — | NULL | — |
| `price` | INT(10) UNSIGNED | — | NULL | — |
| `description` | TEXT | — | NULL | — |
| `image_url` | VARCHAR(255) | — | NULL | — |
| `created_at` | DATETIME | ○ | CURRENT_TIMESTAMP | — |

一意制約・索引・値制約：

- `UNIQUE KEY uk_sake_name (name)`
- `KEY idx_sake_brewery (brewery_id)`
- `KEY idx_sake_type (sake_type_id)`

親レコード削除時：

- `breweries.id`（`brewery_id`）：参照カラムをNULLに変更。
- `sake_types.id`（`sake_type_id`）：参照中は親レコードの削除を拒否。

### 4.7 `diagnosis_choices` — 設問ごとの選択肢

| カラム | 型 | 必須 | 初期値・自動設定 | キー |
|---|---|---|---|---|
| `id` | BIGINT(20) UNSIGNED | ○ | 自動採番 | PK |
| `question_id` | BIGINT(20) UNSIGNED | ○ | — | FK → diagnosis_questions.id |
| `choice_text` | VARCHAR(255) | ○ | — | — |

一意制約・索引・値制約：

- `UNIQUE KEY uk_diagnosis_choice (question_id, choice_text)`

親レコード削除時：

- `diagnosis_questions.id`（`question_id`）：子レコードも削除。

### 4.8 `diagnosis_sessions` — ユーザーの診断実施履歴

| カラム | 型 | 必須 | 初期値・自動設定 | キー |
|---|---|---|---|---|
| `id` | BIGINT(20) UNSIGNED | ○ | 自動採番 | PK |
| `user_id` | BIGINT(20) UNSIGNED | ○ | — | FK → users.id |
| `taken_at` | DATETIME | ○ | CURRENT_TIMESTAMP | — |

一意制約・索引・値制約：

- `KEY idx_diagnosis_sessions_user (user_id)`

親レコード削除時：

- `users.id`（`user_id`）：子レコードも削除。

### 4.9 `drink_posts` — 飲酒投稿

| カラム | 型 | 必須 | 初期値・自動設定 | キー |
|---|---|---|---|---|
| `id` | BIGINT(20) UNSIGNED | ○ | 自動採番 | PK |
| `user_id` | BIGINT(20) UNSIGNED | ○ | — | FK → users.id |
| `sake_name` | VARCHAR(100) | ○ | — | — |
| `comment` | VARCHAR(500) | — | NULL | — |
| `created_at` | DATETIME | ○ | CURRENT_TIMESTAMP | — |

一意制約・索引・値制約：

- `KEY idx_drink_posts_user (user_id)`

親レコード削除時：

- `users.id`（`user_id`）：子レコードも削除。

### 4.10 `user_profile_images` — ユーザーのプロフィール画像と表示位置

| カラム | 型 | 必須 | 初期値・自動設定 | キー |
|---|---|---|---|---|
| `user_id` | BIGINT(20) UNSIGNED | ○ | — | PK, FK → users.id |
| `image_data` | MEDIUMBLOB | ○ | — | — |
| `content_type` | VARCHAR(50) | ○ | — | — |
| `updated_at` | DATETIME | ○ | CURRENT_TIMESTAMP / 更新時に現在時刻 | — |
| `position_x` | INT(11) | ○ | 50 | — |
| `position_y` | INT(11) | ○ | 50 | — |
| `zoom` | INT(11) | ○ | 100 | — |

親レコード削除時：

- `users.id`（`user_id`）：子レコードも削除。

### 4.11 `choice_tags` — 選択肢とタグの対応・加点重み

| カラム | 型 | 必須 | 初期値・自動設定 | キー |
|---|---|---|---|---|
| `choice_id` | BIGINT(20) UNSIGNED | ○ | — | PK, FK → diagnosis_choices.id |
| `tag_id` | BIGINT(20) UNSIGNED | ○ | — | PK, FK → tags.id |
| `weight` | TINYINT(3) UNSIGNED | ○ | 1 | — |

一意制約・索引・値制約：

- `KEY idx_choice_tags_tag (tag_id)`

親レコード削除時：

- `diagnosis_choices.id`（`choice_id`）：子レコードも削除。
- `tags.id`（`tag_id`）：子レコードも削除。

### 4.12 `diagnosis_answers` — 診断ごとの回答履歴

| カラム | 型 | 必須 | 初期値・自動設定 | キー |
|---|---|---|---|---|
| `id` | BIGINT(20) UNSIGNED | ○ | 自動採番 | PK |
| `session_id` | BIGINT(20) UNSIGNED | ○ | — | FK → diagnosis_sessions.id |
| `question_id` | BIGINT(20) UNSIGNED | ○ | — | FK → diagnosis_questions.id |
| `choice_id` | BIGINT(20) UNSIGNED | ○ | — | FK → diagnosis_choices.id |

一意制約・索引・値制約：

- `UNIQUE KEY uk_diagnosis_answer_session_question (session_id, question_id)`
- `KEY idx_diagnosis_answers_question (question_id)`
- `KEY idx_diagnosis_answers_choice (choice_id)`

親レコード削除時：

- `diagnosis_sessions.id`（`session_id`）：子レコードも削除。
- `diagnosis_questions.id`（`question_id`）：参照中は親レコードの削除を拒否。
- `diagnosis_choices.id`（`choice_id`）：参照中は親レコードの削除を拒否。

### 4.13 `drink_post_likes` — 投稿へのいいね

| カラム | 型 | 必須 | 初期値・自動設定 | キー |
|---|---|---|---|---|
| `user_id` | BIGINT(20) UNSIGNED | ○ | — | PK, FK → users.id |
| `post_id` | BIGINT(20) UNSIGNED | ○ | — | PK, FK → drink_posts.id |
| `created_at` | DATETIME | ○ | CURRENT_TIMESTAMP | — |

一意制約・索引・値制約：

- `KEY idx_drink_post_likes_post (post_id)`

親レコード削除時：

- `users.id`（`user_id`）：子レコードも削除。
- `drink_posts.id`（`post_id`）：子レコードも削除。

### 4.14 `drink_post_reports` — 投稿への通報

| カラム | 型 | 必須 | 初期値・自動設定 | キー |
|---|---|---|---|---|
| `id` | BIGINT(20) UNSIGNED | ○ | 自動採番 | PK |
| `reporter_id` | BIGINT(20) UNSIGNED | ○ | — | FK → users.id |
| `post_id` | BIGINT(20) UNSIGNED | ○ | — | FK → drink_posts.id |
| `reason` | VARCHAR(30) | ○ | — | — |
| `created_at` | DATETIME | ○ | CURRENT_TIMESTAMP | — |

一意制約・索引・値制約：

- `UNIQUE KEY uk_drink_post_reporter (reporter_id, post_id)`
- `KEY idx_drink_post_reports_post (post_id)`

親レコード削除時：

- `users.id`（`reporter_id`）：子レコードも削除。
- `drink_posts.id`（`post_id`）：子レコードも削除。

### 4.15 `favorites` — 日本酒のお気に入り

| カラム | 型 | 必須 | 初期値・自動設定 | キー |
|---|---|---|---|---|
| `user_id` | BIGINT(20) UNSIGNED | ○ | — | PK, FK → users.id |
| `sake_id` | BIGINT(20) UNSIGNED | ○ | — | PK, FK → sake.id |
| `created_at` | DATETIME | ○ | CURRENT_TIMESTAMP | — |

一意制約・索引・値制約：

- `KEY idx_favorites_sake (sake_id)`

親レコード削除時：

- `users.id`（`user_id`）：子レコードも削除。
- `sake.id`（`sake_id`）：子レコードも削除。

### 4.16 `sake_tags` — 日本酒とタグの対応・特徴スコア

| カラム | 型 | 必須 | 初期値・自動設定 | キー |
|---|---|---|---|---|
| `sake_id` | BIGINT(20) UNSIGNED | ○ | — | PK, FK → sake.id |
| `tag_id` | BIGINT(20) UNSIGNED | ○ | — | PK, FK → tags.id |
| `score` | TINYINT(3) UNSIGNED | ○ | 3 | — |

管理画面の新規登録では、N個のタグを選択順にN、N−1、…、1としてscoreへ保存します。3個なら3、2、1です。DBの初期値3、既存レコード、スキーマは変更しません。

一意制約・索引・値制約：

- `KEY idx_sake_tags_tag (tag_id)`

親レコード削除時：

- `sake.id`（`sake_id`）：子レコードも削除。
- `tags.id`（`tag_id`）：子レコードも削除。

### 4.17 `user_preferences` — ユーザーのタグ別嗜好スコア

| カラム | 型 | 必須 | 初期値・自動設定 | キー |
|---|---|---|---|---|
| `user_id` | BIGINT(20) UNSIGNED | ○ | — | PK, FK → users.id |
| `tag_id` | BIGINT(20) UNSIGNED | ○ | — | PK, FK → tags.id |
| `score` | INT(11) | ○ | 0 | — |

一意制約・索引・値制約：

- `KEY idx_user_preferences_tag (tag_id)`

親レコード削除時：

- `users.id`（`user_id`）：子レコードも削除。
- `tags.id`（`tag_id`）：子レコードも削除。

### 4.18 `sake_reviews` — 日本酒の評価・レビューと公開設定

| カラム | 型 | 必須 | 初期値・自動設定 | キー |
|---|---|---|---|---|
| `user_id` | BIGINT(20) UNSIGNED | ○ | — | PK, FK → users.id |
| `sake_id` | BIGINT(20) UNSIGNED | ○ | — | PK, FK → sake.id |
| `published` | TINYINT(1) | ○ | 0 | — |
| `rating` | TINYINT(3) UNSIGNED | ○ | — | — |
| `comment` | VARCHAR(500) | ○ | '' | — |
| `updated_at` | TIMESTAMP | ○ | CURRENT_TIMESTAMP / 更新時に現在時刻 | — |

一意制約・索引・値制約：

- `KEY idx_reviews_public (sake_id, published, updated_at, user_id)`
- `CONSTRAINT chk_sake_reviews_rating CHECK (rating BETWEEN 1 AND 5)`

親レコード削除時：

- `users.id`（`user_id`）：子レコードも削除。
- `sake.id`（`sake_id`）：子レコードも削除。

### 4.19 `sake_page_details` — 銘柄の詳細紹介

| カラム | 型 | 必須 | 初期値・自動設定 | キー |
|---|---|---|---|---|
| `sake_id` | BIGINT UNSIGNED | ○ | — | PK, FK → sake.id |
| `detail_json` | LONGTEXT | ○ | — | — |

`fk_sake_page_details` は商品削除時にCASCADEで詳細も削除します。管理登録でSakePageのJSONを基本情報と同じトランザクション内に保存します。JPA Entityは設けず、JdbcTemplateで取得・保存します。DBの紹介を優先し、未保存なら既存のsake-pages.json、さらに未登録なら基本情報で補完します。価格比較は紹介JSONの720ml掲載価格を使い、容量不明のsake.priceは使いません。価格が複数で特定できない場合も比較対象外です。定義・既存行の変更はありません。

### 4.20 `analytics_sake_clicks` — 銘柄別の公式サイト遷移数

| カラム | 型 | 必須 | 初期値・自動設定 | キー |
|---|---|---|---|---|
| `sake_id` | BIGINT UNSIGNED | ○ | — | PK, FK → sake.id |
| `click_count` | BIGINT UNSIGNED | ○ | 0 | — |

`fk_analytics_sake_clicks_sake` は銘柄削除時にCASCADEで集計も削除します。公式サイト・公式購入先への遷移を1件として加算します。タグがなくても銘柄件数は記録します。

### 4.21 `analytics_tag_clicks` — 計測時点のタグ・銘柄別の遷移数

| カラム | 型 | 必須 | 初期値・自動設定 | キー |
|---|---|---|---|---|
| `tag_id` | BIGINT UNSIGNED | ○ | — | PK, FK → tags.id |
| `sake_id` | BIGINT UNSIGNED | ○ | — | PK, FK → sake.id |
| `click_count` | BIGINT UNSIGNED | ○ | 0 | — |

複合主キーは `(tag_id, sake_id)`、追加索引は `idx_analytics_tag_clicks_sake (sake_id)` です。`fk_analytics_tag_clicks_tag` と `fk_analytics_tag_clicks_sake` は親削除時にCASCADEで集計も削除します。遷移時点の `sake_tags.score > 0` の各タグへ1件ずつ加算し、タグ重みは掛けません。現在の `sake_tags` を外部キーにしないため、後日のタグ対応・重み変更で過去集計が別タグへ移ることはありません。

### 4.22 `analytics_page_views` — 日付・ページパス別の閲覧数

| カラム | 型 | 必須 | 初期値・自動設定 | キー |
|---|---|---|---|---|
| `view_date` | DATE | ○ | — | PK |
| `page_path` | VARCHAR(255) | ○ | — | PK |
| `view_count` | BIGINT UNSIGNED | ○ | 0 | — |

複合主キーは `(view_date, page_path)` です。日付はアプリで日本時間に統一し、ページパスにはクエリ文字列を含めません。外部キー、会員ID、IPアドレス、Cookie、参照元、User-Agentは保存しません。PVは日別に合計し、当日を含む直近14日間の未記録日も0件として補います。表示は横軸を日付、縦軸をPVとする折れ線SVGと、detailsで開く全14日分の件数一覧です。画面幅に合わせて表示し、JavaScriptは必要ありません。2026年11月20日のグラフ形式変更でDB定義・集計対象・保存値の変更はありません。

集計用3テーブルはJPA Entityを設けず、`AnalyticsRepository` のJdbcTemplateで取得・保存します。加算付きupsertを使い、銘柄と各タグへの加算を `AnalyticsService` の同じトランザクションで行います。ランキングはDB側で銘柄上位10件・各タグ上位5件に制限します。計測対象と既存DBへの適用手順は [ANALYTICS.md](ANALYTICS.md) を参照してください。

### 4.23 `guest_sessions` — ゲストのブラウザ識別

| カラム | 型 | 必須 | 初期値・自動設定 | キー |
|---|---|---|---|---|
| id | BIGINT UNSIGNED | ○ | AUTO_INCREMENT | PK |
| token_hash | CHAR(64) | ○ | — | UNIQUE |
| expires_at | DATETIME(6) | ○ | — | — |
| measurable | BOOLEAN | ○ | — | — |
| started_on | DATE | — | NULL | — |
| offer_shown | BOOLEAN | ○ | FALSE | — |
| signup_started | BOOLEAN | ○ | FALSE | — |
| registered | BOOLEAN | ○ | FALSE | — |

- `UNIQUE KEY uk_guest_sessions_token_hash (token_hash)`
- `KEY idx_guest_sessions_expiry (expires_at, id)`

### 4.24 `guest_diagnoses` — ゲスト診断

| カラム | 型 | 必須 | 初期値・自動設定 | キー |
|---|---|---|---|---|
| id | BIGINT UNSIGNED | ○ | AUTO_INCREMENT | PK |
| guest_id | BIGINT UNSIGNED | ○ | — | FK → guest_sessions.id |
| taken_at | DATETIME(6) | ○ | — | — |
| choices_json | TEXT | ○ | — | — |
| scores_json | TEXT | ○ | — | — |

- `KEY idx_guest_diagnoses_latest (guest_id, taken_at, id)`
- `CONSTRAINT fk_guest_diagnoses_guest FOREIGN KEY (guest_id) REFERENCES guest_sessions(id) ON DELETE CASCADE`

### 4.25 `guest_favorites` — ゲストの気になる銘柄

| カラム | 型 | 必須 | 初期値・自動設定 | キー |
|---|---|---|---|---|
| guest_id | BIGINT UNSIGNED | ○ | — | PK、FK → guest_sessions.id |
| sake_id | BIGINT UNSIGNED | ○ | — | PK、FK → sake.id |
| created_at | DATETIME(6) | ○ | — | — |

- `KEY idx_guest_favorites_latest (guest_id, created_at, sake_id)`
- `CONSTRAINT fk_guest_favorites_guest FOREIGN KEY (guest_id) REFERENCES guest_sessions(id) ON DELETE CASCADE`
- `CONSTRAINT fk_guest_favorites_sake FOREIGN KEY (sake_id) REFERENCES sake(id) ON DELETE CASCADE`

### 4.26 `guest_search_interests` — ゲストの検索タグ

| カラム | 型 | 必須 | 初期値・自動設定 | キー |
|---|---|---|---|---|
| guest_id | BIGINT UNSIGNED | ○ | — | PK、FK → guest_sessions.id |
| tag_id | BIGINT UNSIGNED | ○ | — | PK、FK → tags.id |
| seen_on | DATE | ○ | — | — |

- `KEY idx_guest_search_interests_age (seen_on)`
- `CONSTRAINT fk_guest_search_interests_guest FOREIGN KEY (guest_id) REFERENCES guest_sessions(id) ON DELETE CASCADE`
- `CONSTRAINT fk_guest_search_interests_tag FOREIGN KEY (tag_id) REFERENCES tags(id) ON DELETE CASCADE`

### 4.27 `guest_signup_links` — 新規登録の関連付け

| カラム | 型 | 必須 | 初期値・自動設定 | キー |
|---|---|---|---|---|
| user_id | BIGINT UNSIGNED | ○ | — | PK、FK → users.id |
| guest_id | BIGINT UNSIGNED | ○ | — | FK → guest_sessions.id |

- `CONSTRAINT fk_guest_signup_links_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE`
- `CONSTRAINT fk_guest_signup_links_guest FOREIGN KEY (guest_id) REFERENCES guest_sessions(id) ON DELETE CASCADE`

### 4.28 `guest_funnel_daily` — 利用開始日別の移行件数

| カラム | 型 | 必須 | 初期値・自動設定 | キー |
|---|---|---|---|---|
| started_on | DATE | ○ | — | PK |
| started | BIGINT UNSIGNED | ○ | — | — |
| offer_shown | BIGINT UNSIGNED | ○ | — | — |
| signup_started | BIGINT UNSIGNED | ○ | — | — |
| registered | BIGINT UNSIGNED | ○ | — | — |
| transferred | BIGINT UNSIGNED | ○ | — | — |

### 4.29 `member_search_interests` — 会員の検索タグ

| カラム | 型 | 必須 | 初期値・自動設定 | キー |
|---|---|---|---|---|
| user_id | BIGINT UNSIGNED | ○ | — | PK、FK → users.id |
| tag_id | BIGINT UNSIGNED | ○ | — | PK、FK → tags.id |
| seen_on | DATE | ○ | — | — |

- `KEY idx_member_search_interests_tag (tag_id)`
- `KEY idx_member_search_interests_seen (seen_on)`
- `CONSTRAINT fk_member_search_interests_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE`
- `CONSTRAINT fk_member_search_interests_tag FOREIGN KEY (tag_id) REFERENCES tags(id) ON DELETE CASCADE`

ゲスト側の記録と登録対応はゲスト行に従い削除します。銘柄・タグ・会員を参照する外部キーも親削除時はCASCADEとします。認証後の移行は会員とゲストの行をロックして実行します。初回の診断完了・有効なタグ検索・銘柄保存時にguest_sessionsと記録を一緒に作成します。有効なゲスト行は再利用します。期限は最初の保存から30日で、期限切れと引き継ぎ時に記録を削除し、対象分の件数を日別表に加えます。検索タグは推薦で直近14日間を参照し、古い日付の行を定期削除します。DDLの各列は [guest_schema.sql](../data/guest_schema.sql) と [member_search_interests_schema.sql](../data/member_search_interests_schema.sql) に定義しています。

### 4.30 `user_passkeys` — 会員用パスキー

| カラム | 型 | 必須 | 初期値・自動設定 | キー |
| --- | --- | --- | --- | --- |
| user_id | BIGINT UNSIGNED | ○ | — | PK・FK |
| user_handle | BINARY(32) | ○ | — | 一意 |
| credential_id | VARBINARY(1023) | ○ | — | 一意 |
| public_key | BLOB | ○ | — | — |
| sign_count | BIGINT UNSIGNED | ○ | — | — |
| account_version | BINARY(32) | ○ | — | — |
| created_at | TIMESTAMP | ○ | CURRENT_TIMESTAMP | — |

認証済み・仮パスワードでない一般会員1人につき最大1件です。user_idはusers.idを参照し、退会時はON DELETE CASCADEで削除します。user_handleとcredential_idはそれぞれ一意で、秘密鍵は端末側で管理しサーバーに保存しません。account_versionは現在のパスワードハッシュとメールアドレスから計算したSHA-256の32バイトで、変更・再設定後の古い鍵を拒否します。sign_countは認証成功時に行ロック下で更新します。既存DBにはdata/user_passkeys_schema.sqlを使います。利用コードは-Ppasskeys指定時だけ有効で、通常構成のJPA validateではこのJDBC専用表を検証しません。今回の確認対象はDDL・コードで、実DBへの適用と追加構成のビルド・実機認証は未確認です。

### 4.31 `survey_responses`　利用後アンケート

| カラム | 型 | 必須 | 初期値・自動設定 | キー・制約 |
| --- | --- | --- | --- | --- |
| id | BIGINT UNSIGNED | ○ | AUTO_INCREMENT | PK |
| found_sake | TINYINT UNSIGNED | ○ | — | CHECK 1〜6 |
| reason_agreement | TINYINT UNSIGNED | ○ | — | CHECK 1〜7 |
| ease_of_choice | TINYINT UNSIGNED | ○ | — | CHECK 1〜6 |
| experience | TINYINT UNSIGNED | ○ | — | CHECK 1〜3 |
| feedback | VARCHAR(500) | — | NULL | — |

選択肢は質問票の上から1始まりで保存します。Q1〜Q3の6は「判断できない」、Q2の7は「推薦理由を見ていない」です。Q4は1が「一度もない」、2が「数回ある」、3が「何度もある」です。Q5の空欄・空白だけの回答はNULLです。idは回答行の管理にだけ使い、会員・ゲスト・診断への外部キー、IPアドレス、回答時刻を持ちません。

集計と自由記述は管理者だけが確認します。退会処理の対象に含めず、2027年1月25日までに運用者が個別回答を削除します。研究用には個人を特定できない集計結果を残します。

## 5. 機能と保存ルール

- 管理者権限：`users.admin` を真偽値として管理します。初期値0は一般ユーザー、1は管理者です。初期管理者の作成は明示的な初回設定だけで行い、既存会員の上書き・昇格は行いません。旧既定パスワードの管理者レコードは自動変更せず、ログインと残ったセッションを拒否します。移行時に新管理者を作成し、旧管理者の権限をどう扱うか明示的に決めます。
- 会員登録では一意のメールアドレスだけを受け付け、`email_verified=0` の保存とSMTP送信を同じトランザクションで行います。メール確認時に本人が設定した表示名とBCryptハッシュを保存します。用途の記録がない旧方式の認証待ちでは、登録時または変更前のパスワードを照合し、既存のハッシュを維持します。
- メール認証は32バイト乱数を使い、用途を含むトークンのSHA-256ハッシュを保存します。新規登録用は先頭を `h`、メール変更用は `g` に置き換え、同じ64文字の列を使います。旧方式の64桁の16進ハッシュは用途の記録がないため、メール変更と同様に既存のパスワードを照合します。有効期間は24時間で、確定後にハッシュと期限を消去します。認証確定と再送ではusers行をロックします。再送は未認証かつ60秒以上経過した場合に用途を引き継いで行い、成功時に古いトークンを無効にします。
- メール変更：未認証化、未使用のパスワード再設定トークンの無効化、新しいメールアドレスへのSMTP送信を同じトランザクションに含めます。失敗時は元のメールアドレス・認証状態・トークン情報を保持します。送信成功時はログアウトします。メールの変更用リンクと現在のパスワードで認証を確定し、既存のハッシュを保持します。旧方式のリンクから認証する場合も既存のパスワードが必要です。
- パスワード再設定：認証済み会員の行をロックし、60秒間隔で32バイト乱数のURL-safeトークンを発行します。SHA-256の64文字ハッシュと30分の期限・送信日時だけを保存し、旧パスワードを維持します。SMTP失敗時はロールバックし、再送成功時だけ旧リンクを失効させます。CSRF保護付きPOSTで行ロック下に未使用・期限内・認証済みを検証し、新ハッシュの保存とトークン消費を同時に行います。GETだけでは変更・消費しません。会員設定からのパスワード変更でも再設定ハッシュ・期限を消去します。
- 管理者TOTP・監査：鍵と使用済み時刻はADMIN_TOTP_DIR、監査ログはSECURITY_LOG_DIRのファイルで保持します。usersへのTOTP秘密鍵列や監査用テーブルは追加しません。回数制限・警告集計はプロセス内メモリーです。
- ガチャ：会員の正のuser_preferencesとsake_tagsから重みを計算します。直近最大10回の結果はHTTPセッション、演出設定はブラウザのlocalStorageへ保持します。抽選履歴・演出設定のDB表は設けません。
- 商品情報補完：標準sake表にpurchase_url列は定義しません。インポート環境で同列が存在する場合だけ互換読取りし、未定義の環境は詳細JSON・説明文・catalog-media.tsv・公式サイトから補います。写真も同台帳で補完します。
- セッションの失効：静的ファイル以外の認証済みリクエストで会員の現在値を取得し、ハッシュ・メールアドレス・認証状態・権限の変更や会員削除で古いセッションを拒否します。追加のセッション管理テーブルは設けません。
- 日本酒検索：`sake` を中心に酒蔵・酒種・タグを参照します。酒蔵は未設定を許容します。
- 人気・閲覧数：公式リンク遷移時の銘柄と正の各タグへ1件ずつ保存します。タグ別件数の合計は総遷移数を上回る場合があります。対象HTMLの表示成功時に日付・パス別のPVを保存し、管理画面・認証画面・静的ファイル等は除外します。集計テーブルに個人情報は保存せず、集計表示は管理者権限で保護します。
- 診断：設問 → 選択肢 → タグの重みを集計します。ログイン中の回答は `diagnosis_sessions` と `diagnosis_answers` に保存します。ゲストの診断の日時、回答、タグ得点は初回から自動保存します。上限に達した場合、今回の結果はHTTPセッションに一時保持します。
- 回答：1回の診断につき同じ設問の回答は1件。選択肢の所属設問との一致はサービスが選択肢から設問を取得して保証しており、現行FKだけでは一致を保証しません。
- 嗜好：集計対象タグの `user_preferences.score` を上書きします。今回の集計に含まれない過去のタグ行は現行実装では残ります。履歴そのものは回答テーブルに保持します。
- お気に入り・いいね：複合主キーで同一ユーザーによる同一対象の重複登録を防止します。
- 通報：同一投稿への同一ユーザーの通報は1件。理由は文字列で保持します。
- レビュー：1ユーザー・1商品につき1件。再登録は更新。評価は1〜5、`published` の初期値は非公開。公開一覧・平均評価は公開レビューのみを集計します。
- 飲酒投稿のデータ構造：商品IDではなく `sake_name` を保存します。カタログ未登録の日本酒についても投稿でき、商品削除や名称変更の影響を受けません。
- プロフィール画像：1ユーザーにつき最大1件。JPEG・PNG・GIFの実形式と2000万画素以下を展開前に検証し、GIFは論理画面と全フレームにも上限を適用します。受信は20MBまで、保存は900KB以下とし、大きい画像は初期長辺1600px以下を目標にJPEGへ圧縮します。小さいGIFは元画像を保持します。画像本体・実形式から決めたMIME・表示位置・拡大率を保存し、今回の検証追加に画像テーブルの変更はありません。

## 6. 設計上の注意と改善候補

以下は現行定義に含まれない改善案です。適用する場合は別途マイグレーションと実装変更が必要です。

| 項目 | 現状 | 改善候補 |
|---|---|---|
| 回答の整合性 | 設問と選択肢を個別のFKで参照 | 選択肢側に `(question_id, id)` の一意キーを設け、回答側から複合FKで参照する |
| 嗜好の更新 | 集計に含まれない古いタグのスコアが残る | 最新診断だけを表すなら、トランザクション内で旧嗜好を削除して今回分に置換する |
| 数値の範囲 | 評価1〜5にCHECKあり | 運用範囲を決定後、度数・タグ重み・画像位置・拡大率にも制約を設ける |
| 診断履歴の保持 | 使用済み設問・選択肢はFKにより削除が制限される | 設問を無効化するフラグや版管理を追加し、回答履歴を維持する |
| 商品の識別 | 商品名が全体で一意 | 同名商品を扱う場合は商品コードなどを導入し、名称の一意制約を見直す |
| 一覧性能 | 投稿・診断履歴はユーザーIDの索引のみ | 実際の件数とクエリ計画に応じて `(user_id, created_at, id)` 等を追加する |
| タイムスタンプ | DATETIMEとTIMESTAMPが混在 | 接続タイムゾーンを統一し、必要に応じて保存方式を統一する |

## 7. 作成SQLと運用

新規DB作成用SQLは [create_issho_no_deai.sql](../data/create_issho_no_deai.sql)、手順は [RESET_DATABASE.md](../data/RESET_DATABASE.md) を参照してください。作成SQLには全31テーブルと日本酒10件、診断4問・選択肢16件、酒種・タグの初期データが含まれます。分岐診断を使用する場合は、その後にdata/diagnosis_branching.sqlで設問6問と選択肢18件を追加する（合計10問・34選択肢、1回の回答は4〜6問）。既存行を保持し、DDLの変更はない。既存の診断データにはdata/diagnosis_neutral_choices.sqlで中立回答4件だけを追加する。choice_tagsは追加せず、過去の回答・嗜好・銘柄を変更しない。ユーザーや投稿・レビューの初期データはありません。酒蔵マスタは空です。集計用テーブルは空の状態から計測を開始します。

`CREATE DATABASE` は同名DBがある場合に失敗します。既存DBの削除・変更はせず、未使用DB名で実行します。旧DB向けの差分SQLは型や照合順序が異なるため、本書の新規作成SQLと混在させないでください。アプリは `ddl-auto=validate` を使用し、起動時にエンティティとDB定義の整合性を検証します。

既存DBで詳細紹介テーブルがない場合は `data/sake_page_details_schema.sql` を適用します。メール認証を追加する既存DBでは、接続先を確認し、バックアップ後、アプリ起動前に `data/email_verification_schema.sql` を適用します。既存ユーザーは `email_verified=1` の初期値で保持します。新規作成SQLにも同じ4列と一意索引を含めます。初期管理者はアプリから認証済みで作ります。適用手順と確認項目は `docs/email-verification.md` を参照してください。初心者ガイドとメジャー候補の追加に伴うDB構造変更はありません。

パスワード再設定は [password_reset_token_schema.sql](../data/password_reset_token_schema.sql) で既存の `users` にNULL許容3列と一意索引を追加します。SQLは `USE` を指定せず、既存会員・パスワードの変更やDB初期化は行いません。実際の接続先とバックアップを確認し、列・索引が未追加のDBへ起動前に一度だけ適用してください。新規作成SQLには同じ3列・索引を含めるため、両方を重複適用しません。旧 `password_reset_schema.sql` は `temporary_password` 列用であり、この差分SQLの代わりにはなりません。`ddl-auto=validate` は維持します。今回の実DB適用・再照合は本書では確認済みとしていません。

安全な管理者移行・バックアップ・公開構成の確認項目は [SECURITY.md](SECURITY.md) と [admin.md](admin.md) を参照してください。

既存DBへ人気・閲覧数集計を追加する場合は、実際の接続先とバックアップを確認して [analytics_schema.sql](../data/analytics_schema.sql) を適用します。既存データは変更せず、集計用3テーブルだけを追加します。`CREATE TABLE IF NOT EXISTS` は既存の異なるテーブル定義を修正する命令ではないため、適用後の列・外部キーを確認します。JPAの `validate` だけではJdbcTemplate用テーブルの存在は検証されません。詳細は [ANALYTICS.md](ANALYTICS.md) を参照してください。

ゲスト保存と個人向け検索の導入では、既存DBに `data/guest_schema.sql` と `data/member_search_interests_schema.sql` を適用してからアプリを起動します。既存データは保持します。2026年11月30日は分離したローカルのMariaDBで、既存版への差分適用と新規作成の両方が29テーブルになることを確認しました。一般公開には新規DBへのカタログ移行を用いました。この段落の差分適用記録は既存DB向けです。

2026年12月17日に作成SQLの30テーブル・外部キー37本を照合した。既存DBに旧紹介表が残っていても新しいアプリは参照しない。削除時は対象DBと件数を確認する。

既存DBには接続先とバックアップを確認した上で [survey_schema.sql](../data/survey_schema.sql) を実行します。2026年12月21日に隔離したMariaDB 10.11.19で、旧30表への差分の再適用と新規作成の両方を検証しました。回答表は同じ6列で、初期の銘柄10件を保持し、新規構成は31表・外部キー37本です。本番DBへの適用は行っていません。

## 8. 2026年10月5日の実DB照合結果

調査先は指定された `http://localhost:8081/phpmyadmin/index.php` です。両DBの「構造」画面と「作成を表示する」で全テーブルの定義を確認しました。認証情報・メールアドレス・パスワードハッシュ等の実レコードは設計書に含めません。

- 2026年10月5日の確認時点で `issho_no_deai` と `newbooze` はともに18テーブルでした。CREATE定義は、テーブルごとのAUTO_INCREMENT現在値を除いて一致しました。データ内容は別です。
- 前版に不足していた `users.admin` を追加しました。実DBでは `created_at` の後に配置されています。現在の作成SQLでは `password_hash` の後に配置されており、列順が異なります。
- `sake_reviews.published` の実型はTINYINT(1)、初期値は0です。SQLのBOOLEAN・FALSEと同等の真偽値表現です。
- 全23本の外部キー、主キー・一意キー・索引、レビュー評価の1〜5 CHECKを確認しました。前版の関係図と削除規則に変更はありません。
- 構造画面の表示行数は `issho_no_deai` が合計87行、`newbooze` が合計120行でした。InnoDBの表示行数は推定値であり、厳密なCOUNT集計ではありません。
- `issho_no_deai` の構造画面では日本酒10行、酒種7行、タグ7行、設問4行、選択肢12行、酒蔵0行と表示されています。マスタの定義は確認済みですが、各商品の名称や価格等の全レコード内容は今回の構造調査の対象外です。

2026年10月9日の改訂では現行DDLとコードの19テーブル構成を反映しました。上記の18テーブル・23外部キーは過去確認時点の記録であり、今回の実DB構造の再照合結果としては扱いません。

今後の定義変更時は、この設計書と新規作成SQL・差分SQLを同時に更新します。第6章の改善候補は提案であり、実DBには適用していません。

## 9 改版履歴

2026年12月21日　第0.9版　ゲスト行を初回の記録と同時に作成する処理を反映。テーブル定義の変更はない。

2026年12月21日　第0.8版　利用後アンケートの独立した回答表と差分SQLを追加。31テーブル、外部キー37本。

2026年12月18日　第0.7版の公開反映　新規公開DBへの日本酒6,230件の移行結果を追記。

2026年12月17日　第0.7版　専用の紹介表を削除し、30テーブル・外部キー37本に更新。

2026年12月16日　第0.6版　31テーブル・37外部キーを静的照合し、パスキーの制約と認証情報変更時の失効、TOTP・監査・ガチャのDB外保存、任意インポート列、既存DBへの未適用範囲を明記。Word・Markdownを同期。

2026年12月14日　第0.5版　会員用パスキーの保存先と移行SQLを追加。

2026年12月14日　第0.4版　銘柄から独立したpairing_items表と既存DB向けの追加手順を記載。

2026年12月6日　第0.3版　720ml価格比較、味の文字表示、短い推薦一覧、保存入口・ガイド復帰を反映。

2026年12月6日　第0.2版　初心者向け評価による推薦配置、中立回答、条件保持と復帰、容量価格・レスポンシブ表示を反映。DB構造変更・公開デプロイは行っていない。

2026年12月1日　第0.1版　版管理を開始。29テーブル・36外部キーをDDLで確認し、ゲスト関連7表の列定義とER関係をMarkdownにも補完。実DB適用・再照合は未実施。旧版を残して0.1ずつ改版する。