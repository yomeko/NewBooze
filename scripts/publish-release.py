"""Macからシドニーに新規の公開用サーバーを準備。プレビューと既存スナップショットは操作しない。"""
from datetime import datetime, timezone
from pathlib import Path
import fcntl
import getpass
import hashlib
import http.client
import importlib.util
import json
import os
import re
import secrets
import ssl
import subprocess as sp
import sys
import tempfile
import time
import zipfile

ROOT = Path(__file__).resolve().parents[1]
LOCAL = ROOT.parent / 'NewBooze'
STATE = Path.home() / '.local/share/newbooze-public-20261218'
RELEASE = ROOT / 'build/release'
START = datetime.fromisoformat('2026-12-18T10:00:00+09:00')
CLOSE = datetime.fromisoformat('2027-01-18T00:00:00+09:00')
END = datetime.fromisoformat('2027-01-25T23:59:59+09:00')
NAME = 'newbooze-public-20261218'
HELPER = LOCAL / 'scripts/newbooze-preview.py'
HELPER_SHA = 'c8d601cbba34daf53680e248360bdba31450fa3688122172da8fd78342665ca8'


def check(ok, message):
    if not ok:
        raise RuntimeError(message)


def helpers():
    # Macにある確認済みの接続処理とUbuntu設定を利用。プレビュー起動処理は呼ばない。
    check(hashlib.sha256(HELPER.read_bytes()).hexdigest() == HELPER_SHA, 'Mac側の接続ツールが変更されています。')
    spec = importlib.util.spec_from_file_location('nb_lightsail', HELPER)
    h = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(h)
    h.NAME, h.STATE, h.META = NAME, STATE, STATE / 'instance.json'
    return h


def verified():
    files = [ROOT / 'build/libs/issho-no-deai-0.0.1-SNAPSHOT.jar', RELEASE / 'catalog.sql']
    records = (RELEASE / 'verified.sha256').read_text().splitlines()
    check(len(records) == len(files), '検査済みファイル数が異なります。')
    for record, path in zip(records, files):
        check(record == hashlib.sha256(path.read_bytes()).hexdigest() + '  ' + str(path.relative_to(ROOT)),
              'テスト後にファイルが変わりました。再検証が必要です。')
    with zipfile.ZipFile(files[0]) as z:
        check(not z.testzip() and 'BOOT-INF/classes/com/example/demo/config/PublicServiceWindow.class' in z.namelist()
              and 'BOOT-INF/classes/application-public.properties' in z.namelist()
              and not any('pairing' in f.lower() or 'application-local' in f or f.endswith(('.env','.key','.sql','.pem'))
                          for f in z.namelist()), 'JAR内容を確認してください。')
    return files


def private_settings(h):
    settings = {}
    for line in (LOCAL / 'application-local.properties').read_text().splitlines():
        k, _, v = line.partition('=')
        if k.strip() in ('app.public.operator-name', 'app.public.contact-email'):
            settings[k.strip()] = v.strip()
    address = settings['app.public.contact-email']
    check(re.fullmatch(r'[A-Za-z0-9._+%-]+@[A-Za-z0-9.-]+\.[a-zA-Z]{2,}', address), '公開窓口が未設定です。')
    operator = re.sub(r'\\u([a-fA-F0-9]{4})', lambda m: chr(int(m[1], 16)), settings['app.public.operator-name'])
    check(operator == '一升の出会い', '運営者名が異なります。')
    return h.mail_config() + 'SITE_OPERATOR_NAME=一升の出会い\nSITE_CONTACT_EMAIL=' + address + '\n'


def status(message):
    # 入力内容・例外の詳細・鍵・接続情報を記録しない。
    with (RELEASE / 'progress.log').open('a', encoding='utf-8') as log:
        print(datetime.now(timezone.utc).isoformat(), message, file=log)
    print(message)


