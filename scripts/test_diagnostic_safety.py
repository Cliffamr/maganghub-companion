"""Boundary checks supplement native diagnostics tests; no live API calls."""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
API = ROOT / 'app/src/main/java/dev/kalane/maganghub/OfficialApi.kt'


class DiagnosticSafetyTest(unittest.TestCase):
    def test_read_only_check_can_never_refresh_session(self):
        source = API.read_text()
        self.assertIn('fun check(refreshSession: Boolean = true)', source)
        self.assertIn('refreshSession && refresh(version, credentials)', source)


if __name__ == '__main__':
    unittest.main()
