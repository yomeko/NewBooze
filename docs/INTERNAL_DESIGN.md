# 一升の出会い 内部設計書

版数 第3.5版　更新日 2026年12月25日

本書はNewBoozeの現行コードを根拠に、DBアクセス、画面、クラス、エンドポイント、推薦処理を説明する。初期の暫定設計を置き換え、DB接続・JPA Entity・会員・レビュー・管理画面の実装を反映する。現行DDLは31テーブルで、2026年11月18日時点の22テーブルに、ゲストの保存・移行集計と会員の検索タグを管理する7テーブル、会員用パスキーと利用後アンケートの各1テーブルを追加した。

確認基準日　2026年12月25日。ガチャの抽選処理と利用者の区分を単体テストとMockMvcで確認した。公開時の確認記録はPUBLIC_RELEASE_CHECK.mdを参照する。

## 1 文書の位置づけ

### 1.1 目的と対象

要件定義書 第3.8版の実装を開発チームが把握し、保守と発表の根拠に使えるようにする。関連する外部設計は第2.6版、DB設計は第1.0版を参照する。対象はcom.example.demo配下、テンプレート、静的資産、dataのSQL、JSON設定。診断履歴、飲酒投稿と通報対応、カタログを使う特集画面も対象とする。

### 1.2 更新方針と開発体制

新野が実装、原が発表資料、濵田が資料・収集・調査、池田が進捗管理、出田がデザインを担当する。開発期間は9月から1月末。変更時はコード、DDL、要件定義書、DB設計書を同時に見直す。実DBの過去照合結果と今回のソース確認を区別する。

参照資料：DOCUMENT_INDEX.md、REQUIREMENTS.md、DB_DESIGN.md、BEGINNER_DISCOVERY.md、ANALYTICS.md、data/create_issho_no_deai.sql、data/analytics_schema.sql、data/SAKE_PAGES.md、data/SAKE_IMAGES.md、data/catalog-publication-audit.csv、docs/admin.md、docs/SECURITY.md、docs/PUBLICATION.md、docs/REVIEW_CYCLES_20261207.md。

## 2 システム構成

### 2.1 技術スタック

| 区分 | 採用技術と用途 |
|---|---|
| 言語 | Java 21、HTML、CSS、JavaScript |
| Web | Spring Boot 4.1.1、Spring MVC、Thymeleaf |
| 認証 | Spring Security、BCrypt、HTTPセッション |
| データアクセス | Spring Data JPA、Hibernate、JdbcTemplate |
| DB | MySQL互換DB、MariaDB、InnoDB、utf8mb4_unicode_ci |
| ビルド | Gradle Wrapper 9.5.1、Groovy DSL |
| メール | Spring Mail、設定したSMTPサーバー |
| AI依存 | Spring AI Anthropic 2.0.0、現行推薦では未使用 |
| 検証 | JUnit、Mockito、MockMvc、Node.js、ブラウザ |

### 2.2 アーキテクチャ

Spring SecurityがURL権限とCSRFを確認し、Controllerが入力を受け付け、ServiceとRepositoryでDBから取得・保存した情報をThymeleafへ渡す。主要な関連データはServiceのトランザクション内で表示用recordへ変換する。open-in-view=falseにより、Viewでの暗黙の遅延取得に頼らない。

JPAは基本情報と会員等を扱い、JdbcTemplateはレビューの登録・公開集計や詳細紹介JSONを扱う。管理銘柄登録はJPAとJDBCの処理を同じトランザクションに含める。ガイド本文・出典はguide.htmlで管理する。HomeControllerは存在するsakeIdと許可済み条件から、銘柄・元画面への戻り先を作る。SakeCollectionControllerはcollection.htmlへページ種別と表示データを渡す。ランキングは検索と同じ公開レビュー集計を使い、1〜2件の銘柄に「参考評価」を表示する。空表示には/diagnosisと/searchへのリンクを出す。SakeCollectionServiceは詳細紹介の料理データを使用し、登録された酒蔵名と都道府県をURLエンコードしてGoogle マップの検索リンクを作る。酒種とタグはカタログの検索条件を使う。

本番はAWS Lightsail（シドニー）1台にnginx、Spring Boot、MariaDBを配置する。利用者はnginxへHTTPSで接続し、nginxからアプリへ転送する。認証・再設定の配送にGmail SMTPを使う。

人気・閲覧数はAnalyticsServiceとAnalyticsRepositoryのJdbcTemplateで集計する。SakeOutboundControllerは登録済みの公式URLへの転送時に銘柄と各タグへ加算し、PageViewAnalyticsConfigのInterceptorはHTML描画成功後に日付・パス別PVへ加算する。AdminAnalyticsControllerはADMIN専用トップへ集計用recordを渡す。

### 2.3 パッケージ構成

| パッケージ | 主なクラスと役割 |
|---|---|
| com.example.demo | IsshoNoDeaiApplication |
| controller | Home、Gacha、SakeSearch、Diagnosis、Auth、MyPage、Guest、GuestFunnel、Survey、Admin、AdminPostReport等 |
| service | SakeCatalog、SakeDiscovery、SakePage、SakeInteraction、ProductImagePublication、EmailVerification、PasswordReset、Analytics、Guest、Survey、SearchRecommendation、CatalogMedia等 |
| repository | Spring Data JPA Repository 17クラスとJdbcTemplateのAnalyticsRepository、GuestRepository、MemberSearchInterestRepository、SurveyRepository |
| entity | JPA Entity 17クラスと複合IDクラス |
| model | 表示用Sake、詳細紹介SakePage、旧診断モデル |
| dto | SakePageDto、診断表示、入力フォーム、TastePresentation、日別PVのPageViewChart |
| security | CustomUserDetails、CustomUserDetailsService、AccountSessionValidationFilter、AuthenticationRateLimiterとFilter、AdminTotp、AdminAudit、SecurityEvents、HttpsOnlyFilter |
| validation | Utf8InputLength、Utf8ByteLength、BoundedImageDecoder等の入力検証 |
| config | SecurityConfig、AdminAccountInitializer、PublicationInformation、PageViewAnalyticsConfig、GuestMaintenanceConfig |

src/passkeys/javaのPasskeyController、MemberCredentials、PasskeyViewは-Ppasskeys指定時だけ追加する。Yubico WebAuthn Server Core 2.10.1もこの構成だけに追加し、通常ビルドには含めない。

## 3 データベース設計

### 3.1 方針とテーブル一覧

DDLをdata/create_issho_no_deai.sqlで管理し、Hibernateのddl-auto=validateはEntityに対応する構造を検証する。起動時にテーブルを作成・変更しない。作成SQLの31テーブルのうち、レビュー・詳細紹介・集計・ゲストの保存・会員の検索タグなどはJDBCで扱う。JPAの検証だけではJDBC専用テーブルの適用確認にならない。