def password_valid(pw):
    if not re.fullmatch(r'[!-~]{12,72}', pw) or any(c in pw for c in ("'", "\\", "$")):
        return False
    if pw.lower().startswith(('password', 'changeme', 'change-me', 'default', 'admin', 'welcome', 'qwerty', 'letmein')):
        return False
    return (sum(bool(re.search(group, pw)) for group in ('[A-Z]', '[a-z]', '[0-9]', '[^A-Za-z0-9]')) >= 3
            and pw not in (pw + pw)[1:-1])


def admin():
    status('管理者メールアドレスの入力待ち')
    while True:
        email = input('本番管理者のメールアドレス（登録用、画面には公開しません） > ').strip()
        if len(email) <= 255 and re.fullmatch(r'[A-Za-z0-9._+%-]+@[A-Za-z0-9.-]+\.[a-zA-Z]{2,}', email):
            break
        print('メールアドレスの形式を確認して再入力してください。')
    status('管理者パスワードの入力待ち')
    while True:
        print('半角12〜72文字。大文字・小文字・数字・記号のうち3種類以上。空白、ドル記号、バックスラッシュ、単一引用符は使用不可。')
        pw = getpass.getpass('本番用の新しい管理パスワード（入力は画面に出ません） > ')
        if not password_valid(pw):
            print('長さ・種類、単純な繰り返しや admin / password 等から始まっていないか確認してください。')
            continue
        if pw == getpass.getpass('もう一度入力 > '):
            break
        print('入力が一致しません。パスワードを再入力してください。')
    key = STATE / 'enrollment/1.key'
    if key.exists():
        status('認証アプリの登録記録があります。再登録は不要です。')
    else:
        from release_qr import enroll_with_qr
        status('認証アプリ登録待ち。iPhoneのGoogle AuthenticatorでMacのQRコードを読み取り、アプリ内の6桁をMacに入力してください。')
        tool = LOCAL / 'scripts/admin_totp_enrollment.py'
        check(hashlib.sha256(tool.read_bytes()).hexdigest() ==
              'bc7545358e9b03b61f94a694345622d9cd3873b91ed8ad5cb3556c0e16383f2d',
              '認証アプリの登録ツールが変更されています。')
        spec = importlib.util.spec_from_file_location('nb_enroll', tool)
        enroll = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(enroll)
        try:
            enroll_with_qr(enroll, lambda secret, step, code: enroll.save_key(key.parent, 1, secret, step))
        except enroll.EnrollmentError as exc:
            raise RuntimeError(str(exc)) from None
    check(key.is_file() and not key.is_symlink(), '認証アプリの登録が完了していません。')
    return 'ADMIN_BOOTSTRAP_ENABLED=true\nADMIN_EMAIL=' + email + "\nADMIN_PASSWORD='" + pw + "'\n", key


def budget(h, account):
    check(h.check_plan(account) >= 48, 'クレジット残高が2か月分のサーバー料金に満たないため中止します。')
    p = h.aws('freetier', 'get-account-plan-state')
    check(p.get('accountPlanType') == 'FREE' and p.get('accountPlanStatus') == 'ACTIVE'
          and datetime.fromisoformat(p['accountPlanExpirationDate'].replace('Z', '+00:00')) > END,
          '無料プランが運用期限まで有効であることを確認できません。')


def phase(now=None):
    now = now or datetime.now(timezone.utc)
    check(now < CLOSE, '2027年1月18日午前0時で受付期間が終了したため、公開できません。')
    return 'waiting' if now < START else 'live'


PAGES = {'/': '日本酒初心者向け好み診断', '/search': '日本酒をさがす', '/search?page=1': '日本酒をさがす',
         '/diagnosis': '好み診断', '/gacha': 'お酒ガチャ', '/signup': '新規登録', '/login': 'ログイン',
         '/admin': None}


