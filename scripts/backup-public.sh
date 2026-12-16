#!/bin/bash
# 公開用の定期実行入口。ローカル開発のバックアップには影響させない。
set -euo pipefail
day=$(TZ=Asia/Tokyo date +%Y%m%d)
if [[ "$day" < 20261218 || "$day" > 20270117 ]]; then
    echo "公開期間外のためバックアップを開始しません。"
    exit 0
fi
exec /bin/bash "$(dirname "$0")/backup-local.sh"