| テーブル | 主キー | 主な役割 |
|---|---|---|
| users | id | name、email、password_hash、temporary_password、admin、メール認証状態・認証と再設定の各トークンハッシュ・期限・送信日時 |
| breweries | id | 酒蔵名と都道府県 |
| sake_types | id | 酒種名 |
| tags | id | 特徴名と分類 |
| sake | id | brewery_id、sake_type_id、名称・地域・度数・価格・画像 |
| sake_page_details | sake_id | 詳細紹介のdetail_json |
| user_passkeys | user_id | 会員用パスキーの公開鍵、署名カウンター |
| diagnosis_questions | id | 設問と表示順 |
| diagnosis_choices | id | question_idと選択肢文 |
| choice_tags | choice_idとtag_id | 診断のweight |
| diagnosis_sessions | id | user_idと診断日時 |
| diagnosis_answers | id | session_id、question_id、choice_id |
| sake_tags | sake_idとtag_id | 特徴のscore |
| user_preferences | user_idとtag_id | 嗜好のscore |
| favorites | user_idとsake_id | お気に入り日時 |
| sake_reviews | user_idとsake_id | rating、comment、published、updated_at |
| drink_posts | id | user_id、sake_name、comment、created_at |
| drink_post_likes | user_idとpost_id | 投稿のいいね |
| drink_post_reports | id | 通報者、対象投稿、理由 |
| user_profile_images | user_id | 画像本体・MIME・位置・拡大率 |
| analytics_sake_clicks | sake_id | 銘柄別の公式サイト遷移数 |
| analytics_tag_clicks | tag_idとsake_id | 計測時点のタグ・銘柄別の遷移数 |
| analytics_page_views | view_dateとpage_path | 日本時間の日付・ページパス別PV |
| guest_sessions | id | ゲスト照合用ハッシュ、期限、集計の状態 |
| guest_diagnoses | id | 診断日時、選択肢とタグ得点のスナップショット |
| guest_favorites | guest_idとsake_id | ゲストの保存銘柄 |
| guest_search_interests | guest_idとtag_id | ゲストの明示検索タグと最終日 |
| guest_signup_links | user_id | 登録開始ブラウザと認証待ち会員の対応 |
| guest_funnel_daily | started_on | 利用開始日別の集計 |
| member_search_interests | user_idとtag_id | 会員の明示検索タグと最終日 |
| survey_responses | id | 匿名の利用後アンケート。会員やゲストへの外部キーは持たない |

### 3.2 関係と制約

sakeは任意のbreweriesと必須のsake_typesを参照する。sake_tagsとchoice_tagsが共通tagsを介して銘柄と回答を比較する。会員の診断はsessionsからanswersへ、嗜好はuser_preferencesへ保存する。レビューは星1〜5のCHECKと複合主キーを使う。同じ投稿への同じユーザーの通報は一意制約を持つ。

sake_page_detailsはsakeと最大1対1で、sake_idはBIGINT UNSIGNEDの主キー・外部キー、detail_jsonはLONGTEXT NOT NULL。銘柄削除時はCASCADE。analytics_sake_clicksはsake、analytics_tag_clicksはsakeとtagsを参照し、親削除時はCASCADEとする。現在のsake_tagsへ外部キーを付けず、タグの付け替え後も計測時点の組み合わせを保持する。全DDLの外部キーは37本。カラム・索引・削除規則の詳細はDB_DESIGN.mdを参照する。

### 3.3 保存ルール

ゲストの診断は最初の有効な回答送信から、回答とタグ得点をDBに自動保存する。会員の診断ではセッションと回答を作成し、今回集計したタグの嗜好スコアを上書きする。今回登場しない過去のタグは残る。診断結果の推薦には送信された回答を集計したMapを使う。上限により保存できない結果はHTTPセッションで一時表示する。追加時は簡単診断を残し、6回答を新しい1件として保存する。進捗は各段階で全3問。中立は加点せず、すべて中立でも候補を比較できる。

商品詳細はsake_page_detailsに保存されていれば優先する。なければsake-pages.json、その銘柄も未登録ならDBの基本情報で補完する。レビューは1人・1銘柄で更新し、公開平均・件数・一覧はpublished=1だけを対象とする。

DrinkPostControllerとAdminPostReportControllerはDrinkPostServiceを使う。投稿時は認証済み会員の行をロックし、PostModerationServiceの確認と保存を直列化する。いいね・通報・削除は投稿行をロックする。いいね・通報後は同じ一覧の#post-{id}へ戻り、対象投稿にフォーカスする。対象がなければ案内付きで一覧へ戻す。権限不足は403、管理対象なしは404。いいねは指定状態に更新し、同じ会員の対応待ち通報は重複させない。通報を閉じると通報を削除し、投稿削除はいいねと通報も外部キーで削除する。DiagnosisService.historyは本人分を日時・IDの降順で10件ずつ取得し、回答をID順に一括取得して表示する。旧形式も表示できる。

## 4 画面設計

### 4.1 実装済み画面

| 画面とテンプレート | 主要内容 |
|---|---|
| ホーム home.html | 診断・検索・利用後アンケート、3トピック、ガイド導線、ランダム1件と類似メジャー1件 |
| お酒ガチャ gacha.html | 既存抽選・比較・出典、抽選前画面、利用者別抽選、最大10回分保持、上部の再抽選、鏡開きと演出設定、用語の開閉 |
| ガイド guide.html | 6段階の目次・本文・次の段階・出典、銘柄と元画面への戻り先 |
| 検索 search.html | 現在の検索条件の表示・保持、条件解除、6件のページング |
| 商品 detail.html | 基本情報と容量別価格、紹介、タグ、購入先、レビューとお気に入り |
| 診断 diagnosis.html | 簡単診断と追加診断を各3問ずつ表示。中立回答、戻る・次へ、離脱確認 |
| 結果 diagnosis-result.html | 定番と新しい発見、任意の追加診断、追加後の候補、価格、保存状況、回答説明 |
| 利用後アンケート survey.html | ログイン不要の5問、入力エラー、回答済みの表示 |
| アンケート集計 admin/survey.html | 選択肢別の件数・割合、自由記述の一覧とページ送り |
| 認証 auth配下 | ログイン、会員登録、メール認証の確認・完了・再送、パスワード再設定の要求・確定 |
| マイページ mypage.html | 保存された嗜好と過去タグ保持の説明、お気に入り、プロフィール |
| 診断履歴 diagnosis-history.html | 本人の診断日時と設問・回答 |
| 飲酒投稿 drink-posts.html | 会員向けの一覧と投稿、いいね、通報、本人による削除 |
| 設定 account-settings.html | プロフィール、画像、パスワード、退会 |
| 管理 admin配下 | タグ別件数・銘柄トップ10・タグ別トップ5・日別PVの管理トップ、ユーザー検索、銘柄登録、飲酒投稿の通報と対応 |
| 特集 collection.html | ランキング、関連商品、酒蔵、酒種、タグの案内 |
| 公開案内 about.html、contact.html、external-transmission.html | 研究と終了予定、運営者・窓口の設定状態、外部接続の説明 |
| プライバシー privacy.html | 登録前にも読める情報の利用目的、公開範囲、保存と終了時の扱い |

### 4.2 共通UIと導線

共通のsite-headerと標準dialogのその他メニューを全画面で使う。600px以下では検索入力を省き、検索・診断・初心者ガイドの3つを主ナビに残す。ほかの入口はメニューへまとめ、会員限定表示とログインの目的案内を付ける。ヘッダーのフォーカス枠は金色にする。メニューは枠・文字のない2本線とし、マウスホバーで非モーダル表示する。ボタンからメニューへ移動中は180msの猶予を設け、外へ移動すると閉じる。タッチ・クリックでも開く。Enter・Space・下矢印ではホバー表示中もメニューにフォーカスを移す。閉じるボタン・Escape・外側クリックで閉じ、キー操作ではボタンにフォーカスを戻す。ナビ上部の罫線とヘッダー・メニュー・ホームカードの装飾影は表示しない。ホームのTOPICSの見出しはゴシック体とする。その他メニューのページ一覧では利用後アンケートを先頭に置く。初心者ガイドはホームと共通メニューから開き、商品詳細の選び方はchoose、保存はstore、開封はopenへ直接進める。ガイドは通常のアンカーリンクで、JSなしでも読める。

スマートフォン用の非表示・ドロップダウン指定は.site-header .main-navに限定する。検索のページ送りは現在ページと次の5ページまでの最大6番号と前後の移動リンクを1行で表示する。末尾は残りの番号だけを表示し、幅が足りない場合はボタンの余白を保って横スクロールできる。現在ページにaria-currentを付ける。設定画面のマイページに戻るリンクも全幅で表示する。

