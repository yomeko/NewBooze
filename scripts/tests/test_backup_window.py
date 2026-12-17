from pathlib import Path
import os
import subprocess
import tempfile
import unittest


class BackupWindowTests(unittest.TestCase):
    def test_tokyo_boundaries_without_accessing_a_database(self):
        script = Path(__file__).resolve().parents[1] / "backup-public.sh"
        with tempfile.TemporaryDirectory() as work:
            root = Path(work)
            (root / script.name).write_bytes(script.read_bytes())
            (root / "backup-local.sh").write_text("echo backup-called\n")
            date = root / "date"
            date.write_text('#!/bin/bash\n[[ "$TZ" == Asia/Tokyo && "$1" == +%Y%m%d%H%M ]] || exit 1\necho "$NOW"\n')
            date.chmod(0o700)
            for time, expected in [("202612180959", False), ("202612181000", True),
                                   ("202701172359", True), ("202701180000", False)]:
                env = dict(os.environ, NOW=time, PATH=work + os.pathsep + os.environ["PATH"])
                result = subprocess.check_output(["/bin/bash", root / script.name], env=env, text=True)
                self.assertEqual("backup-called" in result, expected, time)
