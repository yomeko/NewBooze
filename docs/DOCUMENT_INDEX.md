# 一升の出会い 定義書一覧

更新日：2026年12月16日

現行の「一升の出会い（NewBooze）」を説明する4種類の定義書。提出用Wordは直前の最新版のコピーを更新し、旧版を残した。リポジトリの固定名WordとMarkdownは同じ最新版に同期する。

| 資料 | 最新版 | 直前の版 | Word | Markdown |
|---|---|---|---|---|
| 要件定義書 | 第3.1版 | 第3.0版 | [提出・編集用](REQUIREMENTS.docx) | [本文](REQUIREMENTS.md) |
| 外部設計書 | 第1.9版 | 第1.8版 | [提出・編集用](EXTERNAL_DESIGN.docx) | [本文](EXTERNAL_DESIGN.md) |
| 内部設計書 | 第2.8版 | 第2.7版 | [提出・編集用](INTERNAL_DESIGN.docx) | [本文](INTERNAL_DESIGN.md) |
| DB設計書 | 第0.6版 | 第0.5版 | [提出・編集用](DB_DESIGN.docx) | [本文とER図](DB_DESIGN.md) |

卒業研究フォルダにも「一升の出会い_要件定義書_v3.1.docx」「一升の出会い_外部設計書_v1.9.docx」「一升の出会い_内部設計書_v2.8.docx」「DB設計書_v0.6.docx」を保存する。旧版のファイルと改版履歴は保持する。

## 照合した基準

対象はNewBooze本体。GitHubのmasterの基準コミットは`edd287526f97a1d2b79c68117ef083e40250e82c`（2026年12月14日）。調査開始時のローカルmaster `1760066`は同じファイル内容で、コード・DDLに差分がないことを確認した。今回の作業はこの基準から作成した`docs/latest-specifications-20261216`ブランチで文書だけを変更する。別の作業コピーnewbooze-site、古いZIP、過去の提出資料を現行実装とは扱わない。

| 対象 | 確認結果と主な根拠 |
|---|---|
| ガチャ開始と保持 | GachaController。drawなし・UUID形式外は抽選前画面、UUID形式のdrawと匿名・会員IDで最大10結果をHTTPセッションに保持 |
| 抽選と比較 | HomeController、SakeDiscoveryService。会員の正の保存嗜好がある場合は1＋コサイン類似度で抽選。比較するメジャー候補の選定とは分ける |
| 鏡開きと設定 | sake-discovery.html、gacha-animation.js。演出とスキップの個別設定をlocalStorageで保持し、GIF読込後3600msで結果へ移動 |
| 写真・購入先・タグ | SakeCatalogService、SakePageService、CatalogMedia、detail.html。DB・詳細JSON・説明文・台帳を用途に応じて補完。写真と紹介の下に味わいタグを配置 |
| おつまみ・酒器 | AdminPairingController、PairingService、pairing_items_schema.sql。ADMINが登録し、会員用ページへ掲載 |
| 管理者の認証と監査 | SecurityConfig、AdminTotp、AdminAudit、SecurityEvents。管理者のTOTP、コード再利用防止、監査、設定時の通知、CSP |
| 会員用パスキー | build.gradle、src/passkeys/java。-Ppasskeysで追加する任意構成。認証済み一般会員1人1件、管理者は対象外 |
| DB定義 | data/create_issho_no_deai.sql。31テーブル・外部キー37本。DB設計書の全テーブル・列・キーと照合 |
| 技術構成 | build.gradle、gradle-wrapper.properties。Java 21、Spring Boot 4.1.1、Gradle 9.5.1。版数はこのリポジトリの設定値 |
| 研究・公開計画 | PUBLICATION.mdなどの既存資料。正式な公開・終了日やデータ削除日は決定済みと扱わない |

## 実装と検証の区別

| 区分 | 状況 |
|---|---|
| 通常構成 | 検索、診断、ゲスト保存、登録・認証、マイページ、レビュー、投稿、管理、集計、ガチャ、おつまみ・酒器、TOTP・監査・警告の実装コードを確認 |
| 追加構成・設定が必要 | 会員用パスキー、TOTP鍵の登録、通知メール、暗号化バックアップ、定期実行と依存検査の稼働確認 |
| 未実装 | 現行推薦からの外部AI呼出し、Capacitorでのアプリ配布、サービス終了時の自動停止・全データ自動削除 |
| 今回の検証 | 文書の版数・日付・関連参照、MarkdownとWordの本文・表、DDLとの静的整合性、提出用と固定名Wordの一致、Wordの全ページ表示。同じ書体の埋込フォントを全使用文字で補い、旧版由来の文字欠けを修正 |
| 今回再実行しないもの | アプリのテスト・ビルド・ブラウザ操作、実DB接続・マイグレーション・件数集計、SMTP実送信、パスキー構成のビルド・実機認証、公開環境、バックアップ・復元・定期実行 |

過去のテスト件数、DB照合・追加、メール送信の記録は各文書に元の実施日を付けて保持する。2026年12月16日の実施結果に読み替えない。今回の改版によるアプリ・DDL・保存データの変更はない。

画面一覧・機能一覧・レイアウト・業務フロー・既存の構成図は別資料であり、今回の4定義書の改版対象には含めない。それらを参照するときは作成日と現行画面の差を確認する。