home.jsは3記事を左右・ドット・キー・スワイプで切り替える。JavaScript有効時は初期記事を無作為に選び、手動で開始する。再生操作で7秒間隔になり、動きを減らす設定では自動を停止する。sake-comparisonは香り・甘さ・飲み口を文字で示す。未登録は未確認とし、比較用の棒は使わない。検索では紹介だけを開閉欄に置き、写真は開閉にかかわらず表示する。検索・診断の複数操作カードは全面詳細リンクの疑似要素を解除し、個別リンクのフォーカス枠と保存・紹介欄の操作を保つ。検索カードは幅に応じて3・2・1列とし、詳細条件はdetailsで開閉する。SakePageService.pricesForIdsは紹介JSONをID指定で一括取得する。SakePriceComparisonの720ml価格を表示・価格帯・価格順に共用し、比較不能の件数もSakePageDtoへ渡す。SakeSearchQueryは許可した検索条件とfrom=diagnosis、UUID形式のresultIdだけを引き継ぎ、任意URLを戻り先に使わない。GuestControllerは初回の銘柄保存も1回のPOSTで処理し、同じ条件で詳細へ戻す。

## 5 クラスと保存処理

### 5.1 日本酒情報

entity.Sakeはsakeに対応するJPA Entity。酒蔵・酒種はManyToOneで、公開レビューの平均・件数・有無はHibernate Formulaにより読み取り時に計算する。model.Sakeは基本情報、タグMap、公開評価を持つ読み取り用record。SakePageは飲み方・料理・リンク等を持つ紹介用recordで、空項目、重複、不正なURL等を整理する。

SakeCatalogService.searchは空白と#タグ入力を整え、RepositoryのSpring Data Pageを独自recordのSakePageDtoへ変換する。ページは0始まりで、負数は0、範囲超過は最終ページ。検索欄に現在値を表示し、再送信・並べ替え・価格帯追加でも維持する。条件は一括解除できる。詳細へのリンク、レビューのページ送り・並べ替え、類似銘柄と会員操作は検索条件を保持する。詳細の「検索結果に戻る」とページ送りは/search#search-resultsへ移動する。標準順はsort=standardを詳細・保存・ページ送りへ引き継ぎ、初回保存後も同じ順序を保つ。新しい検索での既存の推薦と明示したrecommendedは維持し、ゲスト等には好み順の選択肢を出す。0件では検索語を短くするか条件を外す案内を示す。価格条件がある場合は候補の紹介価格を先に読み、720mlの掲載価格で絞り込み・並び替えてから6件へ分割する。未確認は価格帯から除き、価格順では後置する。価格条件がない通常検索はDBページングを維持する。

詳細の基本情報はmodel.Sakeの酒種・産地・度数を使う。度数が0以下なら未確認とし、登録された参考値である旨を付記する。SakePage.pricesに容量別の税込価格があれば表示し、容量または金額が空なら未確認と表示する。pricesが空ならDBの参考価格を対象容量未確認として表示する。検索・診断カードは720ml価格を優先し、容量・金額が未確認なら比較対象外とする。購入前の公式情報確認を案内する。detail.htmlは既存の容量・掲載価格を購入操作の前にも表示し、容量・価格とchoose・store・openへの確認リンクを近くに置く。共通の保存操作は可視ラベルを操作名にし、ゲストの切替ボタンにはaria-pressedを付ける。

ProductImagePublicationServiceはDBの画像URLを検証し、HTTPSまたは商品写真専用のローカルパスを表示モデルへ渡す。標準設定では台帳への登録・承認の有無で非表示にしない。app.product-images.require-approval=trueの場合は従来どおり銘柄ID・名称・URLの完全一致と許諾情報を確認する。検索・詳細・診断・ホーム比較で共通判定を使用し、元URLは変更しない。

公開用のpublicプロファイルでは、画像台帳の承認を必須にし、ゲスト計測とHTTPS用のセッションCookie設定を有効にする。

2026年10月21日の商品情報確認では、作成SQLの獺祭 純米大吟醸45を15%へ訂正し、既存DB向けcatalog_publication_corrections.sqlに旧値・名称・産地を限定する更新を用意する。sake-pages.jsonには出羽桜 桜花吟醸の720ml・税込1771円と公式URL、八海山 特別本醸造の公式URLを反映する。商品・容量・販売時期を特定できない参考価格は変更しない。DB保存済みの詳細JSONが優先されるため、ファイル更新だけで実DBの表示が変更済みとは扱わない。10銘柄の根拠と未確認事項はcatalog-publication-audit.csv、今回の実DB適用と検証結果はPUBLICATION.mdを参照する。

CatalogMediaはcatalog-media.tsvの銘柄名・産地をキーにし、酒蔵名がある場合はそれも一致する行を採用する。酒蔵名がない場合は候補が1件の場合だけ補完する。SakeCatalogServiceは安全なDB画像URLを優先し、なければ同台帳の画像をProductImagePublicationServiceで検証して表示する。詳細画面には別の有効な台帳画像を代替URLとして渡す。SakeSearchControllerは正のタグをscore降順・同点は名称順で渡し、detail.htmlは紹介文・写真の後にタグ検索リンクを置く。

SakePageService.purchaseLinkForは、詳細JSONの公式購入先、sakeの任意のpurchase_url列、説明文の購入先リンク、CatalogMediaの購入先、詳細JSONの公式URLの順に解決する。purchase_urlはインポート環境にある場合だけ使用する互換経路で、標準作成SQLの必須列にはしない。転送ボタンはSakeOutboundControllerを通り、説明文リンクは直接開く。

### 5.2 認証と本人の情報

AdminTotpはSHA-1・30秒・6桁のTOTPを前後1区間まで照合する。ADMIN_TOTP_DIR（既定./.admin-totp）の管理者ID別.keyと.stepを使い、鍵ファイルの読み取りとファイルロック・使用済み時刻の原子的保存ができなければ拒否する。AdminAuditは/admin配下の操作・対象・結果を記録する。SecurityEventsは5分間に同じIPまたはIDで5回の認証失敗を検知して警告し、回数超過も通知対象とする。通知先とSMTPが設定済みなら非同期送信し、通知の間隔は全体で5分以上とする。監査ログはSECURITY_LOG_DIR配下に保持し、入力内容や認証情報を出さない。app.base-urlがHTTPSの場合はHttpsOnlyFilterで平文を拒否する。CSPはscript-srcをselfに制限する。

パスキー追加構成ではPOST /passkeys/options・loginとPOST /mypage/passkeys/options・register・removeを使う。登録・解除は現在のパスワードを再照合し、認証済み・仮パスワードでない一般会員に限定する。登録・認証のチャレンジはHTTPセッションに120秒、一度限りで保持し、RP ID・origin・署名・端末の本人確認を検証する。MemberCredentialsはuser_passkeysをJDBCで扱い、最大1件の鍵を置き換える。account_versionは会員のパスワードハッシュとメールアドレスから作るSHA-256で、変更後の古い鍵を拒否する。認証成功時は署名カウンターを更新し、HTTPセッションとCSRF状態を更新する。HTTPSまたはhttp://localhostと対応ブラウザが必要。

AuthControllerはメールアドレスを検証し、未認証レコードとトークンの保存、SMTP送信をServiceの同一トランザクションで行う。送信失敗時はロールバックする。この段階ではログインに使えるパスワードは保存しない。メールを受信した利用者が認証画面で表示名と8文字以上・UTF-8で72バイト以内のパスワードを入力し、行ロック下でBCryptハッシュを保存する。入力不正は認証画面に理由を表示する。

