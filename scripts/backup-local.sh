#!/bin/bash
# ローカルのMariaDBを暗号化して保存する。復号用の秘密鍵や平文SQLは置かない。
set -euo pipefail
umask 077
: "${BACKUP_DIR:?保存先を指定してください}" "${BACKUP_CERT:?公開証明書が必要です}"
: "${BACKUP_CNF:?接続設定が必要です}" "${BACKUP_SOCKET:?ローカルのMariaDBソケットが必要です}"
dump=${MARIADB_DUMP:-/opt/homebrew/opt/mariadb@10.11/bin/mariadb-dump}
openssl=${OPENSSL_BIN:-/opt/homebrew/bin/openssl}
mkdir -p "$BACKUP_DIR"
[[ -f "$BACKUP_CNF" && -f "$BACKUP_CERT" && -x "$dump" && -x "$openssl" ]] || exit 1
"$openssl" x509 -in "$BACKUP_CERT" -checkend 86400 -noout >/dev/null
temp=$(mktemp "$BACKUP_DIR/.pending.XXXXXXXX")
trap 'rm -f "$temp"' EXIT
for attempt in 1 2 3; do
    if "$dump" --defaults-file="$BACKUP_CNF" --protocol=socket --socket="$BACKUP_SOCKET" \
        --single-transaction --quick --hex-blob --skip-lock-tables --skip-add-drop-table --skip-comments issho_no_deai \
        | gzip -c | "$openssl" cms -encrypt -binary -aes-256-gcm -outform DER -stream \
            -out "$temp" "$BACKUP_CERT"; then
        target="$BACKUP_DIR/issho_no_deai-$(date -u +%Y%m%dT%H%M%SZ)-$$.sql.gz.cms"
        ln "$temp" "$target"
        echo "$(date -u +%FT%TZ) バックアップ完了"
        exit 0
    fi
    echo "$(date -u +%FT%TZ) バックアップ失敗 ($attempt/3)" >&2
    if [[ "$attempt" != 3 ]]; then sleep "$((attempt * 2))"; fi
done
exit 1
