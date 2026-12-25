#!/bin/bash
# 既存の公開サイト専用。初回公開処理・ポート設定変更は行わない。
set -eu
umask 077
cd "$(dirname "$0")/.."
export PATH="/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin"
exec python3 -u scripts/update-guest-gacha.py "$@"
