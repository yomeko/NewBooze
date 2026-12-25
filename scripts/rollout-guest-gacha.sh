#!/bin/bash
# systemdの一時ユニットで実行し、SSHが切れても検査と復旧を続ける。
set -Eeuo pipefail
umask 077
cd /opt/nb-preview
work=$1
prev=$2
next=$3
host=$4
[[ $work =~ ^/opt/nb-preview/\.gacha-[[:alnum:]]+$ && -d $work ]]
[[ $prev =~ ^[0-9a-f]{64}$ && $next =~ ^[0-9a-f]{64}$ ]]
[[ $host =~ ^[0-9.]+$ ]]
exec >>"$work/result.log" 2>&1
exec 8>.gacha-update.lock
flock -n 8
check_hash() { printf '%s  %s\n' "$1" "$2" | sha256sum --check --status; }
page() {
    curl -q --noproxy '*' --connect-timeout 3 --max-time 12 -fsS \
        -A 'NewBooze-ReleaseCheckBot/1.0' -H 'Cache-Control: no-cache' "https://$host$1" \
        --connect-to "$host:443:127.0.0.1:443" | grep -F "$2" >/dev/null
}
ready() {
    for i in {1..90}; do
        if page /gacha 'ガチャを引く' 2>/dev/null; then return 0; fi
        sleep 1
    done
    return 1
}
health() {
    systemctl is-active --quiet nb-preview &&
    page / 'お酒ガチャ' && page /gacha 'ガチャを引く' &&
    page "/gacha?draw=$(cat /proc/sys/kernel/random/uuid)" 'ランダムに選んだ一本' &&
    page /diagnosis '好み診断' && page /survey '利用後アンケート'
}
switched=0
recover() {
    trap - EXIT
    if [[ $switched == 1 ]]; then
        if check_hash "$prev" "$work/original.jar" && check_hash "$next" app.jar &&
           mv -fT "$work/original.jar" app.jar && systemctl restart nb-preview &&
           ready && health && check_hash "$prev" app.jar; then
            echo ROLLED_BACK
        else
            echo RESTORE_NEEDS_CHECK
        fi
    else
        echo UNCHANGED
    fi
    exit 1
}
trap recover EXIT
check_hash "$prev" app.jar
check_hash "$next" "$work/candidate.jar"
[[ $(date -u +%Y%m%d%H%M) -lt 202701171500 ]]
systemctl is-active --quiet mariadb
systemctl is-active --quiet nginx
health
cp -p app.jar "$work/original.jar"
check_hash "$prev" "$work/original.jar"
chmod --reference=app.jar "$work/candidate.jar"
chown --reference=app.jar "$work/candidate.jar"
quiet=0
for i in {1..60}; do
    sockets=$(ss -Htn state established '( sport = :8080 )')
    if [[ -z "$sockets" ]]; then quiet=$((quiet+1)); else quiet=0; fi
    if [[ $quiet -ge 3 ]]; then break; fi
    sleep 1
done
if (( quiet < 3 )); then exit 1; fi
check_hash "$prev" app.jar
mv -fT "$work/candidate.jar" app.jar
switched=1
systemctl restart nb-preview
ready
health
check_hash "$next" app.jar
trap - EXIT
echo PUBLISHED
