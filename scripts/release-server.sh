#!/bin/bash
# 新規の公開用サーバーでのみ使用する。外部のWebポートは検査完了まで閉じる。
set -euo pipefail
umask 077
cd /home/ubuntu/nb-stage
step=公開期間
trap 'echo "設定中断 工程 $step / 行 $LINENO" >&2' ERR
# JST 12月18日10時から1月18日0時の直前まで。UTCで比較する。
phase() {
    local now
    now=$(date -u +%Y%m%d%H%M) || return 1
    [[ "$now" =~ ^[0-9]{12}$ && "$now" < 202701171500 ]] || return 1
    if [[ "$now" < 202612180100 ]]; then echo waiting; else echo live; fi
}
phase >/dev/null
step=DB照合
sql() { mariadb --no-defaults --protocol=socket -NB issho_no_deai -e "$1"; }
test "$(sql 'SELECT COUNT(*) FROM sake')" = 6230
test "$(sql "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='pairing_items'")" = 0
test "$(sql 'SELECT COUNT(*) FROM users WHERE admin=0')" = 0
for i in {1..20}; do
    [[ "$(sql 'SELECT COUNT(*) FROM users WHERE admin=1')" = 1 ]] && break
    sleep 1
done
test "$(sql 'SELECT COUNT(*) FROM users WHERE admin=1')" = 1
uid=$(sql 'SELECT id FROM users WHERE admin=1')
[[ "$uid" =~ ^[1-9][0-9]*$ ]]
step=管理者認証
dest=/var/lib/nb-preview/.admin-totp/$uid.key
if [ -e "$dest" ]; then
    cmp -s admin.key "$dest"
else
    install -m600 -o nbpreview -g nbpreview admin.key "$dest"
fi
rm -f admin.key init.sql branch.sql
step=限定確認
for path in / /search '/search?page=1' /diagnosis /gacha /login /signup /privacy /contact /about; do
    curl -fsS -o /dev/null -H 'X-Forwarded-Proto: https' -H "Host: $1" "http://127.0.0.1:8080$path"
done
step=公開用設定
install -m600 public.env /etc/nb-preview/app.env
rm -f public.env
systemctl restart nb-preview
step=公開期間の応答確認
page=$(mktemp)
trap 'rm -f "$page"' EXIT
verified=false
for i in $(seq 1 100); do
    state=$(phase)
    status=$(curl -s --max-time 8 -o "$page" -H 'X-Forwarded-Proto: https' -H "Host: $1" -w '%{http_code}' http://127.0.0.1:8080/ || true)
    if [[ "$state" == waiting && "$status" == 503 ]] && grep -q '2026年12月18日' "$page"; then
        verified=true
        break
    elif [[ "$state" == live && "$status" == 200 ]] && grep -q '日本酒初心者向け好み診断' "$page"; then
        verified=true
        break
    fi
    sleep 2
done
[[ "$verified" == true ]]
step=暗号化バックアップ
install -d -m700 /var/backups/newbooze-public /opt/nb-backup
install -m600 backup.crt /opt/nb-backup/backup.crt
install -m700 backup-local.sh backup-public.sh /opt/nb-backup/
printf '[client]\nuser=root\n' > /opt/nb-backup/backup.cnf
cat >/opt/nb-backup/run <<'RUN'
#!/bin/bash
set -euo pipefail
cd /opt/nb-backup
export BACKUP_DIR=/var/backups/newbooze-public BACKUP_CNF=$PWD/backup.cnf BACKUP_CERT=$PWD/backup.crt
export BACKUP_SOCKET=/run/mysqld/mysqld.sock MARIADB_DUMP=/usr/bin/mariadb-dump OPENSSL_BIN=/usr/bin/openssl
test -S "$BACKUP_SOCKET"
exec /bin/bash ./backup-public.sh
RUN
chmod 700 /opt/nb-backup/run
test -S /run/mysqld/mysqld.sock
openssl x509 -in /opt/nb-backup/backup.crt -noout -checkend 3024000
cat >/etc/systemd/system/nb-backup.service <<'UNIT'
[Unit]
Description=NewBooze encrypted catalog and member backup
After=mariadb.service
[Service]
Type=oneshot
ExecStart=/opt/nb-backup/run
TimeoutStartSec=10min
UNIT
cat >/etc/systemd/system/nb-backup.timer <<'UNIT'
[Unit]
Description=NewBooze daily backup
[Timer]
OnCalendar=*-*-* 03:00:00 Asia/Tokyo
Persistent=true
[Install]
WantedBy=timers.target
UNIT
systemctl daemon-reload
systemctl enable --now nb-backup.timer
for unit in nb-preview nginx mariadb nb-backup.timer; do systemctl is-active --quiet "$unit"; done
phase >/dev/null
echo '銘柄6,230件・管理者1件・一般会員0件・主要10画面・公開期間に応じた応答を確認しました。'
