#!/bin/bash
# 検証用MariaDBで全テストとJAR作成を実施。既存DBは銘柄移行と空の旧表の整理だけに使用。
set -euo pipefail
umask 077
cd "$(dirname "$0")/.."
export PATH="/opt/homebrew/opt/mariadb@10.11/bin:/opt/homebrew/bin:$PATH"
export JAVA_HOME="$(/usr/libexec/java_home -v 21)"
mkdir -p build/release
if [[ "${1:-}" != "--test-only" ]]; then
    exec > >(tee build/release/preparation.log) 2>&1
fi
trap 'echo "準備を中断しました。失敗した行 $LINENO"' ERR
work=$(mktemp -d /tmp/nb-test.XXXXXXXX)
pid=''
cleanup() {
    if [[ -n "$pid" ]]; then kill "$pid" 2>/dev/null || true; wait "$pid" || true; fi
    rm -rf "$work"
}
trap cleanup EXIT
echo '1/4 検証専用DBを準備します。通常の3306番はテストに使いません。'
base=/opt/homebrew/opt/mariadb@10.11
port=$(python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1])')
mariadb-install-db --no-defaults --basedir="$base" --datadir="$work/db" --auth-root-authentication-method=socket --skip-test-db >build/release/install.log 2>&1
mariadbd --no-defaults --basedir="$base" --datadir="$work/db" --pid-file="$work/db.pid" --socket="$work/db.sock" --bind-address=127.0.0.1 --port="$port" --log-error="$work/db.log" &
pid=$!
db=(mariadb --no-defaults --skip-force --protocol=socket --socket="$work/db.sock" -u"$(id -un)" -NB)
for i in {1..60}; do
    if "${db[@]}" -e 'SELECT 1' >/dev/null 2>&1; then break; fi
    sleep 1
done
[[ "$("${db[@]}" -e 'SELECT @@port')" = "$port" ]]
"${db[@]}" < data/create_issho_no_deai.sql
"${db[@]}" issho_no_deai < data/diagnosis_quick.sql
pass=$(openssl rand -hex 24)
"${db[@]}" <<SQL
CREATE USER 'nb_test'@'127.0.0.1' IDENTIFIED BY '$pass';
GRANT ALL ON issho_no_deai.* TO 'nb_test'@'127.0.0.1';
SQL
echo '2/4 Java 21 / 全テスト / 実行用JAR'
SPRING_DATASOURCE_URL="jdbc:mysql://127.0.0.1:$port/issho_no_deai?serverTimezone=Asia/Tokyo" \
SPRING_DATASOURCE_USERNAME=nb_test SPRING_DATASOURCE_PASSWORD="$pass" \
MAIL_HOST=127.0.0.1 MAIL_PORT=1025 ADMIN_BOOTSTRAP_ENABLED=false \
./gradlew --no-daemon test bootJar --continue --rerun-tasks > build/release/gradle.log 2>&1 || {
    grep -E 'FAILED|tests completed|BUILD |^> Task|^\* What went wrong' build/release/gradle.log | tail -24
    echo '詳細は build/release/gradle.log を確認してください。'
    exit 1
}
node --test src/test/js/*.test.cjs >build/release/js.log
python3 -m unittest discover -s scripts/tests >build/release/python.log 2>&1
# 既存サーバーのアプリ更新では、通常のローカルDBに触れずにここで終了する。
if [[ "${1:-}" == "--test-only" ]]; then
    echo '隔離DBでのテストとJAR作成が完了しました。'
    exit 0
fi
echo '3/4 日本酒6,230件の移行用SQLを作成します。会員・投稿・履歴は対象外です。'
python3 scripts/prepare-catalog.py "$work"
echo '4/4 検証用DBに移行SQLを読み込み、会員・アンケート回答0件、日本酒6,230件、旧表なしを照合します。'
sed 's/^`*CREATE DATABASE `issho_no_deai`/CREATE DATABASE `nb_catalog_check`/;s/^USE `issho_no_deai`;/USE `nb_catalog_check`;/' "$work/catalog.sql" | "${db[@]}" --local-infile=0 --binary-mode
[[ "$("${db[@]}" nb_catalog_check -e "SELECT (SELECT COUNT(*) FROM sake)=6230 AND (SELECT COUNT(*) FROM users)=0 AND (SELECT COUNT(*) FROM survey_responses)=0 AND (SELECT COUNT(*) FROM diagnosis_questions WHERE sort_order BETWEEN 101 AND 106)=6 AND (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='survey_responses' AND column_name='survey_period')=1 AND COUNT(*)=31 AND SUM(table_name='pairing_items')=0 FROM information_schema.tables WHERE table_schema=DATABASE()")" = 1 ]]
install -m 600 "$work/catalog.sql" build/release/catalog.sql
shasum -a 256 build/libs/*SNAPSHOT.jar build/release/catalog.sql >build/release/verified.sha256
echo '公開候補のテストとDB移行試験が完了しました。AWSは変更していません。'