認証トークンはSecureRandomの32バイトから作成する。DBにはトークンのハッシュと用途、有効期限、送信日時を保存する。有効期間は24時間で、GET /verify-email?token=は確認画面を表示する。CSRF保護付きPOST /verify-emailで行ロック下に未使用・期限内を確認する。新方式の新規登録では表示名とパスワードを確定する。メール変更と用途の記録がない旧方式の認証待ちでは、現在のパスワードを照合して既存ハッシュを維持する。認証後は使用済みのトークンを消去し、ログイン画面へ案内する。

メール認証とパスワード再設定は、公開ベースURLの検証、トークン生成・ハッシュ化、メール通知を共通化した。用途・有効期間・確定処理は各サービスで管理し、発行済みリンクの形式を維持した。

POST /verify-email/resendは前後の空白を除いたemailの形式と255文字の上限を検証し、未入力は入力エラーを案内する。255文字以内の入力値と結果を一度限りのFlash属性で保持し、URLには含めない。すべての再送POST後はGET /verify-emailへ移動する（PRG）。ページ更新では再送しない。

Serviceは行ロック下で未認証かつ前回送信から60秒以上経過した場合だけ送る。未登録・認証済み・間隔未満・送信成功には同じ条件付きの受付案内を表示し、送信例外は共通のメールエラーを案内する。再送成功時だけトークンの置換が確定して旧リンクが無効になり、失敗時はハッシュ・期限・送信日時を戻す。リンクは受信したHostヘッダーに依存させず、固定設定app.base-urlから構築する。

SecurityConfigとCustomUserDetailsServiceでログインを処理する。CustomUserDetails.isEnabledはemailVerifiedを返す。未認証会員と旧既定パスワードの管理者は拒否する。移行済み会員と初回設定の管理者は認証済みとする。仮パスワード使用中は変更案内付きマイページ、管理者は管理トップへ進む。一般会員は飲酒投稿・会員向け特集・マイページ・設定・診断履歴・銘柄操作の保存済みGETへパスとクエリで戻る。戻り先がなければホームへ進む。仮パスワードは新規発行しない。

CustomUserDetailsはログイン時点のユーザーID・メールアドレス・ハッシュ・認証状態・権限を保持する。AccountSessionValidationFilterは静的ファイルを除く認証済みリクエストでDBを参照し、会員の削除、パスワードハッシュ・メールアドレス・認証状態・権限の変更を確認するとセッションとSecurityContextを破棄し、/login?sessionExpiredへ移す。旧既定パスワードの管理者セッションも拒否する。表示名だけを変更した場合は、認証時点の値をセッションに保持する。同時にパスワードや権限が変更されても、古いセッションは新しい値を引き継がず次の要求で失効する。

MyPageControllerは更新対象のuser_idをログイン情報から取得する。プロフィールと画像、パスワード、退会を扱う。メールアドレス変更はServiceのトランザクション内で未認証化と新しい宛先への送信を行い、未使用のパスワード再設定トークンを無効にする。送信成功後はセッションを終了して確認メールを案内し、SMTP失敗時は変更前のemailと認証状態へロールバックする。パスワード変更と退会では現在のパスワードを照合する。変更するパスワードにも同じUtf8InputLengthの72バイト検証を使い、入力不正は設定画面に説明する。パスワードの照合でもUTF-8の72バイト上限を適用し、BCryptが長い入力の末尾を無視して一致と判定することを防ぐ。パスワード変更時にも未使用の再設定トークンを無効にする。

画像はJPEG・PNG・GIFで最大20MBを受信し、BoundedImageDecoderが実際の画像形式と2000万画素以下をメモリー展開前に確認する。GIFは論理画面と全フレームの寸法も検証し、最初のフレームだけ展開する。壊れた画像は入力エラーにし、保存MIMEは実形式から決める。900KBを超える場合は初期長辺1600px以下を目標にJPEGへ圧縮し、画質と寸法を段階的に下げて900KB以下で保存する。900KB以下のGIFは元のバイト列を保持してアニメーションを維持する。画像変更時は位置・拡大率を中央・等倍へ戻し、表示調整は別フィールドに保存する。

PasswordResetServiceは認証済み会員にだけSecureRandomの32バイトから43文字のURL-safeトークンを発行する。DBにはSHA-256の64文字ハッシュ・30分の期限・送信日時を保存し、会員行のロック下で前回送信から60秒以上あいた場合だけ送る。要求時に既存のpassword_hashを変更しない。再送成功時に旧トークンを置換し、SMTP例外時はトランザクションを戻す。送信先・トークンを含まない共通の受付案内を未登録・未認証・間隔未満・SMTP失敗にも表示し、GETへリダイレクトする。

GET /reset-password?token=は形式を確認し、セッション内のフォーム別の識別子にトークンを紐付けて /reset-password?formId= へ移動する。セッションあたり直近8件を保持する。リンクを開くだけではトークンを消費しない。CSRF保護付きPOST /reset-passwordはフォームIDで対象を選び、新パスワードと確認入力を受け付ける。Serviceはトークンハッシュから会員IDを取得し、主キーで行をロックする。ハッシュ・期限・認証状態を再確認し、BCryptハッシュを保存してtemporary_passwordをfalseにする。成功時は再設定ハッシュと期限を消去し、60秒制限のため送信日時は残す。対象のフォームだけをセッションから除き、/login?passwordResetへ移動する。再設定関連ページはCache-Controlのno-storeとReferrer-Policyのno-referrerを返す。リンクは固定のapp.base-urlを使い、HTTPSまたはlocalhostのHTTPを許可する。

### 5.3 レビューと管理登録

SakeInteractionServiceはJdbcTemplateで本人のレビューと公開一覧を扱う。入力は星1〜5・コメント最大500文字で、登録済みなら更新する。公開一覧は10件、新しい順・評価高い順・低い順で表示する。フォームの公開初期値はtrue、DBの初期値はfalseである。

AdminControllerは酒種・タグ・URL・画像を検証し、銘柄をsaveAndFlush、詳細JSONを保存、選択タグを選択順に応じたscoreで登録する。酒蔵名が新規なら作成する。DB処理はトランザクション化し、保存失敗時は保存済み画像の削除も試みる。商品画像はJPEG・PNG、最大5MB・2000万画素でuploads/sakeへ保存する。

登録フォームはクリックした選択順のtagIdsを送信する。N個選択時は選択順にN、N−1、…、1をsake_tags.scoreへ保存する。解除時は残りの順序で重みを付け直し、再選択時は末尾に追加する。入力エラーでの再表示にも送信された順序を保持する。

### 5.4 認証操作の回数制限

AuthenticationRateLimitFilterはCSRF確認後、認証・SMTP送信より前に次のPOSTを制限する。ログイン成功・失敗にかかわらず、許可された要求を数える。ログインIDの管理キーと認証時の照合には、前後の空白を除いてLocale.ROOTで小文字化した値を使う。DBが同一とみなす表記でも、この比較が一致しなければ認証しない。

| POSTのURL | 制限単位と回数 |
|---|---|
| パスキーの認証 | IPごと各10回／15分 |
| パスキーの管理 | IPごと各5回／15分 |
| /login | IPごと20回／5分、ログインIDごと10回／5分の両方 |
| /signup、/forgot-password | URL・IPごと5回／15分 |
| /reset-password、/verify-email/resend | URL・IPごと10回／15分 |
| /verify-email | IPごと20回／15分 |
| ゲスト自動作成、/guest/start、/diagnosis/save-guest | IPごと合算10回／15分 |
| /diagnosis/result | 会員・匿名ともIPごと30回／15分 |
| /survey | 診断と別にIPごと30回／15分 |

