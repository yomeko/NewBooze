"""本番管理者の初回登録用。秘密情報は標準入力とローカル登録画面だけで扱う。"""
import base64
from pathlib import Path
import re
import secrets
import subprocess
import sys
import time
from urllib.parse import quote
import webbrowser


def provisioning_uri(seed):
    if len(seed) != 20:
        raise ValueError('鍵の形式が不正です。')
    label = quote('一升の出会い 本番管理者')
    secret = base64.b32encode(seed).decode('ascii')
    return (f'otpauth://totp/NewBooze:{label}?secret={secret}'
            '&issuer=NewBooze&algorithm=SHA1&digits=6&period=30')


def matrix_path(uri):
    from reportlab.graphics.barcode import qrencoder
    qr = qrencoder.QRCode(None, qrencoder.QRErrorCorrectLevel.M)
    qr.addData(uri)
    qr.make()
    n = qr.getModuleCount()
    path = ''.join(f'M{x+4} {y+4}h1v1h-1z' for y in range(n) for x in range(n) if qr.isDark(y, x))
    return f'{n+8}\n{path}'


def qr_svg(seed):
    # Mac上の既存ライブラリを利用し、外部QRサービス・画像ファイル・コマンド引数に鍵を渡さない。
    runtime = Path.home() / '.cache/codex-runtimes/codex-primary-runtime/dependencies/python/bin/python3'
    python = str(runtime) if runtime.is_file() else sys.executable
    try:
        result = subprocess.run([python, '-I', str(Path(__file__).resolve())],
                                input=provisioning_uri(seed), text=True, capture_output=True,
                                timeout=20, check=True)
        size, path = result.stdout.strip().split('\n')
        if not size.isdigit() or not 29 <= int(size) <= 185 or not re.fullmatch(r'[M0-9 hvz-]+', path):
            return ''
    except (ValueError, OSError, subprocess.SubprocessError):
        return ''
    return (f'<svg role="img" aria-label="認証アプリ登録用QRコード" viewBox="0 0 {size} {size}" '
            f'width="{int(size)*4}" height="{int(size)*4}" style="max-width:100%;height:auto" '
            'shape-rendering="crispEdges"><rect width="100%" height="100%" fill="white"/>'
            f'<path d="{path}" fill="black"/></svg>')


def registration_body(body, svg):
    # 既存の登録サーバーが発行したCSRFトークンとエラー表示を維持する。
    before, marker, form = body.partition('<p role="status">')
    if not marker or '<code>' not in before or '<form ' not in form:
        return body
    manual = before.split('<code>', 1)[1].split('</code>', 1)[0]
    action = ('「＋」から「QR コードをスキャン」を選び、下のQRコードを読み取ります。' if svg
              else '「＋」から「セットアップ キーを入力」を選び、下の設定キーを登録します。')
    instructions = (
        '<h1 style="font-size:1.35em;margin:0">一升の出会い｜管理者の初回登録</h1>'
        '<p>① iPhoneで <strong>Google Authenticator</strong> を開きます。<br>② ' + action + '</p>'
        '<div style="text-align:center">' + svg + '</div>'
        '<details' + ('' if svg else ' open') + '><summary>手入力で登録する場合</summary>'
        '<p>アカウント名は「一升の出会い」、種類は「時間ベース」を選び、次の設定キーを入力してください。</p>'
        '<code>' + manual + '</code></details>'
        '<p>③ <strong>iPhoneのアプリに表示された「NewBooze」または「一升の出会い」の6桁</strong>を'
        '下に入力してください。メールやSMSには届きません。数字は30秒ごとに変わります。</p>'
    )
    return (instructions + marker + form.replace('認証アプリの6桁コード', 'iPhoneに表示された6桁')
            .replace(' autofocus', '') + '<p>この画面は5分で終了します。QRコード・設定キー・6桁の数字は共有しないでください。</p>')


def enroll_with_qr(enroll, commit):
    seed = secrets.token_bytes(20)
    svg = qr_svg(seed)
    with enroll.enrollment_server(commit, '一升の出会い 本番管理者', key=seed) as server:
        class RegistrationHandler(server.RequestHandlerClass):
            def reply(self, status, body):
                super().reply(status, registration_body(body, svg))

        server.RequestHandlerClass = RegistrationHandler
        if not webbrowser.open(server.url, new=1):
            raise enroll.EnrollmentError('Macのブラウザを開けませんでした。')
        print('Macの登録画面を開きました。iPhoneのGoogle Authenticatorで登録してください。')
        while not server.complete and server.attempts < 5 and time.monotonic() < server.deadline:
            server.handle_request()
        if server.failed:
            raise enroll.EnrollmentError('登録内容を保存できませんでした。')
        if not server.complete:
            raise enroll.EnrollmentError('5分経過または入力上限のため終了しました。再実行して新しい画面から登録してください。')


if __name__ == '__main__':
    print(matrix_path(sys.stdin.read()))
