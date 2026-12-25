"""12月22日の公開版からゲスト抽選対応版へ更新する。AWSの通信規則は変更しない。"""
import argparse
import fcntl
import hashlib
import ipaddress
import json
import os
from pathlib import Path
import re
import runpy
import subprocess as sp
import tempfile
import uuid
import zipfile

ROOT = Path(__file__).resolve().parents[1]
release = runpy.run_path(str(ROOT / 'scripts/publish-release.py'))
check = release['check']
PREVIOUS = '611cf3a4aab09b486b1b48993e1e0f79e0ac28687642893bce1d84ef252c607d'
SOURCE = 'b48ab9cd61fa1568f8db5606138558aebd426815'
LIVE = '/opt/nb-preview/app.jar'
CLASSES = ('controller/HomeController', 'controller/GachaController', 'service/SakeDiscoveryService')


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def verify_jar(before, after):
    check(sha(before) == PREVIOUS, '比較用の12月22日版JARが一致しません。')
    with zipfile.ZipFile(before) as old, zipfile.ZipFile(after) as new:
        names = new.namelist()
        check(len(names) == len(set(names)) and set(names) == set(old.namelist()),
              'JAR内のファイル一覧が変更されています。')
        changed = {name for name in names if old.read(name) != new.read(name)}
        roots = {'BOOT-INF/classes/com/example/demo/' + name for name in CLASSES}
        check(all(root + '.class' in changed for root in roots)
              and all(name.endswith('.class') and name[:-6].split('$')[0] in roots for name in changed),
              'ガチャ以外の変更、または抽選処理の差分不足を検出しました。')
    return sha(after)


def build(work):
    def git(*args):
        return sp.check_output(['git', *args], cwd=ROOT, text=True).strip()

    ref = git('rev-parse', 'HEAD')
    check(git('rev-parse', ref + ':src') == SOURCE, '今回のガチャ更新と異なるソースです。')
    # 未コミットの設定や利用者データは一時ビルドに入れない。
    sp.run(['git', 'archive', '--output=' + str(work / 'app.tar'), ref, 'src', 'gradle', 'gradlew',
            'build.gradle', 'settings.gradle', 'data', 'scripts'], cwd=ROOT, check=True)
    sp.run(['/usr/bin/tar', '-xf', 'app.tar'], cwd=work, check=True)
    script = work / 'scripts/prepare-release.command'
    check(b'--test-only' in script.read_bytes(), '隔離テスト用の手順がないため中止します。')
    env = {k: os.environ[k] for k in ('HOME', 'PATH', 'LANG', 'TMPDIR', 'USER') if k in os.environ}
    result = sp.run(['/bin/bash', str(script), '--test-only'], cwd=work, env=env)
    if result.returncode:
        for name in ('gradle', 'js', 'python'):
            log = work / ('build/release/' + name + '.log')
            if log.exists():
                print(name, '検査結果', ' / '.join(re.findall(r'(?m)^(?:BUILD (?:FAILED|SUCCESSFUL)|'
                      r'\d+ tests completed, \d+ failed|Ran \d+ tests|# fail \d+|FAILED \(.*?\))', log.read_text())))
        raise RuntimeError('隔離テストかビルドに失敗しました。本番は変更していません。')
    name = 'build/libs/issho-no-deai-0.0.1-SNAPSHOT.jar'
    candidate = work / name
    return candidate, verify_jar(ROOT / name, candidate)


def can_connect(states, client):
    ip = ipaddress.IPv4Address(client)
    return any(rule['state'] == 'open' and rule['protocol'] == 'tcp'
               and rule['fromPort'] <= 22 <= rule['toPort']
               and any(ip in ipaddress.ip_network(cidr) for cidr in rule.get('cidrs', []))
               for rule in states)


def target(h):
    try:
        account = h.identity()
    except RuntimeError:
        print('AWSの再認証が必要です。ブラウザで既存のプロジェクトにログインしてください。')
        sp.run([h.AWS, 'login', '--profile', h.PROFILE, '--region', h.REGION],
               env={k: v for k, v in os.environ.items() if not k.startswith('AWS_')}, check=True)
        account = h.identity()
    h.check_plan(account)
    meta = json.loads(h.META.read_text())
    inst = h.find()
    h.owned(inst, meta, account)
    check(meta.get('ready') and meta.get('arn') == inst['arn'] and inst['state']['name'] == 'running'
          and meta.get('ip') == inst.get('publicIpAddress'), '前回の稼働中の公開サーバーと一致しません。')
    ip = str(ipaddress.IPv4Address(meta['ip']))
    states = h.ls('get-instance-port-states', '--instance-name', h.NAME)['portStates']
    check(can_connect(states, h.client_ip()), '現在の回線はSSHの許可対象外です。設定は変更していません。'
          '許可済みの回線に接続して再実行してください。')
    return ip


