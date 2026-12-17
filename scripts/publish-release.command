#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
umask 077
export PATH="/opt/homebrew/bin:/usr/local/bin:$PATH"
if [[ ! -s build/release/verified.sha256 ]]; then
    /bin/bash scripts/prepare-release.command
fi
python3 -u scripts/publish-release.py