自動作成の制限時は保存を見送り、診断・検索結果を表示する。フィルターでの超過はHTTP 429、待ち時間のRetry-After、no-storeと日本語案内を返す。AuthenticationRateLimiterはIPやログインIDの原文を保持せずSHA-256で管理キーを作り、最大20000件をプロセス内メモリーに保持する。満杯時は有効な制限を追い出さず、新しい要求を待たせる。再起動で記録は消え、複数インスタンスでは共有の制限機構が必要となる。IPはrequest.getRemoteAddr()を使い、X-Forwarded-For等を直接信用しない。単一プロキシのIPに全利用者が集約される構成では正当な利用も同じ制限になるため、公開前に信頼するプロキシと利用者IPの取得方法を決めて検証する。

### 5.5 公開案内と設定

PublicationInformationはapp.public.operator-nameとapp.public.contact-emailを受け取り、前後の空白を除いてHomeControllerから公開案内へ渡す。SITE_OPERATOR_NAMEとSITE_CONTACT_EMAILを環境変数として指定できる。空値は許可し、運営者名は未定、窓口は準備中と表示する。設定された連絡先は形式を起動時に検証し、不正な値を拒否する。テンプレートはテキストをエスケープし、連絡先が設定済みの場合だけmailtoリンクを表示する。問い合わせ受付フォームは作らず、SMTPの送信元情報から運営者名や窓口を推定しない。

about、contact、privacy、external-transmissionは認証不要の専用ページとする。Google Fontsの読み込みではブラウザからGoogleへ接続すること、認証・再設定メールはサーバーが設定済みSMTPへ宛先と本文を渡すこと、外部リンクを開く操作や外部商品写真も別の接続を伴うことを説明する。

publicプロファイルのPublicServiceWindowは、開始前にHTTP 503とRetry-After、終了後に410を返す。期間外は認証・集計・保存の処理へ進まない。公開期間は2026年12月18日午前10時（日本時間）から2027年1月17日まで。2027年1月18日午前0時（日本時間）にサービスとバックアップ作成を停止し、1週間後の2027年1月25日に個人情報を削除する。個人情報を含む保存済みバックアップは2027年1月18日に削除します。匿名研究集計の保持期限と終了手順は別途決定する。退会は既存の本人確認付き削除処理を利用し、連動する会員データの削除とバックアップの扱いを分けて説明する。サーバー停止やデータの自動削除を行う機構は今回追加しない。

### 5.6 公式リンクの人気と閲覧数

SakeOutboundControllerはGET /sake/{id}/outbound/officialで公式URL、/purchaseでSakePageService.purchaseLinkForが解決した購入先をサーバー側で使う。存在しない銘柄・未登録の遷移先は404とし、利用者から任意の転送先URLを受け付けない。302にCache-Control: no-storeを付け、次回のクリックがアプリを通らずキャッシュで転送されるのを防ぐ。紹介文内で直接開く外部リンクはこの計測経路に含めない。

AnalyticsService.recordOfficialClickは@Transactionalで銘柄と、その時点のsake_tags.score > 0の各タグへ1件ずつ加算する。タグの重みは件数に掛けない。AnalyticsRepositoryは加算付きupsertを使用するため、同時アクセスで読取後の上書きによる件数欠落を避ける。現在のタグ対応へ結び直さず記録済みのタグ・銘柄で集計し、DBのORDER BYとLIMIT、タグ別のROW_NUMBERで上位10件・各タグ上位5件に絞る。同数は銘柄IDの昇順とする。

PageViewAnalyticsConfig.PageViewInterceptorは、対象パスのControllerがHTMLを描画した後、例外なし・HTTP 200・text/htmlの場合にだけPVを加算する。AnalyticsRequestPolicyはGETだけを対象とし、Purpose等の先読みヘッダーとbot・spider・crawler・slurp・headlessを含むUser-Agentを除外する。対象ページはANALYTICS.mdに定義し、管理・認証・静的ファイル・転送は含めない。保存パスからクエリを除き、IP・会員ID・User-Agent等は保存しない。ClockをAsia/Tokyoに合わせ、日別集計と直近14日間の0件補完を行う。

AdminAnalyticsControllerは/adminと/admin/でAnalyticsService.Dashboardを取得し、PageViewChart.from(dashboard.dailyViews())で描画座標と目盛りを作る。累計遷移数、累計・当日PV、銘柄トップ10、各タグの件数とトップ5は同じ表示用recordで渡す。PVは横軸を日付、縦軸をPVとする折れ線SVGをThymeleafで描画し、CSSで画面幅に合わせる。当日を含む直近14日間の0件の日も描き、標準details内の表で全14日分の正確な件数を示す。グラフと一覧の表示・開閉はJavaScriptを必要としない。タグごとのトップ5も標準detailsで開閉する。件数の定義とDB保存は変えず、再起動後も集計を引き継ぐ。

転送・PV・管理トップの呼出側はDataAccessExceptionとTransactionExceptionを処理する。転送と表示は継続し、管理トップは取得失敗を0件に置き換えず案内を出す。失敗した集計の種類だけをログに残す。導入前や障害中の過去件数を復元する処理は設けない。

### 5.7 利用後アンケート

ホーム上部と診断結果のおすすめ一覧の前・ページ末尾で、fragments/survey-link.htmlのsurveyLinkを読み込む。「利用後アンケート」と「匿名・全5問」を一つのリンクにまとめ、GET /surveyで回答画面を開く。

SurveyControllerはSurveyFormで選択範囲、各問の単一回答と自由記述の長さを確認する。エラーは入力内容を保持してHTTP 400で返す。送信時はセッション単位で排他制御し、SurveyServiceの保存が成功してから回答済みの印だけをセッションに記録する。成功後と再送信時はGET /surveyへ転送する。セッションが変わると再回答できる。

SurveyRepositoryはJdbcTemplateで選択4問と任意の自由記述を1行に保存する。会員ID、ゲストID、セッションID、IP、回答時刻は記録しない。個別回答と診断・登録移行の照合は行わない。回答画面はPVの集計対象外とする。

survey_periodは変更前が1、変更後が2。全件・変更前・変更後の指定を選択肢集計と自由記述に共通で適用する。管理者の照会では、選択の組み合わせ別の件数から各選択肢の件数を求める。割合は選択範囲の全回答を分母として小数第1位まで表示する。自由記述は空白だけならNULLとし、本文は20件ずつ取得してHTMLエスケープする。保存・取得の障害はHTTP 503で案内し、回答内容をログに残さない。

## 6 エンドポイントと権限

Thymeleafの画面遷移を伴うHTTPエンドポイントとして定義する。保存操作はPOSTとCSRFトークンを使う。公開URL、認証必須URL、ADMIN必須URLはSecurityConfigで区別する。

### 6.1 公開と認証

