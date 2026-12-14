"""macOS用の定期実行定義を標準出力に生成する。インストールやDB操作は行わない。"""
import os
from pathlib import Path
import plistlib
import sys

root = Path(__file__).resolve().parent
settings = {k: os.environ[k] for k in ("BACKUP_DIR", "BACKUP_CNF", "BACKUP_CERT", "BACKUP_SOCKET")}
if any(not Path(value).is_absolute() for value in settings.values()):
    raise SystemExit("絶対パスで指定してください。")
settings.update({k: os.environ[k] for k in ("MARIADB_DUMP", "OPENSSL_BIN") if k in os.environ})
log = str(Path(settings["BACKUP_DIR"]) / "backup.log")
plistlib.dump({"Label": "local.newbooze.backup", "ProgramArguments": ["/bin/bash", str(root / "backup-local.sh")],
               "EnvironmentVariables": settings, "StartCalendarInterval": {"Hour": 3, "Minute": 0},
               "StandardOutPath": log, "StandardErrorPath": log}, sys.stdout.buffer)
