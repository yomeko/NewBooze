import base64
import importlib.util
import io
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch


def script(name):
    spec = importlib.util.spec_from_file_location(name, Path(__file__).resolve().parents[1] / (name + ".py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


class Helpers(unittest.TestCase):
    @patch("sys.stdin.isatty", return_value=True)
    @patch("builtins.input", return_value="7")
    @patch("time.time", return_value=59)
    @patch("secrets.token_bytes", return_value=b"12345678901234567890")
    def test_enrollment_requires_correct_code_and_never_overwrites(self, *_):
        setup = script("setup-admin-totp")
        with TemporaryDirectory() as root, patch.dict("os.environ", ADMIN_TOTP_DIR=root), patch("sys.stdout") as out:
            out.isatty.return_value = True
            path = Path(root) / "7.key"
            with patch("getpass.getpass", return_value="000000"), self.assertRaises(SystemExit):
                setup.setup()
            self.assertFalse(path.exists())
            with patch("getpass.getpass", return_value="287082"):
                setup.setup()
            self.assertEqual(base64.b64decode(path.read_bytes()), b"12345678901234567890")
            self.assertEqual(path.stat().st_mode & 0o077, 0)
            with self.assertRaises(SystemExit):
                setup.setup()

    def test_dependency_results_and_incomplete_reply(self):
        check = script("check-dependencies").check
        with patch("urllib.request.urlopen") as fetch:
            for response, status in [(b'{"results":[{}]}', 0), (b'{"results":[{"vulns":[{"id":"test"}]}]}', 1)]:
                fetch.return_value = io.BytesIO(response)
                self.assertEqual(check([("example:lib", "1")]), status)
            fetch.return_value = io.BytesIO(b'{"results":[]}')
            with self.assertRaises(ValueError):
                check([("example:lib", "1")])


if __name__ == "__main__":
    unittest.main()
