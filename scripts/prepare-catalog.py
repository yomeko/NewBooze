"""確認済みのMacのローカルDBから公開用データのみを書き出す。空の旧表以外は変更しない。"""
import os
from pathlib import Path
import runpy
import subprocess
import sys

root = Path(__file__).resolve().parents[1]
work = Path(sys.argv[1])
config = {}
for line in (root / 'src/main/resources/application.properties').read_text().splitlines():
    if line.startswith(('spring.datasource.username=', 'spring.datasource.password=')):
        k, v = line.split('=', 1)
        if v.startswith('${'):
            key, _, default = v[2:-1].partition(':')
            v = os.environ.get(key, default)
        config[k.split('.')[-1]] = v
env = dict(os.environ, MYSQL_PWD=config['password'])
conn = ['--no-defaults', '--protocol=socket', '--socket=/tmp/mysql.sock', '-u' + config['username']]


def query(sql):
    command = ['mariadb', *conn, '--skip-force', '-NB', 'issho_no_deai', '-e', sql]
    return subprocess.check_output(command, env=env, text=True).strip()


info = query("SELECT DATABASE(), @@datadir, VERSION(), COUNT(*) FROM sake").split('\t')
if (len(info) != 4 or info[0] != 'issho_no_deai' or Path(info[1]).resolve() != (Path.home() / 'mariadb-data').resolve()
        or not info[2].startswith('10.11.') or info[3] != '6230'):
    sys.exit('移行元が確認済みのローカルDBと一致しません。')
exporter = runpy.run_path(str(root / 'scripts/export-public-catalog.py'))
dump = subprocess.check_output(['mariadb-dump', *conn, '--single-transaction', '--compact',
    '--skip-triggers', '--skip-extended-insert', '--complete-insert', '--no-create-info',
    '--default-character-set=utf8mb4', '--tz-utc', 'issho_no_deai', *exporter['TABLES']], env=env, encoding='utf-8')
sql, count = exporter['build'](dump)
if count != 6230 or 'pairing_items' in sql:
    sys.exit('移行データの件数・対象表に不一致があります。')
with (work / 'catalog.sql').open('x', encoding='utf-8') as out:
    out.write(sql)
# 関連テーブルへの変更や外部キー検査の無効化は行わない。
if query("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() "
         "AND table_name='pairing_items' AND table_type='BASE TABLE'") == '1':
    if query("SELECT COUNT(*) FROM pairing_items") != '0':
        sys.exit('旧表にデータが追加されたため、削除を中止しました。')
    query("""LOCK TABLES pairing_items WRITE;
        SET @ddl = IF((SELECT COUNT(*) FROM pairing_items)=0, 'DROP TABLE pairing_items', 'SELECT 1');
        PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt; UNLOCK TABLES;""")
if query("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() "
         "AND table_name='pairing_items'") != '0' or query("SELECT COUNT(*) FROM sake") != '6230':
    sys.exit('削除後の照合ができません。')
print('既存DBを照合しました。旧表なし、日本酒6,230件。')