| メソッド | URL | 処理 |
|---|---|---|
| GET | / | HomeControllerのランダム比較 |
| GET | /gacha | drawなしは抽選前、UUID形式のdrawは会員・ゲスト・匿名を区別して抽選結果を最大10件保持 |
| POST | /search | 明示したタグ検索を記録し、条件付きGETへ移動 |
| GET | /guest | このブラウザの記録、自動保存の案内 |
| POST | /guest/start | 旧画面との互換用に保存を開始し指定画面へ移動 |
| POST | /diagnosis/save-guest | セッション内の未保存結果の保存を再試行 |
| POST | /guest/diagnosis/favorite | 保存元Cookieを照合し診断結果から銘柄保存・解除 |
| POST | /guest/sake/{id}/favorite | 銘柄を保存・解除。初回追加時にCookieを発行 |
| GET | /guide | 初心者ガイド |
| GET | /search | keyword、name、type、taste、priceRange、sort、page |
| GET | /sake/{id} | 商品と公開レビュー、reviewSort、reviewPage |
| GET | /sake/{id}/outbound/official | 登録済みの公式サイトへ転送し、銘柄と各タグを計測 |
| GET | /sake/{id}/outbound/purchase | purchaseLinkForが解決した有効な購入先へ転送し計測。リンクなしは404 |
| GET | /sake/images/{filename} | 商品画像 |
| GET | /sake/reviewers/{userId}/profile-image | 公開レビュー投稿者のプロフィール画像 |
| GET | /diagnosis | 診断設問 |
| POST | /diagnosis/result | 有効な回答を集計し、会員・ゲストの記録を自動保存してGETへ移動 |
| GET | /diagnosis/result | resultIdで一時結果を表示。ID省略時は有効なゲストの最新保存結果を表示 |
| POST | /passkeys/options、/passkeys/login | 追加構成のみ、未ログインで認証開始・確定 |
| GETとPOST | /login | フォームとSpring Security認証 |
| GETとPOST | /signup | 会員登録と確認メール案内 |
| GET | /verify-email | tokenを検証し確認画面を表示、未消費 |
| POST | /verify-email | CSRF付き認証確定、一度限り |
| POST | /verify-email/resend | 再送受付、60秒間隔、GETへ移動 |
| GETとPOST | /forgot-password | 再設定リンクの要求と共通の受付案内 |
| GET | /reset-password | 初回トークンをセッション内のフォームIDに紐付け、IDだけのURLでフォームを表示 |
| POST | /reset-password | CSRF保護付きでフォームIDに対応する新パスワードを確定 |
| POST | /logout | セッションからログアウト |
| GETとPOST | /survey | 匿名・会員とも利用可能。GETで質問または完了画面を表示し、POSTで回答を保存 |

利用後アンケートの送信には通常のCSRF保護と連続送信制限を適用する。

対象なしは404画面で検索・トップへの戻り先を示す。ERROR転送のみ匿名で表示し、例外詳細は出さない。診断の回答が空・重複・未回答・別経路の混入なら保存せず説明付き質問画面を表示する。結果のIDが無効か、セッションまたは利用者が一致しない場合は説明付き質問画面へ戻す。

### 6.2 本人の操作

| メソッド | URL | 処理 |
|---|---|---|
| GET | /mypage | 本人の嗜好とお気に入り |
| GET | /mypage/diagnosis-history | 本人の診断履歴、10件ずつ |
| POST | /mypage/diagnosis/favorite | 会員、診断結果からお気に入り登録・解除 |
| POST | /mypage/passkeys/options、/mypage/passkeys/register、/mypage/passkeys/remove | 追加構成のみ、認証済み一般会員の鍵の登録開始・確定・削除 |
| GET | /mypage/account | アカウント設定 |
| GETとPOST | /mypage/profile-image | 本人画像の取得・保存 |
| POST | /mypage/profile-image/delete | 本人画像削除 |
| POST | /mypage/profile-image/position | 表示位置と拡大率 |
| POST | /mypage/favorites | カタログからお気に入り追加 |
| POST | /mypage/favorites/{sakeId}/delete | お気に入り削除 |
| GETとPOST | /mypage/sake/{id}/favorite | GETで#favoriteへ、POSTで登録・解除 |
| GETとPOST | /mypage/sake/{id}/review | GETで#reviewへ、POSTで評価を保存 |
| POST | /mypage/sake/{id}/review/delete | 本人レビュー削除 |
| POST | /mypage/profile | プロフィール変更、メール変更時は未認証化・送信後ログアウト |
| POST | /mypage/password | パスワード変更 |
| POST | /mypage/account/delete | 本人確認後に退会 |
| GETとPOST | /posts | 会員、飲酒投稿の一覧と作成 |
| POST | /posts/{id}/like、/report、/delete | 会員、いいねの付与・取消、通報、本人の投稿削除 |

### 6.3 管理と案内

| メソッド | URL | 権限と処理 |
|---|---|---|
| GET | /admin、/admin/ | ADMIN、人気・閲覧数の集計と管理メニュー |
| GET | /admin/guest-funnel | ADMIN、利用開始日別の登録・引き継ぎ集計 |
| GET | /admin/survey | ADMIN、全件の集計と自由記述のページ指定 |
| GET | /admin/users | ADMIN、keywordとpage、30件ずつ |
| GETとPOST | /admin/sake/new | ADMIN、銘柄登録 |
| GET | /admin/post-reports | ADMIN、対応待ち通報を20件ずつ確認 |
| POST | /admin/post-reports/{id}/dismiss、/delete-post | ADMIN、通報を閉じる、または投稿を削除 |
| GET | /ranking、/goods | 認証必須、公開レビューの順位・関連商品案内 |
| GET | /brewery-map、/categories、/tags | 公開、登録酒蔵・酒種・味わいタグの案内 |
| GET | /about | 公開、研究の目的・運営者情報・終了予定 |
| GET | /contact | 公開、窓口の設定状態と連絡方法、未設定なら準備中 |
| GET | /external-transmission | 公開、ブラウザの外部接続とサーバーのメール送信 |
| GET | /privacy | 公開、現行機能の情報利用・公開範囲・保存と終了時の扱い |

## 7 推薦とランダム比較

### 7.1 診断のデータフロー

DiagnosisServiceは表示順101〜103と104〜106を別々に取得する。各段階のPOSTで選択肢IDと設問順を検証する。refineには本人の3問の結果IDを使い、セッションに残した3回答を先頭に加えてchoice_tags.weightを合計する。会員の回答はdiagnosis_sessionsとdiagnosis_answersに保存し、user_preferencesの該当タグを更新する。結果は利用者または未ログイン状態に紐付け、HTTPセッションに直近8件まで保持する。UUIDのresultIdでGET /diagnosis/resultへ移動し、表示のみ行う。会員のお気に入りPOSTはセッション内の結果IDと本人を照合し、指定状態に更新して同じカードへ戻す。

recommendは銘柄のタグ得点とのコサイン類似度を降順、同点は銘柄IDを昇順とする。簡単診断は定番リストの内外から各1本、片方がなければ上位2本までを選ぶ。追加後は全体の上位5本までを返す。全問中立では比較用に最大2本とする。全0ベクトルの類似度は0とし、TastePresentationは正の共通タグを推薦理由に使う。quadrantは甘口と辛口、軽快と濃醇の得点比を各軸10〜90%に変換する。香り・うまみ・酸味は推薦に使う。設計根拠・計算式・追加SQLはDIAGNOSIS_DESIGN.mdを参照する。

### 7.2 ホーム・お酒ガチャの抽選とメジャー候補

HomeControllerはGET /の表示ごとに未ログインならdiscoverForGuest(token)、会員ならdiscoverForMember(userId)で抽選する。専用のGachaControllerはdrawがUUID形式でない場合awaitingDraw=trueを返して抽選前画面を表示する。UUID形式の場合だけ小文字化し、匿名はanonymous、ゲストはguest:Cookieのハッシュ値、会員はmember:会員IDを前置したキーを作る。drawは乱数の種やDB保存IDではない。

GachaControllerはHTTPセッション内のLinkedHashMapにキーとDiscoveryを最大10件保持する。同じキーの結果を再利用し、新しいキーだけで利用者に応じた抽選を行う。上限超過は挿入順で最古の結果を除く。同一セッションは同期して重複抽選を防ぎ、空結果は保持しない。セッション失効・上限超過で失われた結果は再抽選する。

