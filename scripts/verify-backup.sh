#!/bin/bash
# DBへ接続しない復号・gzip整合性検査。復号結果はファイルに保存しない。
set -euo pipefail
: "${BACKUP_KEY:?復号用秘密鍵が必要です}" "${BACKUP_CERT:?公開証明書が必要です}"
"${OPENSSL_BIN:-/opt/homebrew/bin/openssl}" cms -decrypt -binary -inform DER \
    -in "${1:?バックアップファイルを指定してください}" -recip "$BACKUP_CERT" -inkey "$BACKUP_KEY" | gzip -t
echo '復号とgzip整合性の検査に成功しました。'
