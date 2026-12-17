from datetime import datetime, timezone
from pathlib import Path
import runpy
import unittest
from unittest.mock import Mock

release = runpy.run_path(str(Path(__file__).resolve().parents[1] / 'publish-release.py'))


class ReleaseGuardTests(unittest.TestCase):
    def test_rejects_paid_or_short_lived_plan(self):
        aws = Mock()
        aws.check_plan.return_value = 90
        for plan, expiry in [('PAID', '2027-06-01'), ('FREE', '2027-01-17')]:
            aws.aws.return_value = dict(accountPlanType=plan, accountPlanStatus='ACTIVE',
                                        accountPlanExpirationDate=expiry + 'T00:00:00Z')
            with self.assertRaises(RuntimeError):
                release['budget'](aws, 'test')
        aws.ls.assert_not_called()

    def test_requires_credit_and_active_plan(self):
        aws = Mock()
        aws.aws.return_value = dict(accountPlanType='FREE', accountPlanStatus='ACTIVE',
                                    accountPlanExpirationDate='2027-06-01T00:00:00Z')
        aws.check_plan.return_value = 47
        with self.assertRaises(RuntimeError):
            release['budget'](aws, 'test')
        aws.check_plan.return_value = 48
        release['budget'](aws, 'test')
        aws.aws.return_value['accountPlanStatus'] = 'EXPIRED'
        with self.assertRaises(RuntimeError):
            release['budget'](aws, 'test')
        aws.ls.assert_not_called()

    def test_time_and_region_of_launch(self):
        self.assertEqual(release['START'], datetime(2026, 12, 18, 1, tzinfo=timezone.utc))
        script = (release['ROOT'] / 'scripts/release-server.sh').read_text()
        self.assertIn('202612180100', script)
        self.assertIn('Asia/Tokyo', script)

    def test_initial_password_requires_strength_and_safe_environment_format(self):
        valid = release['password_valid']
        self.assertTrue(valid('Mizu!2026-Test'))
        for value in ['short', 'adminABC12345678', 'Abc123Abc123', 'abcdefghijklmnop',
                      'Mizu!2026-\nTest', "Mizu!2026-Te'st", 'Mizu!2026-$Test']:
            self.assertFalse(valid(value))