SakeDiscoveryServiceはcatalog.allで候補を取得する。ゲストはGuestAccess.tokenでCookieを検証し、GuestService.latestDiagnosisから有効期間内の最新診断を取得する。会員はCookieを使わずUserPreferenceRepositoryを参照する。正の点数のみを残し、未診断・期限切れなどで残らなければThreadLocalRandom.nextIntで等確率に選ぶ。正の点数があれば各候補のweight=1+cosine(嗜好,銘柄タグ)を計算する。全weightの合計からnextDoubleで抽選位置を取り、累積重みで1件を選ぶ。類似度は0〜1、重みは1〜2で、各確率はweight/合計となる。価格・レビュー・ゲストの保存銘柄や検索関心はこの重みに使わない。選択銘柄とsimilarMajorの比較候補をDiscoveryで返す。

home.htmlとgacha.htmlはfragments/sake-discovery.htmlを共有する。専用画面の結果上部にnextDrawを使う再抽選リンクを置く。共通タグ直後のdetailsでTastePresentation.termDescriptionを表示し、用語と詳細リンクを個別に操作できる。gacha.cssは専用画面で使う。鏡開きと演出設定はホーム・専用画面で共有し、gacha-animation.jsを読み込む。

gacha-animation.jsはgacha.option.animationとgacha.option.skipをlocalStorageへon/offで保存し、未設定は両方有効とする。演出無効時はスキップ設定を操作不可にする。通常クリック時はdialogでkagami-gacha.gifを表示し、読み込み完了から3600ms後にlocation.assignで抽選URLへ進む。スキップ有効時はボタンとEscapeで進め、画像エラー時も移動する。JS無効・修飾キー付きクリック・演出無効時は通常リンクとして動く。pagehideでタイマーを解除し、pageshowで開いたdialogを閉じる。設定と演出のためのDBテーブルは作らない。

メジャー候補はmajor-sake.jsonで名称・根拠・商品URL・購入先URL・確認日を持つ。公式の商品情報と購入先を確認し、定番として比較しやすいという編集基準で指定する。DB名称との完全一致で採用する。重複名称、必須値なし、不正なHTTPS URLは起動時に失敗する。外部設定app.major-sakeも使える。

### 7.3 類似度と例外

選んだ銘柄のベクトルをa、候補をbとする。タグ未登録・0・負の値を0に置き換え、全タグの二乗和で正規化して、cosine = Σ(a_t × b_t) / (√Σa_t² × √Σb_t²) を計算する。同じ銘柄IDは除き、正の共通タグがあり類似度が0より大きい候補だけを採用する。最大値を1件、同点はIDの小さい順で選ぶ。

理由は正の共通タグのうち積の大きい順、同点はタグ名順で最大2件。画面では実際の味を保証する数値として表示しない。カタログ0件は登録準備中、候補なし・タグ不足・1件のみは比較準備中。商品詳細のsimilarIdsは従来の編集者指定で、ホームの計算とは独立する。

### 7.4 ゲスト保存と検索の個人向け表示

| 場所 | 入力と処理 |
|---|---|
| GET /guest、POST /guest/start | Cookieからゲストを照合。GETは記録の表示、POSTは期限付きCookieの発行と利用画面への移動。 |
| POST /diagnosis/save-guest、GET /diagnosis/result | セッション内の未保存結果を一度保存できる。結果IDなしのGETでは有効なゲストの最新結果を読み込む。 |
| POST /guest/diagnosis/favorite、POST /guest/sake/{id}/favorite | 銘柄詳細の初回追加ではゲストを作成。既存記録の変更には有効なCookieが必要。 |
| POST /signup、POST /verify-email | 認証待ち会員に開始元を関連付け、確認完了と同じトランザクションで一致したCookieの記録を引き継ぐ。 |
| POST /search、GET /search | 検索画面・ヘッダーから送信した有効なタグを初回から記録してGETへ転送。検索条件で絞った後、おすすめ順だけ診断0.70、保存銘柄0.22、検索タグ0.08で並べてページ分けする。 |
| 診断結果の好みカード | ブラウザでCanvasに描画しPNGに保存。日時・タグの説明・選択した銘柄・メモを含められる。 |
| GET /admin/guest-funnel | ADMIN権限。日本時間の利用開始日で範囲を指定し、登録の各段階・引き継ぎと本登録率を表示する。 |

GuestAutoSaveは未ログインの診断完了、有効なタグ検索、銘柄詳細からの追加で動く。先読みと識別可能なボットは除く。有効なCookieがなければ、ゲスト行と初回の記録を同一トランザクションで保存し、成功時にCookieを発行する。既存の有効なCookieは再発行しない。

GuestAccessは32バイト乱数のURL-safeトークンの形式を検証し、サーバー側の照合にはSHA-256を使う。issho_guestはHttpOnly、SameSite=Laxとし、HTTPSの場合はSecureとする。GuestServiceは固定30日の期限と対象Cookieを照合し、CSRF保護下のPOSTで診断、銘柄、タグ検索を保存する。期限切れのゲスト記録は定期処理で削除し、検索タグは直近14日分を扱う。利用できるのはサービスの提供期間内で、サービスが先に終了すれば30日未満でも利用できない。これらの期限は、終了後の会員データ・バックアップ・匿名研究集計の保持期限を決めるものではない。記録ページから再閲覧できる診断は最新の1件のみと案内し、最大30件の保存上限と区別する。セッション内の保存済み結果もCookieと照合する。初回の転送でCookieが返らないときだけ、同じセッションのフラッシュ属性と結果IDを照合して今回の回答を一時表示する。認証確定後はセッションを更新し、移行済みのCookieを無効にする。既存DBの差分、期限の処理、推薦計算、計測の運用は [GUEST_DISCOVERY.md](GUEST_DISCOVERY.md) を参照する。

自動保存の新規作成とPOST /guest/start、POST /diagnosis/save-guestはguest-startの共通キーでIPごと10回／15分を数える。POST /diagnosis/resultはIPごと30回／15分を別に数え、会員・匿名とも対象にする。CSRF検証後に制限し、GETの結果表示は制限しない。GuestService.saveDiagnosisはゲストの親行をFOR UPDATEでロックし、同じトランザクション内で件数を確認して30件未満の場合だけ追加する。30件以上なら既存の記録を削除・更新せずfalseを返し、Controllerは未保存の結果と日本語の案内を表示する。登録への引き継ぎでも保存済みの最大30件を維持する。スキーマ変更は不要。

## 8 設定と残課題

### 8.1 運用設定

application-local.propertiesで接続設定を上書きできる。DB_USERNAME、DB_PASSWORD等を環境に設定し、接続URLのAsia/Tokyoも確認する。既存DBには必要な差分SQLを適用し、未使用DBへの新規作成はRESET_DATABASE.mdに従う。詳細JSONを保存する既存環境にはsake_page_details_schema.sqlが必要。メール認証では起動前にdata/email_verification_schema.sqlでusersの4列とトークンハッシュの一意索引を追加する。既存ユーザーは認証済みとして保持し、ddl-auto=validateを維持する。

パスワード再設定では起動前にdata/password_reset_token_schema.sqlでusersのNULL許容3列とハッシュの一意索引を追加する。既存ユーザー・パスワードは変更しない。対象DBとバックアップを確認し、未適用のDBに一度だけ実行する。今回の文書更新自体は実DB適用・再照合の完了を意味しない。

人気・閲覧数集計は実際の接続先とバックアップを確認し、起動前にdata/analytics_schema.sqlで3テーブルを追加する。既存テーブルと行を変更・削除しない。定義の適用確認と公開経路での計測確認はANALYTICS.mdの手順で行う。

利用後アンケートは、既存DBの接続先とバックアップを確認してからdata/survey_schema.sqlで回答表を追加する。新規DBの作成SQLには定義を含む。