def verify_response(ip, path, response, state):
    if state == 'waiting':
        check(response.status == 503 and response.getheader('Retry-After')
              and '2026年12月18日' in response.read().decode(), '公開前の案内が不正です。' + path)
    elif path == '/admin':
        check(response.status in (302, 303) and response.getheader('Location') in ('/login', 'https://' + ip + '/login'),
              '未ログイン時の管理者画面の制限を確認できません。')
    else:
        check(response.status == 200 and PAGES[path] in response.read().decode(),
              f'公開画面の検査に失敗しました。{path} HTTP {response.status}')


def verify_https(ip):
    context = ssl.create_default_context()
    # 検査中に開始時刻をまたいだら全経路を公開中の条件で再検査する。
    for _ in range(2):
        state = phase()
        for path in PAGES:
            c = http.client.HTTPSConnection(ip, timeout=15, context=context)
            try:
                c.request('GET', path, headers={'Accept': 'text/html'})
                response = c.getresponse()
                if phase() != state:
                    break
                verify_response(ip, path, response, state)
            finally:
                c.close()
        else:
            if phase() == state:
                return state
    raise RuntimeError('検査中に公開状態が変わりました。')


def restricted_ports(h, client, *, browser=False):
    # 証明書の検証はHTTPのみ全体に許可。HTTPSの検査はこのMacの接続元に限定。
    rules = {22: [client + '/32']}
    if not browser:
        rules.update({80: ['0.0.0.0/0'], 443: [client + '/32']})
    payload = [dict(fromPort=k, toPort=k, protocol='tcp', cidrs=v) for k, v in rules.items()]
    if browser:
        payload[0]['cidrListAliases'] = ['lightsail-connect']
    h.ls('put-instance-public-ports', '--instance-name', NAME, '--port-infos', json.dumps(payload))
    for _ in range(20):
        states = h.ls('get-instance-port-states', '--instance-name', NAME)['portStates']
        active = [p for p in states if p['state'] == 'open']
        if ({p['fromPort'] for p in active} == rules.keys() and len(active) == len(payload)
                and all(p['fromPort'] == p['toPort'] and p['protocol'] == 'tcp'
                        and p.get('cidrs') == rules[p['fromPort']] and not p.get('ipv6Cidrs')
                        and (p.get('cidrListAliases') or []) == (['lightsail-connect'] if browser else [])
                        for p in active)):
            return
        time.sleep(3)
    raise RuntimeError('一時的な接続元の制限を確認できません。')


def server_ssh(h, ip, tmp, client):
    def has_keys():
        info = h.ls('get-instance-access-details', '--instance-name', NAME, '--protocol', 'ssh')['accessDetails']
        check(info['ipAddress'] == ip and info['username'] == 'ubuntu', 'SSH接続先が異なります。')
        return bool(info.get('hostKeys'))

    if not has_keys():
        status('AWSからSSHホスト鍵が返っていません。照合ができるまでデータは転送しません。')
        print('AWS公式のブラウザSSHだけを一時追加します。Webは閉じたままです。')
        if input('ブラウザSSHを使う場合は「接続」と入力 > ').strip() != '接続':
            raise RuntimeError('SSH接続を中止しました。')
        try:
            restricted_ports(h, client, browser=True)
            print('Lightsail の「' + NAME + '」の端末アイコンをクリックしてください。')
            print('接続後はコマンド入力不要です。鍵の不一致が表示されたら承認せず中止してください。')
            print('https://lightsail.aws.amazon.com/ を開き、最大3分間、鍵の取得を待ちます。')
            import webbrowser
            webbrowser.open('https://lightsail.aws.amazon.com/')
            deadline = time.monotonic() + 180
            while not has_keys():
                check(time.monotonic() < deadline, 'AWSからホスト鍵を取得できませんでした。')
                time.sleep(5)
        finally:
            h.ports(client, False)
    status('AWSのホスト鍵を取得しました。MacからSSH接続を確認します。')
    return h.ssh_client(ip, tmp)


