"""公開用の新規DB作成SQLを生成。会員・投稿・計測データは移さない。"""
import os
from pathlib import Path
import re
import subprocess
import sys

DATA = Path(__file__).resolve().parents[1] / "data"
TABLES = ("breweries", "sake_types", "tags", "diagnosis_questions", "diagnosis_choices",
          "choice_tags", "sake", "sake_tags", "sake_page_details")


def build(dump):
    schema, marker, _ = (DATA / "create_issho_no_deai.sql").read_text().partition(
        "-- ---------- Initial master and diagnosis data ----------")
    if not marker or schema.count("CREATE DATABASE `issho_no_deai`") != 1:
        raise ValueError("新規DBの定義を確認してください")
    rows = {table: [] for table in TABLES}
    for line in dump.split("\n"):
        if not line.strip() or line.startswith(("/*!", "/*M!")):
            continue
        match = re.match(r"INSERT INTO `([a-z_]+)` \(", line)
        if not match or match[1] not in rows or not line.endswith(";"):
            raise ValueError("想定外のダンプ形式です")
        rows[match[1]].append(line)
    if len(rows["sake"]) <= 10 or any(not rows[t] for t in TABLES[1:8]):
        raise ValueError("銘柄が初期10件以下、または診断・タグのデータが不足しています")
    # インポート元だけにあるURL列を、新規公開DBにも同じ名前で作る。
    # 既存DBや標準DDLは変更せず、列名をダンプの値から組み立てない。
    columns = rows["sake"][0].partition(") VALUES")[0]
    statements = [schema]
    for column in ("purchase_url", "product_detail_url"):
        if f"`{column}`" in columns:
            statements.append(f"ALTER TABLE `sake` ADD COLUMN `{column}` VARCHAR(1000) DEFAULT NULL;")
    statements.extend(["SET time_zone = '+00:00';", "START TRANSACTION;"])
    for table in TABLES:
        statements.extend(rows[table])
    statements.extend(["COMMIT;", (DATA / "diagnosis_branching.sql").read_text(),
                       "SELECT COUNT(*) AS sake_count FROM sake;",
                       "SELECT COUNT(*) AS user_count FROM users;"])
    return "\n".join(statements) + "\n", len(rows["sake"])


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit("出力先の新規SQLファイルを指定してください")
    command = [os.environ.get("MARIADB_DUMP", "mariadb-dump"),
               "--defaults-file=" + os.environ["CATALOG_CNF"], "--protocol=socket",
               "--socket=" + os.environ["CATALOG_SOCKET"], "--single-transaction", "--compact",
               "--skip-triggers", "--skip-extended-insert", "--complete-insert", "--no-create-info",
               "--default-character-set=utf8mb4", "--tz-utc", "issho_no_deai", *TABLES]
    sql, count = build(subprocess.check_output(command, encoding="utf-8"))
    os.umask(0o077)
    with open(sys.argv[1], "x", encoding="utf-8") as output:
        output.write(sql)
    print(f"公開用SQLを作成しました。日本酒 {count} 件")