Gmail SMTPはsmtp.gmail.comの587番、認証有効、STARTTLS必須とし、接続・読み取り・書き込みのタイムアウトを各5000ミリ秒にする。送信元とアプリパスワードはGit管理外のapplication-local.propertiesへローカル入力し、scripts/configure-gmail.pyを使える。通常のGoogleログイン用パスワードは使わない。固定app.base-urlは開発環境でhttp://localhost:8080、公開環境では利用者が到達できるHTTPS URLを設定する。手順と実送信の確認項目はemail-verification.mdを参照する。

AdminAccountInitializerは既定で無効。初回だけADMIN_BOOTSTRAP_ENABLED=trueとADMIN_EMAIL・ADMIN_PASSWORD・ADMIN_NAMEを設定する。メールアドレスと表示名を検証し、パスワードは12文字以上・UTF-8で72バイト以内、英大文字・英小文字・数字・記号のうち3種類以上とし、既知の既定値や単純な繰り返しを拒否する。同じメールアドレスが存在すればパスワード・権限を変更しない。制限した環境で一意のメールアドレスを持つ新管理者を作成し、動作確認後に初期作成を無効にして資格情報設定を除く。旧既定パスワードの管理者はログイン・セッションを拒否するがレコードは自動変更しないため、公開前に旧権限の解除などを明示的に行う。手順はadmin.mdとSECURITY.mdを参照する。

DBとuploads/sake、利用する外部JSONをバックアップする。接続情報・SMTP情報・管理者初期設定は秘密として管理する。HTTPS、Cookie、信頼するプロキシ、複数インスタンスの制限共有は公開先の構成で確認する。

運営者名と問い合わせ先は公開表示用の環境設定から取得する。公開先は https://16.176.18.143/ 。2026年12月18日10時30分に一般公開を確認した。受付終了は2027年1月18日0時（日本時間）。同日にサービスとバックアップ作成を停止し、個人情報を含む保存済みバックアップを削除する。1月25日に本体の個人情報を削除する。停止と削除は運用作業として実施する。

パスキーを有効にする既存DBには、接続先とバックアップを確認してdata/user_passkeys_schema.sqlを適用し、./gradlew -Ppasskeys bootRunまたはbootJarで追加構成を組み立てる。通常構成の起動に同表は必須ではない。管理者TOTP鍵はscripts/setup-admin-totp.pyで別途登録し、Git管理外で保全する。暗号化バックアップ・復号検査・定期実行設定はbackup-local.sh、verify-backup.sh、backup-schedule.py、依存検査は.github/workflows/dependency-audit.ymlとDependabotを参照する。いずれも設定ファイルやスクリプトの追加だけで稼働済みとは扱わない。

### 8.2 検証と残課題

2026年12月21日、隔離したMariaDBで回答表の追加と再適用、匿名回答と集計、権限の確認を行った。同じセッションから4件を同時に送信し、1件だけ保存されることを確認した。

公開前の隔離環境でJUnit 411件、JavaScript 32件、Python 21件とJAR作成が成功した。検証DBで6,230件の日本酒データの移行を確認した。公開後はHTTPSの閲覧と、隔離環境のゲスト集計を確認した。

Gradleの全テストでDB接続・表示・権限・保存・画像等を検証する。追加テストはメジャー候補限定、本人除外、タグ比率、同点、タグ不足、空・1件カタログ、匿名ガイドと比較画面を扱う。JSテストは診断、トピック、プロフィール画像を確認する。PC・スマートフォン幅で目次と比較表示を確認する。2026年12月7日は3役のAIによる評価・修正・検証を5回行い、全327テストとbootJarが成功した。記録はREVIEW_CYCLES_20261207.mdを参照する。実ユーザー評価、公開デプロイ、DBスキーマ適用は実施したと扱わない。

2026年12月9日はガチャページだけを対象に、UI・UX・制作意義の3役による評価・修正・検証を2回（計6評価）行った。詳細から戻ると結果が変わる問題、再抽選操作の位置、共通タグの用語説明を修正し、第2回では新たな必須修正はなかった。関連27テストに加え、検証用の10銘柄入りコピーDB（3307）で全338テスト（失敗・エラー・スキップ0）とbootJarが成功した。今回の評価記録はGACHA_REVIEW_20261209.mdを参照する。実ユーザー調査、公開環境の確認、本番DBへの適用を完了したとは扱わない。

人気・閲覧数のテストはタグ重みによらない加算、タグ変更後の過去集計、ランキングの上限と同点順、日本時間の日付境界と14日間の0件補完、登録済み転送先、管理者権限、ボット・先読み・エラー等の除外、集計障害時の継続を対象とする。ブラウザでは管理トップのPC・スマートフォン表示、タグ別の開閉、日別の折れ線と全14日分の件数一覧、JavaScript無効時の表示を確認する。実行済みの結果は作業完了報告と検証記録で示す。

残る確認は本番メールの実受信、管理者の認証後の操作、定期バックアップの実行、終了時の停止・削除、公開期間の利用者調査である。

## 9 改版履歴

2026年12月25日　第3.5版　ホームと専用ガチャにゲストの最新診断を反映し、抽選結果をゲストごとに区別した。

2026年12月22日　第3.4版　ホームと診断結果で共通のアンケートリンクを使い、メニュー内の表示順を変更した。

2026年12月21日　第3.3版　段階別の回答検証、本人の回答の引き継ぎ、推薦順と集計条件を変更。

2026年12月21日　第3.2版　ゲストの初回保存とCookie発行、再利用、作成回数の制限を更新。

2026年12月21日　第3.1版　アンケートの保存、二重送信防止、権限と集計処理を追加。

2026年12月18日　第3.0版の公開反映　本番構成、メール認証の共通化、廃止クラス、検証結果を反映。

2026年12月17日　第3.0版　おつまみ・酒器の専用ページと登録機能を廃止し、公開開始時刻とバックアップ削除日を反映。

2026年12月16日　第2.9版　公開期間、バックアップ停止日、個人情報の削除日を反映。

2026年12月16日　第2.8版　現行のガチャ開始・利用者別保持・重み付き抽選・鏡開き、商品情報補完、任意パスキー構成と認証・運用条件を反映し、31テーブルの一覧とWord・Markdownを同期。

2026年12月14日　第2.7版　管理者の二要素認証、監査・通知、一般会員の任意のパスキー対応を反映。

2026年12月14日　第2.6版　おつまみ・酒器の登録処理と会員向け表示、登録URL、保存先を追加。

2026年12月9日：第2.5版。ガチャだけの3役評価・修正・検証を2回実施。専用Controllerと最大10回分のセッション内保持、上部の再抽選リンク、共通タグの開閉式説明を追加。ホーム・抽選確率・比較選定・DB構造は維持する。

2026年12月9日：第2.4版。お酒ガチャのGET /gacha、共有テンプレート、匿名アクセス、導線、PV対象を追加。抽選サービス・カタログ取得・DB構造は維持する。

2026年12月7日：第2.3版。3役のAI評価と修正・検証を5回繰り返し、購入前の情報、保存操作、ガイドの移動先、標準順の維持、空結果の案内を更新。DB構造は変更していない。

2026年12月6日：第2.2版。720ml価格比較、味の文字表示、短い候補一覧、保存入口とガイドの復帰を更新。

2026年12月6日：第2.0版から第2.1版へ更新。初心者向けの評価を反映し、推薦の先頭表示、中立回答、検索条件と診断への戻り先、容量・掲載価格、カードとスマートフォンの表示を更新した。関連資料の版番号を統一し、DB構造の変更と公開先へのデプロイは行わない。

2026年12月1日：第1.9版から第2.0版へ更新。要件定義書 第2.3版との参照を統一し、ゲスト保存・検索POST・登録移行集計のエンドポイントと回数制限を一覧にも反映した。更新時は直前の最新版をコピーし、版番号を0.1ずつ進め、本文・ファイル名・関連資料の参照をそろえる。旧版を削除しない。