def deploy(h, tmp, meta, account, client, files, mail, credentials, key, cert):
    ip = h.wait_running(meta, account)
    status('接続元を限定し、AWSが提供するホスト鍵と照合します。')
    h.ports(client, False)
    ssh = server_ssh(h, ip, tmp, client)
    config = ('APP_BASE_URL=https://' + ip + '\nADMIN_TOTP_DIR=/var/lib/nb-preview/.admin-totp\n'
              'SPRING_DATASOURCE_URL=jdbc:mysql://127.0.0.1:3306/issho_no_deai?serverTimezone=Asia/Tokyo\n' + mail)
    staging = config + credentials + 'GUEST_MEASUREMENT_ENABLED=false\n'
    public = config + 'ADMIN_BOOTSTRAP_ENABLED=false\nSPRING_PROFILES_ACTIVE=public\n'
    sp.run(ssh + ['umask 077; mkdir -p nb-stage; chmod 700 nb-stage'], check=True)
    for name, source in [('init.sql', files[1]), ('preview.jar', files[0]), ('backup.crt', cert),
                         ('backup-local.sh', ROOT / 'scripts/backup-local.sh'),
                         ('backup-public.sh', ROOT / 'scripts/backup-public.sh'), ('admin.key', key),
                         ('preview.env', staging.encode()), ('public.env', public.encode())]:
        data = source.read_bytes() if isinstance(source, Path) else source
        digest = hashlib.sha256(data).hexdigest()
        sp.run(ssh + [f"umask 077; cat > nb-stage/{name} && echo '{digest}  nb-stage/{name}' | sha256sum -c - >/dev/null"],
               input=data, check=True)
    setup = h.SETUP.replace('__IP__', ip).replace('    mariadb issho_no_deai < branch.sql','')
    setup = setup.replace('install -m640 -o root -g www-data htpasswd /etc/nginx/nb-users', '')
    setup = setup.replace('    mariadb < init.sql', '    mariadb --skip-force --binary-mode --local-infile=0 < init.sql')
    status('本番DBの照合・主要画面の確認・受付時間の設定を進めます。')
    sp.run(ssh + ['sudo -n bash -s'], input=setup.encode(), check=True, timeout=1200)
    sp.run(ssh + ['sudo -n bash -s -- ' + ip], input=(ROOT / 'scripts/release-server.sh').read_bytes(),
           check=True, timeout=360)
    check(h.client_ip() == client, '接続元が変わりました。')
    budget(h, account)
    ssh = h.ssh_client(ip, tmp)
    tls = '\n'.join(line for line in h.TLS.replace('__IP__', ip).splitlines() if 'auth_basic' not in line) + '\n'
    check('auth_basic' not in tls and 'proxy_pass http://127.0.0.1:8080;' in tls, '公開設定が異なります。')
    phase()
    status('HTTPS証明書を取得し、このMacの接続元だけで公開前の検査をします。')
    try:
        restricted_ports(h, client)
        sp.run(ssh + ['sudo -n bash -s'], input=tls.encode(), check=True, timeout=300)
        verify_https(ip)
        budget(h, account)
        check(h.client_ip() == client, '接続元が変わりました。')
        phase()
        # 公開直後に端末が終了しても、初期化処理を既存の運用DBに再適用しない。
        meta['opening'] = True
        h.save(meta)
        h.ports(client, True)
        state = verify_https(ip)
    except BaseException:
        h.ports(client, False)
        meta.pop('opening', None)
        h.save(meta)
        raise
    meta.pop('opening', None)
    meta['ready'] = True
    h.save(meta)
    key.unlink()
    status('一般公開後のHTTPS検査に成功しました。' if state == 'live' else '公開待機を確認しました。')
    print('https://' + ip + '/')
    print('公開後のメール到着と管理者ログインは別途確認してください。')


