from pathlib import Path
import unittest
import xml.etree.ElementTree as ET
ROOT = Path(__file__).resolve().parents[1]
ANDROID = '{http://schemas.android.com/apk/res/android}'

class NativeRevisionTest(unittest.TestCase):
    def test_attendance_primary_action_is_native(self):
        source = (ROOT/'app/src/main/java/dev/kalane/maganghub/MainActivity.kt').read_text()
        self.assertIn('AttendanceActivity::class.java', source, 'Primary attendance action still opens the website')
        self.assertNotIn('Magang,\\nlebih teringat.', source)

    def test_launcher_uses_official_asset_not_notification_glyph(self):
        app = ET.parse(ROOT/'app/src/main/AndroidManifest.xml').getroot().find('application')
        self.assertEqual('@mipmap/ic_launcher', app.get(ANDROID+'icon'))
        self.assertTrue((ROOT/'app/src/main/res/drawable-nodpi/maganghub_launcher.png').is_file())

    def test_reference_palette_is_used_in_native_shell(self):
        source = (ROOT/'app/src/main/java/dev/kalane/maganghub/MainActivity.kt').read_text()
        shared = (ROOT/'app/src/main/java/dev/kalane/maganghub/NativeUi.kt').read_text()
        # The shell takes its page background from the shared tabbed page, not from its own colours.
        self.assertIn('NativeUi.tabbedPage(', source)
        self.assertRegex(shared, r'fun tabbedPage\([^\n]*\n\s*background = pageBackground\(\)')
        self.assertIn('intArrayOf(PAGE, PAGE_MID, PAGE_END)', shared)
        self.assertIn('Beranda', source)
        self.assertIn('Riwayat', source)
        self.assertIn('Perkembangan', source)
        self.assertIn('Akun', source)
        self.assertNotIn('247, 243, 234', source)

if __name__ == '__main__':
    unittest.main()