def public_check(ip):
    for path, marker in [('/', 'お酒ガチャ'), ('/gacha', 'ガチャを引く'),
                         ('/gacha?draw=' + str(uuid.uuid4()), 'ランダムに選んだ一本'),
                         ('/diagnosis', '好み診断'), ('/survey', '利用後アンケート')]:
        body = sp.check_output(['/usr/bin/curl', '-q', '-fsS', '--max-time', '20', '--retry', '2',
                                '-A', 'NewBooze-ReleaseCheckBot/1.0', 'https://' + ip + path])
        check(marker.encode() in body, 'HTTPSの表示を確認できません。' + path.split('?')[0])


def deploy(ssh, ip, jar, digest, script):
    def remote(cmd):
        return sp.check_output(ssh + [cmd], timeout=45, text=True).strip()

    current = remote('sudo -n sha256sum ' + LIVE).split()[0]
    if current == digest:
        public_check(ip)
        print('反映済みです。再起動は不要です。')
        return
    check(current == PREVIOUS, '稼働中のJARが前回の公開版と異なるため、上書きしません。')
    public_check(ip)
    work = remote('sudo -n mktemp -d /opt/nb-preview/.gacha-XXXXXXXX')
    check(re.fullmatch(r'/opt/nb-preview/\.gacha-[a-zA-Z0-9]{8}', work), '退避場所を確認できません。')
    print('旧版の退避先', work)
    for src, name in [(jar, 'candidate.jar'), (script, 'rollout.sh')]:
        with src.open('rb') as fh:
            sp.run(ssh + [f'sudo -n tee {work}/{name} >/dev/null'], stdin=fh, timeout=900, check=True)
        expected = digest if name == 'candidate.jar' else sha(src)
        check(remote(f'sudo -n sha256sum {work}/{name}').split()[0] == expected, '転送内容が一致しません。')
    print('4/4 アプリを切り替え、ホーム・ガチャ・診断・アンケートを確認しています。')
    cmd = f'sudo -n systemd-run --quiet --wait --collect /bin/bash {work}/rollout.sh {work} {PREVIOUS} {digest} {ip}'
    proc = sp.run(ssh + [cmd], timeout=600)
    status = remote(f'sudo -n tail -1 {work}/result.log')
    if status == 'ROLLED_BACK':
        raise RuntimeError('更新後の検査に失敗し、旧版に復旧しました。')
    if status == 'UNCHANGED':
        raise RuntimeError('切り替え前の検査で中止しました。旧版のままです。')
    check(status == 'PUBLISHED' and proc.returncode == 0 and
          remote('sudo -n sha256sum ' + LIVE).split()[0] == digest, '反映状態の確認が必要です。再実行前にresult.logを確認してください。')
    public_check(ip)
    print('AWS反映完了。公開先のHTTPS応答とJARの一致を確認しました。', digest[:12])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--test-only', action='store_true', help='AWSへ接続せず隔離テストとJAR照合まで実施')
    args = parser.parse_args()
    os.umask(0o077)
    with tempfile.TemporaryDirectory(prefix='nb-gacha-', dir='/tmp') as tmp:
        work = Path(tmp)
        print('1/4 一時DBでJava・JavaScript・Pythonのテストを実行します。')
        jar, digest = build(work)
        print('2/4 JARの差分がガチャ関連のクラスだけであることを確認しました。', digest[:12])
        if args.test_only:
            return
        check(release['phase']() == 'live', '公開期間外です。')
        h = release['helpers']()
        with (h.STATE / 'lock').open('a') as lock:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
            print('3/4 シドニーの既存サーバーと接続元を照合します。通信規則は変更しません。')
            ip = target(h)
            keys = work / 'keys'
            keys.mkdir(mode=0o700)
            ssh = h.ssh_client(ip, keys)
            deploy(ssh, ip, jar, digest, work / 'scripts/rollout-guest-gacha.sh')


if __name__ == '__main__':
    try:
        main()
    except RuntimeError as exc:
        raise SystemExit('中断しました。' + str(exc))
    except (OSError, sp.SubprocessError, ValueError, KeyError, zipfile.BadZipFile) as exc:
        raise SystemExit('処理を確認できませんでした。' + type(exc).__name__ +
                         '。切り替え開始後は退避先のresult.logを確認してください。')
