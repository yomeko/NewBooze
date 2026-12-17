from pathlib import Path
import base64
import runpy
import unittest
from urllib.parse import urlparse, parse_qs, unquote

qr = runpy.run_path(str(Path(__file__).resolve().parents[1] / 'release_qr.py'))


class ReleaseQRTests(unittest.TestCase):
    def test_uri_matches_admin_verifier(self):
        fake = bytes(range(20))
        url = urlparse(qr['provisioning_uri'](fake))
        self.assertEqual((url.scheme, url.netloc), ('otpauth', 'totp'))
        self.assertEqual(unquote(url.path), '/NewBooze:一升の出会い 本番管理者')
        query = parse_qs(url.query)
        self.assertEqual(base64.b32decode(query['secret'][0]), fake)
        self.assertEqual([query[k][0] for k in ('algorithm', 'digits', 'period')], ['SHA1', '6', '30'])
        with self.assertRaises(ValueError):
            qr['provisioning_uri'](b'')

    def test_form_keeps_original_challenge_and_error(self):
        body = ('<code>FAKE</code><p role="status">コードが一致しません。</p>'
                '<form method="post"><input name="csrf" value="test"><input name="code" autofocus></form>')
        for svg in ['<svg></svg>', '']:
            page = qr['registration_body'](body, svg)
            self.assertIn('iPhoneのアプリ', page)
            self.assertIn('<code>FAKE</code>', page)
            self.assertIn('コードが一致しません。', page)
            self.assertIn('name="csrf" value="test"', page)
            self.assertEqual('<details open>' in page, not svg)
            self.assertNotIn('autofocus', page)
        self.assertEqual('登録済み', qr['registration_body']('登録済み', '<svg/>'))
