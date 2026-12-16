#!/bin/bash
# 信頼済みの自前のバックアップを、隔離した検証サーバーの新規DBにのみ復元する。
set -euo pipefail
umask 077
: "${RESTORE_CNF:?検証専用の接続設定が必要です}" "${RESTORE_SOCKET:?検証用ソケットが必要です}"
: "${BACKUP_KEY:?復号用秘密鍵が必要です}" "${BACKUP_CERT:?証明書が必要です}"
dir=$(mktemp -d)
trap 'rm -rf "$dir"' EXIT
cp "${1:?暗号化バックアップを指定してください}" "$dir/input.cms"
bash "$(dirname "$0")/verify-backup.sh" "$dir/input.cms"
db="nb_restore_$(date -u +%Y%m%d%H%M%S)_$$"
client=("${MARIADB_BIN:-mariadb}" --defaults-file="$RESTORE_CNF" --protocol=socket
        --socket="$RESTORE_SOCKET" --skip-force --binary-mode --local-infile=0 --batch -N)
"${client[@]}" -e "CREATE DATABASE $db CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci"
echo "検証用DB $db"
"${OPENSSL_BIN:-/opt/homebrew/bin/openssl}" cms -decrypt -binary -inform DER \
    -in "$dir/input.cms" -recip "$BACKUP_CERT" -inkey "$BACKUP_KEY" | gzip -dc | "${client[@]}" "$db"
count=$("${client[@]}" "$db" -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_type='BASE TABLE'")
[[ "$count" -ge 31 ]] || { echo '復元後の表が不足しています' >&2; exit 1; }
"${client[@]}" "$db" -e 'SELECT COUNT(*) FROM sake HAVING COUNT(*) > 0' | grep -Eq '^[1-9][0-9]*$'
"${client[@]}" "$db" -e 'SELECT (SELECT COUNT(*) FROM sake), (SELECT COUNT(*) FROM users), (SELECT COUNT(*) FROM drink_posts), (SELECT COUNT(*) FROM guest_sessions)'
echo '復元完了。順に日本酒、会員、投稿、ゲストの件数です。取得時点の記録と照合してください。'
