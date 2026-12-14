"""本人の端末で、管理者ごとに認証アプリを登録する。既存の鍵は上書きしない。"""
import base64
import getpass
import hmac
import os
from pathlib import Path
import secrets
import sys
import time


def setup():
    if not sys.stdin.isatty() or not sys.stdout.isatty():
        raise SystemExit("個人用の対話端末から実行してください。")
    uid = int(input("管理者の users.id を入力してください > "))
    if uid <= 0:
        raise SystemExit("IDが不正です。")
    root = Path(os.environ.get("ADMIN_TOTP_DIR", Path(__file__).resolve().parents[1] / ".admin-totp"))
    root.mkdir(mode=0o700, parents=True, exist_ok=True)
    if root.is_symlink() or (os.name == "posix" and root.stat().st_mode & 0o077):
        raise SystemExit("本人だけが読み書きできる専用フォルダを指定してください。")
    key_path = root / f"{uid}.key"
    if key_path.exists():
        raise SystemExit("登録済みです。既存の鍵は変更しません。")
    key = secrets.token_bytes(20)
    print("認証アプリに「一升の出会い」を時間ベースで追加してください。設定キーは共有しないでください。")
    print(base64.b32encode(key).decode("ascii"))
    code = getpass.getpass("アプリに表示される6桁 > ")
    step = int(time.time()) // 30
    digest = hmac.digest(key, step.to_bytes(8, "big"), "sha1")
    index = digest[-1] & 15
    expected = (int.from_bytes(digest[index:index+4], "big") & 0x7fffffff) % 1000000
    if not code.isascii() or not hmac.compare_digest(code, f"{expected:06}"):
        raise SystemExit("確認できませんでした。鍵は保存していません。")
    with open(key_path, "xb", opener=lambda p, flags: os.open(p, flags, 0o600)) as output:
        output.write(base64.b64encode(key))
    print("登録しました。次のコードでログインしてください。")


if __name__ == "__main__":
    setup()
