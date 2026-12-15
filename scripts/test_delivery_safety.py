from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
ANDROID = '{http://schemas.android.com/apk/res/android}'


class DeliverySafetyTest(unittest.TestCase):
    def test_manifest_disables_cleartext_and_backups(self):
        app = ET.parse(ROOT/'app/src/main/AndroidManifest.xml').getroot().find('application')
        self.assertEqual('false', app.get(ANDROID+'usesCleartextTraffic'))
        self.assertEqual('false', app.get(ANDROID+'allowBackup'))
        self.assertEqual('false', app.get(ANDROID+'fullBackupContent'))
        self.assertEqual('@xml/data_extraction_rules', app.get(ANDROID+'dataExtractionRules'))

    def test_only_launcher_activity_and_system_bound_widget_are_exported(self):
        app = ET.parse(ROOT/'app/src/main/AndroidManifest.xml').getroot().find('application')
        exported = {element.get(ANDROID+'name'): element for element in app if element.get(ANDROID+'exported') == 'true'}
        self.assertEqual({'.MainActivity', '.StatusWidget'}, set(exported))
        widget = exported['.StatusWidget']
        self.assertEqual('android.permission.BIND_APPWIDGET', widget.get(ANDROID+'permission'))
        self.assertEqual(['android.appwidget.action.APPWIDGET_UPDATE'], [a.get(ANDROID+'name') for a in widget.iter('action')])
        info = ET.parse(ROOT/'app/src/main/res/xml/status_widget_info.xml').getroot()
        self.assertEqual('@mipmap/ic_launcher', info.get(ANDROID+'previewImage'))

    def test_every_backup_domain_excluded_on_both_paths(self):
        root = ET.parse(ROOT/'app/src/main/res/xml/data_extraction_rules.xml').getroot()
        expected = {'root', 'file', 'database', 'sharedpref', 'external', 'device_root', 'device_file', 'device_database', 'device_sharedpref'}
        for element in root:
            self.assertEqual(expected, {child.get('domain') for child in element.findall('exclude')})
            self.assertTrue(all(child.get('path') == '.' for child in element.findall('exclude')))

    def test_dangerous_alarm_shortcuts_not_requested(self):
        root = ET.parse(ROOT/'app/src/main/AndroidManifest.xml').getroot()
        permissions = {element.get(ANDROID+'name') for element in root.findall('uses-permission')}
        self.assertFalse(permissions & {'android.permission.SYSTEM_ALERT_WINDOW', 'android.permission.ACCESS_NOTIFICATION_POLICY', 'android.permission.USE_FULL_SCREEN_INTENT', 'android.permission.USE_EXACT_ALARM'})

    def test_no_session_or_password_files_tracked(self):
        import subprocess
        tracked = subprocess.check_output(['git','ls-files','-z'],cwd=ROOT).decode().split('\0')
        forbidden = {'.env','local.properties','debug.keystore','session.json','credentials.json'}
        self.assertFalse([name for name in tracked if Path(name).name in forbidden])


if __name__ == '__main__':
    unittest.main()
