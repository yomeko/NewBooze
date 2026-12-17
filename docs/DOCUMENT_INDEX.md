# 一升の出会い 定義書一覧

更新日：2026年12月17日

現行の「一升の出会い（NewBooze）」を説明する4種類の定義書。提出用Wordは直前の最新版のコピーを更新し、旧版を残した。リポジトリの固定名WordとMarkdownは同じ最新版に同期する。

| 資料 | 最新版 | 直前の版 | Word | Markdown |
|---|---|---|---|---|
| 要件定義書 | 第3.3版 | 第3.2版 | [提出・編集用](REQUIREMENTS.docx) | [本文](REQUIREMENTS.md) |
| 外部設計書 | 第2.1版 | 第2.0版 | [提出・編集用](EXTERNAL_DESIGN.docx) | [本文](EXTERNAL_DESIGN.md) |
| 内部設計書 | 第3.0版 | 第2.9版 | [提出・編集用](INTERNAL_DESIGN.docx) | [本文](INTERNAL_DESIGN.md) |
| DB設計書 | 第0.7版 | 第0.6版 | [提出・編集用](DB_DESIGN.docx) | [本文とER図](DB_DESIGN.md) |

卒業研究フォルダにも「一升の出会い_要件定義書_v3.3.docx」「一升の出会い_外部設計書_v2.1.docx」「一升の出会い_内部設計書_v3.0.docx」「DB設計書_v0.7.docx」を保存する。旧版のファイルと改版履歴は保持する。

## 照合した基準

対象はNewBoozeの公開候補 release/20261218。

| 対象 | 確認結果と主な根拠 |
|---|---|
| ガチャ開始と保持 | GachaController。drawなし・UUID形式外は抽選前画面、UUID形式のdrawと匿名・会員IDで最大10結果をHTTPセッションに保持 |
| 抽選と比較 | HomeController、SakeDiscoveryService。会員の正の保存嗜好がある場合は1＋コサイン類似度で抽選。比較するメジャー候補の選定とは分ける |
| 鏡開きと設定 | sake-discovery.html、gacha-animation.js。演出とスキップの個別設定をlocalStorageで保持し、GIF読込後3600msで結果へ移動 |
| 写真・購入先・タグ | SakeCatalogService、SakePageService、CatalogMedia、detail.html。DB・詳細JSON・説明文・台帳を用途に応じて補完。写真と紹介の下に味わいタグを配置 |
| 管理者の認証と監査 | SecurityConfig、AdminTotp、AdminAudit、SecurityEvents。管理者のTOTP、コード再利用防止、監査、設定時の通知、CSP |
| 会員用パスキー | build.gradle、src/passkeys/java。-Ppasskeysで追加する任意構成。認証済み一般会員1人1件、管理者は対象外 |
| DB定義 | data/create_issho_no_deai.sql。30テーブル・外部キー37本。DB設計書の全テーブル・列・キーと照合 |
| 技術構成 | build.gradle、gradle-wrapper.properties。Java 21、Spring Boot 4.1.1、Gradle 9.5.1。版数はこのリポジトリの設定値 |
| 研究・公開計画 | PUBLICATION.mdなどの既存資料。公開期間と削除予定は利用者向け案内を参照 |

## 実装と検証の区別

| 区分 | 状況 |
|---|---|
| 通常構成 | 検索、診断、ゲスト保存、登録・認証、マイページ、レビュー、投稿、管理、集計、ガチャ、TOTP・監査・警告の実装コードを確認 |
| 追加構成・設定が必要 | 会員用パスキー、TOTP鍵の登録、通知メール、暗号化バックアップ、定期実行と依存検査の稼働確認 |
| 未実装 | 現行推薦からの外部AI呼出し、Capacitorでのアプリ配布、サーバー停止・データ自動削除 |
| 照合範囲 | コード、画面、作成SQLと文書。公開環境での稼働確認は別途必要 |
