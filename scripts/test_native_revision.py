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
        self.assertIn('NativeUi.pageBackground()', source)
        self.assertIn('intArrayOf(PAGE, PAGE_MID, PAGE_END)', (ROOT/'app/src/main/java/dev/kalane/maganghub/NativeUi.kt').read_text())
        self.assertIn('Beranda', source)
        self.assertIn('Riwayat', source)
        self.assertIn('Perkembangan', source)
        self.assertIn('Akun', source)
        self.assertNotIn('247, 243, 234', source)

if __name__ == '__main__':
    unittest.main()
