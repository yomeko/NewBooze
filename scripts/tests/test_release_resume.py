"""本番接続・資格情報を使わず、公開当日の再開と異常時の制限を検証する。"""
from datetime import datetime
from pathlib import Path
import json
import os
import runpy
import subprocess
import tempfile
import unittest
from unittest.mock import Mock, call, patch


ROOT = Path(__file__).resolve().parents[2]
m = runpy.run_path(str(ROOT / 'scripts/publish-release.py'))['main'].__globals__
IP = '192.0.2.1'
CLIENT = '192.0.2.2'


class ReleaseResumeTests(unittest.TestCase):
    def test_window_matches_server_in_utc(self):
        script = (ROOT / 'scripts/release-server.sh').read_text()
        shell = script[script.index('phase()'):script.index('phase >/dev/null')]
        for stamp, expected in [('202612180059', 'waiting'), ('202612180100', 'live'),
                                ('202612180114', 'live'), ('202701171459', 'live'),
                                ('202701171500', None)]:
            moment = datetime.strptime(stamp + '+0000', '%Y%m%d%H%M%z')
            run = subprocess.run(['/bin/bash', '-c', 'date() { echo "$STAMP"; }\n' + shell + 'phase'],
                                 env=dict(os.environ, STAMP=stamp), text=True, capture_output=True)
            if expected:
                self.assertEqual(m['phase'](moment), expected)
                self.assertEqual(run.stdout.strip(), expected)
                self.assertEqual(run.returncode, 0)
            else:
                with self.assertRaises(RuntimeError):
                    m['phase'](moment)
                self.assertNotEqual(run.returncode, 0)

    def test_waiting_and_live_pages_are_not_interchangeable(self):
        check = m['verify_response']
        response = Mock(status=503)
        response.getheader.return_value = 'Fri, 18 Dec 2026 01:00:00 GMT'
        response.read.return_value = '2026年12月18日'.encode()
        check(IP, '/', response, 'waiting')
        with self.assertRaises(RuntimeError):
            check(IP, '/', response, 'live')
        response.status = 200
        for path, template in [('/', 'home'), ('/search', 'search'), ('/search?page=1', 'search'),
                               ('/signup', 'auth/signup'), ('/login', 'auth/login'),
                               ('/diagnosis', 'diagnosis'), ('/gacha', 'gacha')]:
            response.read.return_value = (ROOT / 'src/main/resources/templates' / (template + '.html')).read_bytes()
            check(IP, path, response, 'live')
            with self.assertRaises(RuntimeError):
                check(IP, path, response, 'waiting')
        with self.assertRaises(RuntimeError):
            check(IP, '/admin', response, 'live')
        response.status = 302
        response.getheader.return_value = 'https://example.invalid/login'
        with self.assertRaises(RuntimeError):
            check(IP, '/admin', response, 'live')
        response.getheader.return_value = '/login'
        check(IP, '/admin', response, 'live')

    def test_start_during_https_check_restarts_all_paths(self):
        responses = Mock()
        with patch.dict(m, phase=Mock(side_effect=['waiting'] + ['live'] * 12), verify_response=responses), \
                patch('http.client.HTTPSConnection'):
            self.assertEqual(m['verify_https'](IP), 'live')
        self.assertEqual([c.args[1] for c in responses.call_args_list], list(m['PAGES']))
        self.assertTrue(all(c.args[3] == 'live' for c in responses.call_args_list))

    def test_only_acme_http_is_world_accessible_before_verification(self):
        for browser in [False, True]:
            h = Mock()
            rules = []

            def ls(action, *args):
                if action == 'put-instance-public-ports':
                    rules.extend(json.loads(args[-1]))
                return {'portStates': [dict(p, state='open') for p in rules]}

            h.ls.side_effect = ls
            m['restricted_ports'](h, CLIENT, browser=browser)
            self.assertEqual({p['fromPort']: p['cidrs'] for p in rules},
                             {22: [CLIENT + '/32']} if browser else
                             {22: [CLIENT + '/32'], 80: ['0.0.0.0/0'], 443: [CLIENT + '/32']})
            self.assertEqual(rules[0].get('cidrListAliases'), ['lightsail-connect'] if browser else None)

    def test_browser_ssh_restores_restrictions_even_on_failure(self):
        h = Mock()
        h.ls.side_effect = [{'accessDetails': dict(ipAddress=IP, username='ubuntu', hostKeys=[])},
                            RuntimeError('no key')]
        with patch.dict(m, status=Mock(), restricted_ports=Mock()), patch('builtins.input', return_value='接続'), \
                patch('webbrowser.open'), patch('builtins.print'), self.assertRaises(RuntimeError):
            m['server_ssh'](h, IP, None, CLIENT)
        h.ports.assert_called_once_with(CLIENT, False)
        h.ssh_client.assert_not_called()

    def test_initial_or_final_https_failure_closes_web(self):
        for outcomes in [[RuntimeError('first')], ['live', RuntimeError('last')], ['live', 'live']]:
            with tempfile.TemporaryDirectory() as work:
                source = Path(work) / 'test.key'
                source.write_text('test-only')
                h = Mock(SETUP='', TLS='proxy_pass http://127.0.0.1:8080;')
                h.wait_running.return_value = IP
                h.client_ip.return_value = CLIENT
                h.ssh_client.return_value = ['test']
                meta = {'ready': False}
                with patch.dict(m, status=Mock(), server_ssh=Mock(return_value=['test']), budget=Mock(),
                                phase=Mock(return_value='live'), restricted_ports=Mock(),
                                verify_https=Mock(side_effect=outcomes)), patch('subprocess.run'), patch('builtins.print'):
                    args = (h, Path(work), meta, 'test', CLIENT, [source, source], '', '', source, source)
                    if isinstance(outcomes[-1], Exception):
                        with self.assertRaises(RuntimeError):
                            m['deploy'](*args)
                        self.assertFalse(meta['ready'])
                        self.assertTrue(source.exists())
                        self.assertEqual(h.ports.call_args, call(CLIENT, False))
                        if len(outcomes) == 1:
                            self.assertNotIn(call(CLIENT, True), h.ports.call_args_list)
                    else:
                        m['deploy'](*args)
                        self.assertTrue(meta['ready'])
                        self.assertFalse(source.exists())
                        self.assertEqual(h.ports.call_args, call(CLIENT, True))
                    self.assertNotIn('opening', meta)

    def test_resume_same_instance_without_creating_a_second_one(self):
        with tempfile.TemporaryDirectory() as work:
            folder = Path(work)
            h = Mock(META=folder / 'instance.json')
            h.META.write_text(json.dumps({'ready': False, 'ip': IP}))
            h.find.return_value = dict(state={'name': 'running'}, publicIpAddress=IP)
            h.ls.return_value = {'portStates': []}
            for name in ('backup.crt', 'backup.key'):
                (folder / name).touch()
            deploy = Mock()
            with patch.dict(m, STATE=folder, helpers=lambda: h, verified=Mock(), private_settings=Mock(),
                            budget=Mock(), status=Mock(), admin=lambda: ('test', folder / 'test'),
                            phase=Mock(return_value='live'), deploy=deploy), patch('builtins.print'), \
                    patch('builtins.input', return_value='公開準備'), patch('os.umask'), patch('os.chdir'):
                m['main']()
                h.owned.assert_called_once()
                h.choose.assert_not_called()
                h.ls.assert_called_once_with('get-instance-port-states', '--instance-name', m['NAME'])
                deploy.assert_called_once()
                h.find.return_value = None
                with self.assertRaisesRegex(RuntimeError, '二重作成'):
                    m['main']()
                h.choose.assert_not_called()
                deploy.assert_called_once()

    def test_published_instance_is_only_checked(self):
        with tempfile.TemporaryDirectory() as work:
            folder = Path(work)
            h = Mock(META=folder / 'instance.json')
            h.META.write_text(json.dumps({'ready': True, 'ip': IP}))
            h.find.return_value = dict(state={'name': 'running'}, publicIpAddress=IP)
            verify = Mock(return_value='live')
            deploy = Mock()
            with patch.dict(m, STATE=folder, helpers=lambda: h, verified=Mock(), private_settings=Mock(),
                            budget=Mock(), status=Mock(), phase=Mock(return_value='live'),
                            verify_https=verify, deploy=deploy), patch('builtins.print'), \
                    patch('os.umask'), patch('os.chdir'):
                m['main']()
                verify.assert_called_once_with(IP)
                deploy.assert_not_called()
                h.ls.assert_not_called()
                h.ports.assert_not_called()