def main():
    os.umask(0o077)
    os.chdir(ROOT)
    phase()
    h = helpers()
    files = verified()
    mail = private_settings(h)
    STATE.mkdir(mode=0o700, parents=True, exist_ok=True)
    check(not STATE.is_symlink() and STATE.stat().st_uid == os.getuid() and not STATE.stat().st_mode & 0o077,
          '専用作業フォルダの権限を確認してください。')
    with (STATE / 'lock').open('w') as lock, tempfile.TemporaryDirectory(prefix='nb-prod-') as work:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        tmp = Path(work)
        status('無料プラン・リージョン・残高を照合中')
        account = h.identity()
        budget(h, account)
        client = h.client_ip()
        inst = h.find()
        meta = json.loads(h.META.read_text()) if h.META.exists() else None
        if inst:
            h.owned(inst, meta, account)
            check(inst['state']['name'] == 'running', 'サーバーが稼働中ではありません。')
            if meta.get('ready') or meta.get('opening'):
                check(inst.get('publicIpAddress') == meta.get('ip') and meta.get('ip'), '公開IPが異なります。')
                state = verify_https(meta['ip'])
                print('一般公開中です。' if state == 'live' else '公開待機中です。', 'https://' + meta['ip'] + '/')
                return
            ports = h.ls('get-instance-port-states', '--instance-name', NAME)['portStates']
            check(not any(p['state'] == 'open' and p['fromPort'] <= 443 <= p['toPort']
                          and p['protocol'] in ('tcp', 'all', '-1') for p in ports),
                  '既存のHTTPSポートが開いています。運用中のサーバーを保護するため再構築を中止しました。')
            status('作成済みの本番サーバーと照合しました。同じ1台で準備を再開します。')
        else:
            check(not meta, '前の構築記録があります。二重作成を防ぐため中断します。')
            zone, image, plan = h.choose()
            print('シドニーに公開用Lightsailを1台構築します。既存のスナップショットは変更しません。')
            print('作成直後は標準の通信規則が適用されます。')
        print('無料プランのクレジットを使用します。')
        print('個人情報を含まない銘柄・診断データ、公開窓口、Gmail送信設定を転送します。')
        print('IP証明書の取得には https://letsencrypt.org/repository/ の規約への同意が必要です。')
        status('証明書の規約確認待ち')
        print('検査に合格すると、12月18日10時以降は直ちに一般公開します。終了は1月18日午前0時です。')
        if input('規約に同意して進める場合は「公開準備」と入力 > ').strip() != '公開準備':
            status('公開準備の入力がなかったためAWSは変更していません。')
            return
        print('認証アプリの設定キーや確認コードは共有しないでください。')
        credentials, key = admin()
        cert = STATE / 'backup.crt'
        priv = STATE / 'backup.key'
        if not priv.exists() and not cert.exists():
            sp.run(['/opt/homebrew/bin/openssl','req','-x509','-newkey','rsa:3072','-nodes','-days','80',
                    '-subj','/CN=NewBooze-public','-out',str(cert),'-keyout',str(priv)], check=True, capture_output=True)
        check(cert.exists() and priv.exists(), 'バックアップ鍵を確認してください。')
        budget(h, account)
        check(h.identity() == account and h.client_ip() == client, '接続環境が変わりました。')
        phase()
        if not inst:
            check(not h.find(), '同名サーバーがあります。')
            meta = dict(account=account, tag=secrets.token_hex(16), ready=False)
            h.save(meta)
            h.ls('create-instances','--instance-names',NAME,'--availability-zone',zone,'--blueprint-id',image,
                 '--bundle-id',plan,'--ip-address-type','ipv4','--tags','key=NewBoozePreview,value='+meta['tag'])
        deploy(h, tmp, meta, account, client, files, mail, credentials, key, cert)


if __name__ == '__main__':
    try:
        main()
    except (Exception, KeyboardInterrupt) as exc:
        status('準備を中断しました。' + type(exc).__name__)
        print('詳細',str(exc) if isinstance(exc, RuntimeError) else type(exc).__name__)
        if (STATE / 'instance.json').exists():
            print('このMacにサーバーの作成記録があります。Lightsailで稼働状態とAWS SettingsのBillingを確認してください。')
        sys.exit(1)
