from pathlib import Path
import hashlib
import runpy
import tempfile
import unittest
from unittest.mock import Mock, patch
import zipfile

scripts = Path(__file__).resolve().parents[1]
update = runpy.run_path(str(scripts / 'update-guest-gacha.py'))


class GuestGachaReleaseTests(unittest.TestCase):
    def test_ssh_source_must_already_be_allowed(self):
        rule = dict(state='open', protocol='tcp', fromPort=22, toPort=22, cidrs=['192.0.2.5/32'])
        allowed = update['can_connect']
        self.assertTrue(allowed([rule], '192.0.2.5'))
        self.assertFalse(allowed([rule], '192.0.2.6'))
        self.assertFalse(allowed([dict(rule, state='closed')], '192.0.2.5'))
        self.assertFalse(allowed([dict(rule, protocol='udp')], '192.0.2.5'))

    def test_disallowed_connection_never_requests_access_or_changes_ports(self):
        h = Mock()
        h.META.read_text.return_value = '{"ready":true,"arn":"example","ip":"192.0.2.1"}'
        h.find.return_value = dict(arn='example', state=dict(name='running'), publicIpAddress='192.0.2.1')
        h.ls.return_value = dict(portStates=[])
        h.client_ip.return_value = '192.0.2.2'
        with self.assertRaisesRegex(RuntimeError, '許可対象外'):
            update['target'](h)
        h.ls.assert_called_once_with('get-instance-port-states', '--instance-name', h.NAME)
        h.ssh_client.assert_not_called()

    def test_only_expected_classes_can_be_replaced(self):
        def write(path, code, config):
            with zipfile.ZipFile(path, 'w') as jar:
                for cls in update['CLASSES']:
                    jar.writestr('BOOT-INF/classes/com/example/demo/' + cls + '.class', code)
                jar.writestr('BOOT-INF/classes/application.properties', config)
        verify = update['verify_jar']
        with tempfile.TemporaryDirectory() as tmp:
            old, new = Path(tmp) / 'old.jar', Path(tmp) / 'new.jar'
            write(old, b'old', b'config')
            digest = hashlib.sha256(old.read_bytes()).hexdigest()
            with patch.dict(verify.__globals__, PREVIOUS=digest):
                write(new, b'new', b'config')
                self.assertEqual(verify(old, new), update['sha'](new))
                write(new, b'new', b'changed')
                with self.assertRaises(RuntimeError):
                    verify(old, new)
                with self.assertRaises(RuntimeError):
                    verify(old, old)

    def test_refuse_unexpected_live_version_before_upload(self):
        with patch('subprocess.check_output', return_value='different  app.jar'), patch('subprocess.run') as run:
            with self.assertRaisesRegex(RuntimeError, '上書きしません'):
                update['deploy'](['ssh'], '192.0.2.1', None, 'candidate', None)
            run.assert_not_called()

    def test_current_version_only_checks_https(self):
        deploy = update['deploy']
        probe = Mock()
        with patch.dict(deploy.__globals__, public_check=probe), patch('subprocess.check_output',
                return_value='candidate  app.jar'), patch('subprocess.run') as run:
            deploy(['ssh'], '192.0.2.1', None, 'candidate', None)
            probe.assert_called_once_with('192.0.2.1')
            run.assert_not_called()
