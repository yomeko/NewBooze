"""Gradleで解決した公開Maven座標と版のみをOSVに送る。取得失敗を合格にしない。"""
import json
from pathlib import Path
import sys
import time
import urllib.request


def check(rows):
    if not rows:
        raise ValueError("ライブラリ一覧が空です")
    affected = 0
    for offset in range(0, len(rows), 100):
        batch = rows[offset:offset + 100]
        data = {"queries": [{"package": {"name": name, "ecosystem": "Maven"}, "version": version}
                            for name, version in batch]}
        request = urllib.request.Request("https://api.osv.dev/v1/querybatch",
                                         data=json.dumps(data).encode(),
                                         headers={"Content-Type": "application/json"})
        for attempt in range(3):
            try:
                with urllib.request.urlopen(request, timeout=30) as response:
                    results = json.load(response)["results"]
                break
            except (OSError, ValueError, KeyError):
                if attempt == 2:
                    raise
                time.sleep(2 ** attempt)
        for (name, version), result in zip(batch, results, strict=True):
            if "error" in result:
                raise ValueError("OSV照合失敗")
            for vuln in result.get("vulns", []):
                print(name, version, vuln["id"])
                affected += 1
    print(f"照合 {len(rows)}件、該当 {affected}件")
    return int(affected != 0)


if __name__ == "__main__":
    sys.exit(check([line.split("\t") for line in Path(sys.argv[1]).read_text().splitlines()]))
