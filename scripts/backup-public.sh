#!/bin/bash
# 公開用の定期実行入口。ローカル開発のバックアップには影響させない。
set -euo pipefail
now=$(TZ=Asia/Tokyo date +%Y%m%d%H%M)
if [[ "$now" < 202612181000 || "$now" > 202701172359 ]]; then
    echo "公開期間外のためバックアップを開始しません。"
    exit 0
fi
exec /bin/bash "$(dirname "$0")/backup-local.sh"
