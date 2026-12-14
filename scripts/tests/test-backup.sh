#!/bin/bash
# 使い捨ての証明書とダミーSQLで暗号化・改ざん拒否を確認。実DBへの接続はない。
set -euo pipefail
umask 077
cd "$(dirname "$0")/.."
d=$(mktemp -d)
trap 'rm -rf "$d"' EXIT
export BACKUP_DIR="$d/save" BACKUP_KEY="$d/test.key" BACKUP_CERT="$d/test.crt" BACKUP_CNF="$d/test.cnf"
export MARIADB_DUMP="$d/dump" BACKUP_SOCKET="$d/test.sock" OPENSSL_BIN="$(command -v openssl)"
"$OPENSSL_BIN" req -x509 -newkey rsa:2048 -nodes -days 3 -subj /CN=local-test \
    -keyout "$BACKUP_KEY" -out "$BACKUP_CERT" 2>/dev/null
touch "$BACKUP_CNF"
printf '%s\n' '#!/bin/bash' 'echo "SELECT 12345678;"' > "$MARIADB_DUMP"
chmod 700 "$MARIADB_DUMP"
bash backup-local.sh
file=$(find "$BACKUP_DIR" -name '*.cms' -type f)
bash verify-backup.sh "$file"
"$OPENSSL_BIN" cms -decrypt -binary -inform DER -in "$file" -recip "$BACKUP_CERT" -inkey "$BACKUP_KEY" \
    | gzip -dc | grep -qx 'SELECT 12345678;'
python3 - "$file" <<'PY'
from pathlib import Path
import sys
p = Path(sys.argv[1])
data = bytearray(p.read_bytes())
data[-15] ^= 1
p.write_bytes(data)
PY
if bash verify-backup.sh "$file" >/dev/null 2>&1; then exit 1; fi
python3 backup-schedule.py > "$d/config.plist"
plutil -lint "$d/config.plist"
echo '復号内容の一致、改ざん拒否、定期実行定義を確認しました。'
